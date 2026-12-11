# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""The engine: namespaces, households, and the async contract."""

from __future__ import annotations

import asyncio
import json
import os
import threading
from collections import OrderedDict
from pathlib import Path

from app.core.config import get_settings

from .contracts import ContextPack
from .doses import DoseMixin
from .graph import GraphMixin
from .lexicon import _safe, fold
from .retrieve import RetrieveMixin
from .store import NS, WRITE_POOL, _tx
from .traces import TraceMixin
from .write import WriteMixin


class Engine(RetrieveMixin, DoseMixin, WriteMixin, GraphMixin, TraceMixin):
    """One SQLite file per (family_id, install_id): Maga's tenant is Saarthi's family_id, user is install_id."""

    def __init__(self, root: Path | str | None = None, cache_size: int = 50):
        settings = get_settings()
        self.root = Path(root if root is not None else settings.context_dir)
        self.cache: OrderedDict[tuple[str, str], NS] = OrderedDict()
        self.cache_size = cache_size
        self.lock = threading.Lock()
        self.log = True
        # LLM extraction of turns is Maga mode only (Tier C); Tier B stores what the phone synced, as is.
        self.extract = settings.saarthi_maga_mode and os.environ.get("CONTEXT_EXTRACT", "1") == "1"
        self._prefetching = False
        self._hh: dict[str, dict] = {}

    def ns(self, tenant: str, user: str) -> NS:
        key = (_safe(tenant), _safe(user))
        with self.lock:
            ns = self.cache.get(key)
            if ns is None:
                ns = self.cache[key] = NS(self.root / tenant / f"{user}.db")
                if len(self.cache) > self.cache_size:
                    # ponytail: evicted handle closes even if a reader holds it; refcount if the LRU ever churns
                    self.cache.popitem(last=False)[1].close()
            self.cache.move_to_end(key)
        return ns

    # --- contract (async) ---
    async def retrieve(self, tenant: str, user: str, query: str, budget_tokens: int = 800, trace: bool = True) -> ContextPack:
        """trace=False for lookups that aren't a conversation turn (an expert's profile read, an eval), so the
        Context X-ray only shows what Saarthi read for her replies."""
        return await asyncio.to_thread(self.retrieve_sync, tenant, user, query, budget_tokens, trace=trace)

    async def write(self, tenant: str, user: str, text: str, kind: str = "episode", meta: dict | None = None) -> None:
        fid = await asyncio.to_thread(self.write_sync, tenant, user, text, kind, meta)
        if self.extract and not (meta or {}).get("deleted"):
            WRITE_POOL.submit(self._enrich, tenant, user, fid, self.target(tenant, user, kind, meta))

    # --- households (docs/decisions.md #37) ---
    def set_household(self, tenant: str, household: str, members: list, share_personal: bool = True) -> None:
        """Backend tells the engine who lives together. members: user ids or {user, name?, role?, aliases?}.
        Shared kinds (people, relations, doctors) then go to {tenant}/household-{household}, and each member's
        retrieve() fuses that family graph with their own file. With share_personal, a question that names another
        member ('when does Appa take Atorvastatin?') may also read that member's personal file; otherwise never."""
        ms = [dict(m) if isinstance(m, dict) else {"user": m} for m in members]
        for m in ms:
            _safe(m["user"])
        _safe(household)
        with self.lock:
            hh = self._households(tenant)
            hh[household] = {"members": ms, "share_personal": share_personal}
            path = self.root / _safe(tenant) / "households.json"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(hh, ensure_ascii=False, indent=1))

    def _households(self, tenant: str) -> dict:
        hh = self._hh.get(tenant)
        if hh is None:
            path = self.root / _safe(tenant) / "households.json"
            hh = self._hh[tenant] = json.loads(path.read_text()) if path.exists() else {}
        return hh

    def household_of(self, tenant: str, user: str) -> tuple[str | None, dict | None]:
        for hid, h in self._households(tenant).items():
            if any(m["user"] == user for m in h["members"]):
                return hid, h
        return None, None

    def _sources(self, tenant: str, user: str, toks: list[str]) -> list[tuple[str, str, NS]]:
        """(label, owner, namespace) to read: her own file, the family file, and another member's file only when
        the question names that member and the household allows it."""
        out = [("personal", user, self.ns(tenant, user))]
        hid, h = self.household_of(tenant, user)
        if not hid:
            return out
        hns = self.ns(tenant, f"household-{hid}")
        out.append(("household", f"household-{hid}", hns))
        if h.get("share_personal", True):
            with hns.lock:
                hns.fresh()
                named = {" ".join(fold(hns.ent_name[e])) for e in hns.link(toks, user)} if hns.ids else set()
            spans = set(toks) | {" ".join(toks[i : i + 2]) for i in range(len(toks) - 1)}
            for m in h["members"]:
                names = {" ".join(fold(x)) for x in (m["user"], m.get("name") or "", *(m.get("aliases") or [])) if x}
                if m["user"] != user and names & (spans | named):
                    out.append(("member", m["user"], self.ns(tenant, m["user"])))
        return out

    def _files(self, tenant: str, user: str) -> list[tuple[str, str]]:
        hid = self.household_of(tenant, user)[0]
        return [(user, "personal")] + ([(f"household-{hid}", "household")] if hid else [])

    def _member_named(self, tenant: str, name: str) -> str | None:
        key = " ".join(fold(name))
        for h in self._households(tenant).values():
            for m in h["members"]:
                if key in {" ".join(fold(x)) for x in (m["user"], m.get("name") or "", *(m.get("aliases") or [])) if x}:
                    return m["user"]
        return None

    # --- Saarthi additions: the phone is the source of truth ---
    def purge(self, tenant: str, user: str, kind: str, meta_id) -> int:
        """Hard delete every version of a synced row (kind:id) from her files. Unlike forget(), nothing
        stays for audit: when she forgets a fact on her phone, the server copy goes too."""
        src, n = f"{kind}:{meta_id}", 0
        for u in dict.fromkeys((user, self.target(tenant, user, kind))):
            ns = self.ns(tenant, u)
            with ns.lock, _tx(ns.db) as db:
                ids = [r[0] for r in db.execute("select id from fact where src=?", (src,))]
                for fid in ids:
                    db.execute("delete from fact_fts where rowid=?", (fid,))
                    db.execute("delete from mention where fact=?", (fid,))
                    db.execute("delete from edge where fact=?", (fid,))
                    db.execute("delete from fact where id=?", (fid,))
                n += len(ids)
                ns.dirty = True
        return n

    def purge_except(self, tenant: str, user: str, kinds, keep: set[str]) -> int:
        """Snapshot sync: hard delete synced rows of `kinds` in her own file whose source id
        (kind:id) is not in `keep`. Extracted facts (src extract:...) are never touched."""
        ns = self.ns(tenant, user)
        rows = ns.db.execute(
            f"select src from fact where kind in ({','.join('?' * len(kinds))}) and src like '%:%'",
            tuple(kinds),
        ).fetchall()
        gone = {s for (s,) in rows if s and not s.startswith("extract:") and s not in keep}
        return sum(self.purge(tenant, user, *src.split(":", 1)) for src in gone)

    def wipe(self, tenant: str, user: str) -> bool:
        """Revoke: close her namespace and delete her per-person file (and its WAL). Returns True if a
        file existed. Household files are shared and not touched here. Holds the engine lock
        throughout, so no concurrent ns() call reopens the file mid-delete."""
        fam, inst = _safe(tenant), _safe(user)
        with self.lock:
            ns = self.cache.pop((fam, inst), None)
            if ns is not None:
                ns.close()
            path = self.root / fam / f"{inst}.db"
            existed = path.exists()
            for p in (path, path.with_name(path.name + "-wal"), path.with_name(path.name + "-shm")):
                p.unlink(missing_ok=True)
        return existed
