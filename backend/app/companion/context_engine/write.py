# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""Write path: insert a fact (searchable at once), forget, list, learned preferences."""

from __future__ import annotations

import json
import re
import time
from collections import defaultdict
from datetime import datetime

import numpy as np

from .contracts import mark
from .embed import embedder
from .lexicon import (
    ACTION_LINE,
    IMPORTANCE,
    PART_HOURS,
    RELATION_ALIASES,
    RELATION_WORDS,
    SHARED_KINDS,
    STOP,
    TITLES,
    _describe,
    _ref_type,
    _ts,
    fold,
)
from .store import NS, _tx


class WriteMixin:
    """Engine methods: write. Composed into Engine in engine.py."""

    # --- write path ---
    def target(self, tenant: str, user: str, kind: str, meta: dict | None = None) -> str:
        """Which file a write lands in: the household's for shared kinds (people, relations, doctors) or
        meta.scope='household'; her own for everything else (medicines, doses, routines, episodes...)."""
        scope = (meta or {}).get("scope")
        hid, _ = self.household_of(tenant, user)
        if hid and (scope == "household" or (scope != "personal" and kind in SHARED_KINDS)):
            return f"household-{hid}"
        return user

    def write_sync(self, tenant: str, user: str, text: str, kind: str = "episode", meta: dict | None = None) -> int:
        """Insert one fact (searchable at once) and return its id. Structured kinds and their meta (docs/contracts.md,
        'Household and personal profile'): person {name, relation, phone, aliases}, relation {src, rel, dst},
        medication {name, dose, times, food, purpose, prescribed_by}, dose_event {medication, status, ts},
        condition {name, ...}, doctor {name, phone, speciality, clinic}, routine, preference, event. Common meta:
        id (stable source id; a new write with the same kind+id supersedes the old fact), entities, relations,
        keywords, ts, valid_from, valid_to, importance, supersedes, scope (household|personal), deleted."""
        meta = dict(meta or {})
        pre = meta.pop("_emb", None)  # bulk imports may bring a precomputed embedding
        if meta.get("deleted"):
            return self.forget(tenant, user, kind, meta["id"])
        stable = f"{kind}:{meta['id']}" if meta.get("id") not in (None, "") else None
        if kind == "routine" and meta.get("kind") == "medicine":  # backend routines carry their own sub-kind
            kind = "medication"
            meta.setdefault("name", meta.get("title"))
            meta.setdefault("times", meta.get("schedule"))
        text = (text or "").strip() or _describe(user, kind, meta)
        if not text:
            raise ValueError("empty write")
        kw = meta.get("keywords") or ""
        kw = " ".join(kw) if isinstance(kw, list) else str(kw)
        if kind == "action":  # the words she'll use to point back at it: "video", "link", "gaana", the channel
            t = _ref_type(meta.get("tool"), meta.get("ref") or {})
            kw = " ".join(
                [
                    kw,
                    *{
                        "youtube": ["video", "वीडियो", "gaana", "bhajan"],
                        "link": ["link", "लिंक"],
                        "maps": ["place", "map", "jagah"],
                        "contact": ["call", "phone"],
                    }.get(t, []),
                ]
            ).strip()
        src = stable or meta.get("src") or meta.get("source")
        observed = _ts(meta.get("ts")) or time.time()
        vf, vt = _ts(meta.get("valid_from")), _ts(meta.get("valid_to"))
        imp = float(meta.get("importance") or IMPORTANCE.get(kind, 3))
        emb = embedder().docs([text + (" | " + kw if kw else "")])[0] if pre is None else np.asarray(pre, np.float32)
        ns = self.ns(tenant, self.target(tenant, user, kind, meta))
        speaker = user if ns.household else ""
        if kind in ("action", "event") and not stable:  # the same action logged twice (episode line + direct write)
            dup = ns.db.execute(
                "select id from fact where kind=? and text=? and superseded_by is null and abs(observed - ?) < 900 limit 1",
                (kind, text, observed),
            ).fetchone()
            if dup:
                return dup[0]
        keep = {k: v for k, v in meta.items() if k not in ("keywords", "relations")} | {"by": user}
        with ns.lock, _tx(ns.db) as db:
            fid = db.execute(
                "insert into fact(text,keywords,kind,src,importance,observed,valid_from,valid_to,emb,meta) values(?,?,?,?,?,?,?,?,?,?)",
                (text, kw, kind, src, imp, observed, vf, vt, emb.tobytes(), json.dumps(keep, ensure_ascii=False, default=str)),
            ).lastrowid
            db.execute("insert into fact_fts(rowid, body) values(?,?)", (fid, " ".join(fold(text + " " + kw))))
            if stable:  # an edited CRUD row: the old version stays, marked superseded
                db.execute(
                    "update fact set superseded_by=?, valid_to=coalesce(valid_to, ?) where src=? and id<>? and superseded_by is null",
                    (fid, vf or observed, stable, fid),
                )
            if meta.get("supersedes"):
                db.execute(
                    "update fact set superseded_by=?, valid_to=coalesce(valid_to, ?) where id=?",
                    (fid, vf or observed, int(meta["supersedes"])),
                )
            names = [str(n) for n in meta.get("entities") or []]
            if kind in ("person", "doctor") and meta.get("name"):
                self._person(db, kind, meta, speaker, fid)
            names += [
                str(meta[k])
                for k in {"medication": ("name", "prescribed_by"), "dose_event": ("medication",), "condition": ("name",)}.get(kind, ())
                if meta.get(k)
            ]
            for n in names:
                self._entity(db, n, None, (), fid)
            self._link_mentions(db, fid, text)
            rels = list(meta.get("relations") or [])
            if kind == "relation" and meta.get("src") and meta.get("dst"):
                rels.append([meta["src"], meta.get("rel") or "related to", meta["dst"]])
            for a_, rel, b_ in rels:
                ea, eb = self._entity(db, str(a_), None, (), fid), self._entity(db, str(b_), None, (), fid)
                db.execute("insert into edge(src, rel, dst, fact) values(?,?,?,?)", (ea, rel, eb, fid))
                if ns.household:  # 'Ravi son-of Amma': Amma's "son"/"beta" now means Ravi
                    word = re.sub(r"[-_ ]*(of|to|with)$", "", str(rel).lower()).replace("_", " ").strip()
                    pairs = [(b_, word, ea)]
                    if word in ("married", "spouse", "husband", "wife"):  # symmetric: each is the other's spouse
                        pairs = [(b_, "spouse", ea), (a_, "spouse", eb)]
                    for dst_name, w0, ent in pairs:
                        who = self._member_named(tenant, str(dst_name))
                        words = [w0, *RELATION_ALIASES.get(w0, "").split()]
                        if w0 == "spouse":
                            words += ["husband", "wife", *RELATION_ALIASES["husband"].split(), *RELATION_ALIASES["wife"].split()]
                        for w in words if who else ():
                            db.execute("insert or ignore into alias(norm, entity) values(?,?)", (f"{who}|{' '.join(fold(w))}", ent))
            ns.dirty = True
        if kind == "dose_event" and not str(src or "").startswith("extract:"):
            # an explicit dose (reminder confirm) wins over one extracted from the same conversation
            for f in self._doses_near(ns, meta.get("medication"), observed, extracted_only=True):
                with ns.lock, _tx(ns.db) as db:
                    db.execute("update fact set superseded_by=? where id=?", (fid, f))
                    ns.dirty = True
        if kind == "action":
            self._learn(tenant, user, ns)
        if kind == "episode":  # backend's episode lines 'Action: <line> (ok) | ref {...}' become first-class actions
            for i, m in enumerate(ACTION_LINE.finditer(text)):
                try:
                    ref = json.loads(m.group(3)) if m.group(3) else {}
                except ValueError:
                    ref = {}
                if ref:
                    tool = {"youtube": "play_youtube", "maps": "open_maps", "contact": "call_contact", "link": "open_link"}.get(
                        _ref_type(None, ref), str(ref.get("type") or "action")
                    )
                    self.write_sync(
                        tenant,
                        user,
                        "",
                        "action",
                        {
                            "tool": tool,
                            "ref": ref,
                            "line": m.group(1),
                            "result": "ok" if m.group(2) else "",
                            "ts": observed,
                            "src": f"episode:{fid}:action{i}",
                        },
                    )
        return fid

    def _learn(self, tenant: str, user: str, ns: NS, min_count: int = 3) -> None:
        """Preferences from repetition: the same video/channel/cab type/contact 3+ times becomes a preference fact
        with a confidence and the usual part of the day, superseding its previous version as the count grows."""
        rows = ns.db.execute(
            "select meta, observed from fact where kind='action' and superseded_by is null order by id desc limit 500"
        ).fetchall()
        groups: dict[tuple, list] = defaultdict(list)
        for raw, ts in rows:
            m = json.loads(raw or "{}")
            tool, ref, args = m.get("tool") or "", m.get("ref") or {}, m.get("args") or {}
            for what, val in (
                ("item", ref.get("title") or args.get("query") or args.get("name")),
                ("channel", ref.get("channel")),
                ("type", args.get("type")),
            ):
                if val:
                    groups[(tool, what, str(val))].append(ts)
        for (tool, what, val), tss in groups.items():
            n = len(tss)
            if n < min_count:
                continue
            hours = [datetime.fromtimestamp(t).hour for t in tss]
            parts = [next((p for p, (a, b) in PART_HOURS.items() if a <= h < b), "night") for h in hours]
            top = max(set(parts), key=parts.count)
            part = top if parts.count(top) / n >= 0.6 else None
            conf = round(min(0.95, 0.5 + 0.1 * n), 2)
            noun = {"play_youtube": ("watch" if what == "item" else "videos from"), "book_cab": "book", "call_contact": "call"}.get(
                tool, "use"
            )
            obj = f"'{val}'" if what == "item" else (f"{val} cabs" if what == "type" else val)
            text = (
                f"{user} likes to {noun} {obj}"
                + (" on YouTube" if tool == "play_youtube" else "")
                + (f", usually in the {part}" if part else "")
                + f" (seen {n} times; confidence {conf})."
            )
            key = re.sub(r"\W+", "-", f"{tool}-{what}-{val}".lower())[:80]
            old = ns.db.execute("select text from fact where src=? and superseded_by is null", (f"preference:learned-{key}",)).fetchone()
            if old and old[0] == text:
                continue
            self.write_sync(
                tenant,
                user,
                text,
                "preference",
                {
                    "id": f"learned-{key}",
                    "learned": True,
                    "confidence": conf,
                    "part": part,
                    "count": n,
                    "importance": 2.5 + conf,
                    "scope": "personal",
                    "title": text[:-1],
                },
            )

    def list(self, tenant: str, user: str, kind: str | None = None, q: str | None = None, limit: int = 50) -> list[dict]:
        """The son's memory editor: live facts for this person (her file + the household's), newest first, or
        best match first when q is given. id = '<scope>:<fact id>' for forget_id()."""
        out = []
        if q:
            p = self.retrieve_sync(tenant, user, q, 10**6, profile=False, recent=0, route=False, k=limit, log=False)
            for (owner, fid), it in zip(p.ids, p.items):
                if fid is not None and (not kind or it.kind == kind):
                    scope = "household" if owner.startswith("household-") else "personal"
                    out.append(
                        {
                            "id": f"{scope}:{fid}",
                            "kind": it.kind,
                            "text": it.text,
                            "score": it.score,
                            "source": it.source,
                            "scope": scope,
                            "ts": None,
                        }
                    )
            return out[:limit]
        for owner, scope in self._files(tenant, user):
            ns = self.ns(tenant, owner)
            sql = (
                "select id, kind, text, coalesce(valid_from, observed), src from fact where superseded_by is null"
                + (" and kind=?" if kind else "")
                + " order by id desc limit ?"
            )
            for fid, k, text, ts, src in ns.db.execute(sql, (kind, limit) if kind else (limit,)):
                out.append({"id": f"{scope}:{fid}", "kind": k, "text": text, "ts": ts, "source": src or f"fact:{fid}", "scope": scope})
        return sorted(out, key=lambda r: -(r["ts"] or 0))[:limit]

    def forget_id(self, tenant: str, user: str, id: str) -> bool:
        """Hide one fact (from list()); it stays in the file for audit."""
        scope, _, fid = str(id).partition(":")
        owner = dict((sc, o) for o, sc in self._files(tenant, user)).get(scope)
        if not owner or not fid.isdigit():
            raise ValueError(f"bad memory id {id!r}")
        ns = self.ns(tenant, owner)
        with ns.lock, _tx(ns.db) as db:
            n = db.execute("update fact set superseded_by=0, valid_to=coalesce(valid_to, ?) where id=?", (time.time(), int(fid))).rowcount
            ns.dirty = True
        return n > 0

    # alias names the backend feature-detects
    def list_facts(self, tenant: str, user: str, kind: str | None = None, q: str | None = None, limit: int = 100):
        return self.list(tenant, user, kind, q, limit)

    def forget_fact(self, tenant: str, user: str, fact_id: str) -> bool:
        return self.forget_id(tenant, user, fact_id)

    @staticmethod
    def _person(db, kind: str, meta: dict, speaker: str, fid: int) -> int:
        """One entity per person across names, scripts and nicknames; a same-named person with a different phone
        is someone else. Relation words ('son', 'beta', 'मेरा बेटा') are stored per speaker in a household file."""
        name = str(meta["name"])
        digits = re.sub(r"\D", "", str(meta.get("phone") or ""))[-10:]
        tel = f"tel:{digits}" if len(digits) >= 6 else None
        eid = None
        if tel:
            row = db.execute("select entity from alias where norm=?", (tel,)).fetchone()
            eid = row[0] if row else None
        if eid is None:
            for (cand,) in db.execute("select entity from alias where norm=?", (" ".join(fold(name)),)).fetchall():
                tels = {r[0] for r in db.execute("select norm from alias where entity=? and norm like 'tel:%'", (cand,))}
                if not tel or not tels or tel in tels:
                    eid = cand
                    break
        if eid is None:
            eid = db.execute("insert into entity(name, type) values(?,?)", (name, kind)).lastrowid
        rel = str(meta.get("relation") or ("doctor" if kind == "doctor" else ""))
        parts = [t for t in fold(name) if len(t) > 2 and t not in STOP and t not in TITLES]
        words = [
            name,
            rel,
            *RELATION_ALIASES.get(rel.lower(), "").split(),
            *(meta.get("aliases") or []),
            *(parts if parts != fold(name) else []),
        ]
        norms = [tel] if tel else []
        for w in words:
            an = " ".join(fold(str(w)))
            if an:
                norms.append(f"{speaker}|{an}" if speaker and set(an.split()) & RELATION_WORDS else an)
        for an in norms:
            db.execute("insert or ignore into alias(norm, entity) values(?,?)", (an, eid))
        db.execute("insert or ignore into mention(entity, fact) values(?,?)", (eid, fid))
        return eid

    def forget(self, tenant: str, user: str, kind: str, meta_id) -> int:
        """A deleted CRUD row: its facts (every version) stop being returned. Rows stay in the file for audit;
        `superseded_by = 0` hides them from every channel. Returns how many facts were hidden."""
        n = 0
        for u in dict.fromkeys((user, self.target(tenant, user, kind))):
            ns = self.ns(tenant, u)
            with ns.lock, _tx(ns.db) as db:
                n += db.execute(
                    "update fact set superseded_by=0, valid_to=coalesce(valid_to, ?) where src=?", (time.time(), f"{kind}:{meta_id}")
                ).rowcount
                ns.dirty = True
        return n

    @staticmethod
    def _link_mentions(db, fid: int, text: str) -> None:
        """Link a fact to every known entity whose name (or a word of it) appears in the text, so an episode like
        'Called Lakshmi' joins Lakshmi's graph at write time, before any LLM runs. Relation words ('beta') stay
        query-side only: in text they mislink ('haan beta')."""
        toks = fold(text)
        spans = list({" ".join(toks[i : i + n]) for n in (1, 2, 3) for i in range(len(toks) - n + 1)} - STOP)
        for i in range(0, len(spans), 900):
            chunk = spans[i : i + 900]
            for norm, eid, name in db.execute(
                f"select a.norm, e.id, e.name from alias a join entity e on e.id = a.entity where a.norm in ({','.join('?' * len(chunk))})",
                chunk,
            ):
                nm = fold(name)
                if norm == " ".join(nm) or (norm in nm and len(norm) > 2 and norm not in TITLES):
                    db.execute("insert or ignore into mention(entity, fact) values(?,?)", (eid, fid))

    @staticmethod
    def _entity(db, name: str, type_: str | None = None, aliases=(), fact: int | None = None) -> int:
        norm = " ".join(fold(name))
        row = db.execute("select entity from alias where norm=? limit 1", (norm,)).fetchone()
        eid = row[0] if row else db.execute("insert into entity(name, type) values(?,?)", (name, type_)).lastrowid
        for a in (name, *aliases):
            an = " ".join(fold(str(a)))
            if an:
                db.execute("insert or ignore into alias(norm, entity) values(?,?)", (an, eid))
        if fact is not None:
            db.execute("insert or ignore into mention(entity, fact) values(?,?)", (eid, fact))
        return eid

    def add_keywords(self, tenant: str, user: str, fid: int, keywords: str) -> None:
        """Append multi-script aliases to a fact: re-embed and re-index it (still one row, same id)."""
        ns = self.ns(tenant, user)
        text, kw = ns.db.execute("select text, keywords from fact where id=?", (fid,)).fetchone()
        kw = (kw + " " + keywords).strip()
        emb = embedder().docs([text + " | " + kw])[0]
        with ns.lock, _tx(ns.db) as db:
            db.execute("update fact set keywords=?, emb=? where id=?", (kw, emb.tobytes(), fid))
            db.execute("delete from fact_fts where rowid=?", (fid,))
            db.execute("insert into fact_fts(rowid, body) values(?,?)", (fid, " ".join(fold(text + " " + kw))))
            ns.dirty = True

    def _enrich(self, tenant: str, user: str, fid: int, where: str | None = None) -> None:
        try:
            from .extract import enrich

            enrich(self, tenant, user, fid, where)
        except Exception as e:  # background: never take the turn down, but leave a trace
            mark(f"{tenant}/{user}", "context_write_error", 0, error=repr(e)[:200])
