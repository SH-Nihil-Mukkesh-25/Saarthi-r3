# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""Context X-ray: the packs served for her replies, newest first."""

from __future__ import annotations

import json
import time

from .contracts import ContextPack, mark
from .store import NS, TRACE_KEEP, TRACE_POOL


def _record_trace(
    ns: NS, user: str, query: str, budget: int, pack: ContextPack, whys, skipped: int, intent, known_facts: int = 0, known_tokens: int = 0
) -> None:
    """Runs on the trace thread. It writes through the namespace's own connection under its lock: a second
    connection's commit would bump `pragma data_version` and force a full RAM reload on the next read."""
    try:
        items = []
        for k, ((owner, fid), it) in enumerate(zip(pack.ids, pack.items)):
            scope = "personal" if owner == user else ("household" if owner.startswith("household-") else f"member:{owner}")
            items.append(
                {
                    "id": f"{scope}:{fid}" if fid is not None else it.kind,
                    "kind": it.kind,
                    "text": it.text,
                    "score": it.score,
                    "scope": scope,
                    "why": (whys or [])[k] if whys and k < len(whys) else "profile",
                }
            )
        rec = {
            "ts": time.time(),
            "query": query,
            "intent": intent or "general",
            "budget": budget,
            "used_tokens": pack.tokens,
            "latency_ms": round(pack.ms, 3),
            "items": items,
            "skipped": int(skipped or 0),
            "known_facts": known_facts,
            "known_tokens": known_tokens,
        }
        data = json.dumps(rec, ensure_ascii=False)
        with ns.lock:
            if ns.closed:  # evicted from the LRU meanwhile: drop the record rather than touch a closed handle
                return
            cur = ns.db.execute("insert into trace(ts, data) values(?, ?)", (rec["ts"], data))
            if cur.lastrowid % 50 == 0:
                ns.db.execute("delete from trace where id <= ?", (cur.lastrowid - TRACE_KEEP,))
    except Exception as e:  # never break a turn for the X-ray
        mark("trace", "context_trace_error", 0, error=repr(e)[:200])


class TraceMixin:
    """Engine methods: traces. Composed into Engine in engine.py."""

    def clear_traces(self, tenant: str, user: str) -> int:
        """Drop this user's X-ray history (e.g. after lookups that shouldn't have been recorded)."""
        TRACE_POOL.submit(lambda: None).result()
        ns = self.ns(tenant, user)
        with ns.lock:
            return ns.db.execute("delete from trace").rowcount

    def traces(self, tenant: str, user: str, limit: int = 20) -> list[dict]:
        """Context X-ray: the last retrieve() packs served for this user, newest first (contracts, Round-6)."""
        TRACE_POOL.submit(lambda: None).result()  # flush what's queued
        ns = self.ns(tenant, user)
        rows = ns.db.execute("select id, data from trace order by id desc limit ?", (int(limit),)).fetchall()
        return [json.loads(d) | {"id": i} for i, d in rows]
