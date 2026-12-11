# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""Read path: hybrid retrieval (BM25, dense, entity, graph, time) fused into a token-budgeted pack."""

from __future__ import annotations

import re
import time
from collections import defaultdict
from contextlib import ExitStack
from datetime import datetime

import numpy as np

from .contracts import ContextItem, ContextPack, mark
from .embed import embedder
from .lexicon import (
    ACK,
    CHANNELS,
    DATED,
    DAY,
    EMERGENCY_RE,
    EMERGENCY_TTL,
    EPISODIC,
    FIRST_PERSON,
    FIRST_PERSON_RE,
    INTENTS,
    PART_HOURS,
    RECENT_TALK,
    REF_FILLER,
    REF_TYPES,
    STATE_KINDS,
    T_JUST,
    TAU,
    WEEKDAYS,
    WHY,
    _compact,
    _hour_of,
    _ref_type,
    _tokens,
    classify,
    fold,
    time_range,
)
from .store import NS, PREFETCH_POOL, READ_POOL, TRACE_POOL
from .traces import _record_trace


class RetrieveMixin:
    """Engine methods: retrieve. Composed into Engine in engine.py."""

    def prefetch(self, tenant: str, user: str, partial_text: str = "", budget_tokens: int = 800) -> None:
        """Fire-and-forget: open the namespace, load its matrices, and retrieve on a partial transcript.
        A later retrieve() with the same (folded) text returns the memoized pack."""
        if self._prefetching:  # partials arrive faster than we need them; drop while one is in flight
            return
        self._prefetching = True

        def run():
            try:
                self.retrieve_sync(tenant, user, partial_text, budget_tokens, log=False)
            finally:
                self._prefetching = False

        PREFETCH_POOL.submit(run)

    # --- read path ---
    def retrieve_sync(
        self,
        tenant: str,
        user: str,
        query: str,
        budget_tokens: int = 800,
        *,
        now: float | None = None,
        channels: tuple[str, ...] = CHANNELS,
        weights: dict | None = None,
        profile: bool = True,
        cut: float = 0.4,
        k: int | None = None,
        profile_tokens: int = 150,
        rrf_k: int = 10,
        priors: bool = True,
        recent: int = 2,
        recent_tokens: int = 160,
        intent: str | None = None,
        route: bool = True,
        log: bool = True,
        session: str | None = None,
        trace: bool = True,
    ) -> ContextPack:
        """route=True picks an intent (call/medicine/health/routine/howto/conversational/general) and assembles the
        pack for it with its own token cap; route=False is the plain hybrid pack (used by the ranking benches)."""
        t0 = time.perf_counter()
        record = log and trace  # (`trace` is reused below for the pack's debug dict)
        now = time.time() if now is None else now
        toks = fold(query)
        sources = self._sources(tenant, user, toks)
        own = sources[0][2]
        # ponytail: per-namespace locks (taken in name order) serialize reads (~ms) so a reload never swaps arrays
        # mid-query; a read-write lock if one user ever needs parallel reads
        with ExitStack() as stack:
            for _, _, ns in sorted(sources, key=lambda x: x[1]):
                stack.enter_context(ns.lock)
            for _, _, ns in sources:
                ns.fresh()
            key = (
                tuple(toks),
                budget_tokens,
                channels,
                str(weights),
                profile,
                cut,
                k,
                rrf_k,
                priors,
                recent,
                intent,
                route,
                tuple((o, ns.gen) for _, o, ns in sources),
                int(now // 60),
            )
            pack = own.memo.get(key)
            trace: dict = {"memo": pack is not None}
            if pack is None:
                pack = self._retrieve(
                    sources,
                    user,
                    query,
                    toks,
                    budget_tokens,
                    now,
                    channels,
                    weights or {},
                    profile,
                    cut,
                    k,
                    profile_tokens,
                    rrf_k,
                    priors,
                    recent,
                    recent_tokens,
                    intent,
                    route,
                    trace,
                )
                own.memo[key] = pack
                if len(own.memo) > 16:
                    own.memo.popitem(last=False)
            else:
                trace |= pack.trace
                trace["memo"] = True
        out = ContextPack(items=list(pack.items), tokens=pack.tokens)
        out.ids = pack.ids  # (owner, fact id), parallel to items
        out.ms = (time.perf_counter() - t0) * 1000
        out.trace = trace
        if record:  # Context X-ray: hand the record to the trace thread (~10 us here)
            known = [(ns.known_facts, ns.known_tokens) for lb, _, ns in sources if lb != "member" and ns.ids]
            TRACE_POOL.submit(
                _record_trace,
                own,
                user,
                query,
                budget_tokens,
                out,
                getattr(pack, "whys", None),
                getattr(pack, "skipped", 0),
                trace.get("intent"),
                sum(k[0] for k in known),
                sum(k[1] for k in known),
            )
        if log and self.log:
            mark(
                session or f"{tenant}/{user}",
                "context",
                out.ms,
                provider="local",
                items=len(out.items),
                tokens=out.tokens,
                memo=trace["memo"],
                intent=trace.get("intent"),
            )
        return out

    def _retrieve(
        self,
        sources,
        user,
        query,
        toks,
        budget,
        now,
        channels,
        weights,
        profile,
        cut,
        k,
        profile_tokens,
        rrf_k,
        priors,
        recent,
        recent_tokens,
        intent,
        route,
        trace,
    ):
        t = time.perf_counter
        a = t()
        if not [x for x in toks if x not in ACK]:  # "thank you", "haan theek hai": no lookup, profile only
            trace["route"] = "none"
            channels = ()
        if route and intent is None:
            intent = classify(toks) if channels else "general"
        if route and intent == "howto":
            trace["intent"] = "howto"
            pack = ContextPack()
            pack.ids, pack.trace, pack.whys, pack.skipped = [], dict(trace), [], 0
            return pack
        need_vec = bool({"dense", "graph", "entity"} & set(channels)) or (route and intent is None)
        fut = READ_POOL.submit(embedder().query, query) if need_vec else None
        episodic = bool(set(toks) & EPISODIC)
        first_person = bool(FIRST_PERSON_RE.search(query)) or bool(set(toks) & FIRST_PERSON)
        recency_cue = bool(set(toks) & (T_JUST | RECENT_TALK))  # "what were we talking about", "abhi"
        rng = time_range(toks, now, query, episodic) if "time" in channels else None
        per = []
        for label, owner, ns in sources:  # lexical channels while the query embeds
            if not ns.ids:
                continue
            ranked: dict[str, list[int]] = {}
            if "bm25" in channels:
                ranked["bm25"] = ns.bm25(toks)
            ents = (
                ns.link(toks, user if ns.household else "", relations=label != "member")
                if ("entity" in channels or "graph" in channels)
                else []
            )
            if rng:
                ranked["time"] = ns.in_window(rng, now)
            elif episodic and first_person and "time" in channels:  # "did I take...?": no time word, lean on today
                ranked["time"] = ns.in_window((now - DAY, now), now)
            per.append((label, owner, ns, ranked, ents))
        q = fut.result() if fut is not None else None
        trace["embed_ms"] = (t() - a) * 1000
        if route and intent is None:
            intent = classify(toks, q)
        intent = intent if route else "general"
        spec = INTENTS[intent]
        if route and spec["budget"] is not None:
            budget = min(budget, spec["budget"])
        if intent == "call":  # a call needs the contact, not another member's medicines
            per = [x for x in per if x[0] != "member"]
        trace |= {"intent": intent, "time": rng is not None, "episodic": episodic, "sources": [o for _, o, *_ in per]}
        cands = []  # (score, label, owner, ns, row)
        ent_names = []
        found_by: dict[str, dict] = {}
        for label, owner, ns, ranked, ents in per:
            if q is not None:
                sim = ns.E @ q
                if "dense" in channels:
                    ranked["dense"] = ns.top(sim)
                if "entity" in channels and ents:
                    ranked["entity"] = ns.entity_facts(ents, sim)
                if "graph" in channels:
                    ranked["graph"] = ns.ppr(ents, ns.top(sim, 5))
            ent_names += [ns.ent_name[e] for e in ents]
            score: dict[int, float] = defaultdict(float)
            best: dict[int, tuple[float, str]] = {}
            sw = spec.get("weights", {}) if route else {}
            for ch, rows in ranked.items():
                # an explicit "dopahar"/"kal" is a strong cue
                w = weights.get(ch, sw.get(ch, 2.0 if ch == "time" and rng else 1.0))
                for r, f in enumerate(rows):
                    c = w / (rrf_k + r + 1)
                    score[f] += c
                    if c > best.get(f, (0, ""))[0]:
                        best[f] = (c, ch)
            found_by[owner] = best
            # recency is a signal only when she asks about recent things ("what did I do", "abhi", "talking about");
            # a plain "when did X happen?" over months of history must not favour the last session
            recency = rng is None and (recency_cue or (episodic and first_person))
            for f in score if priors else ():
                kind = ns.kind[f]
                if recency and kind in TAU:
                    score[f] *= 0.5 + 0.5 * np.exp(-max(0.0, now - ns.when[f]) / TAU[kind])
                score[f] *= 1 + 0.1 * ns.imp[f]
                # an old version (superseded) or an expired state (a stopped medicine) is down-weighted; a past event
                # with an end date is still true history
                if (ns.old[f] or (ns.until[f] <= now and kind in STATE_KINDS)) and rng is None:
                    score[f] *= 0.3
            cands += [(sc, label, owner, ns, f) for f, sc in score.items()]
        trace["entities"] = ent_names
        if route and not (intent == "health" or EMERGENCY_RE.search(query)):
            # an emergency (fainting, chest pain, a critical alert) is context for 30 minutes; after that a new
            # conversation must not open with "lie down, call Appa" unless she brings it up
            cands = [c for c in cands if not (c[3].emerg[c[4]] and now - c[3].when[c[4]] > EMERGENCY_TTL)]
        kinds = spec.get("kinds") if route else None
        if kinds:  # orient, don't filter: "call the person who has my spare key" needs the fact that names her
            cands = [(sc * (1.6 if ns.kind[f] in kinds else 1.0), lb, o, ns, f) for sc, lb, o, ns, f in cands]
        xb = float(spec.get("extracted_boost", 1.0)) if route else 1.0
        if xb != 1.0:  # a clean extracted fact beats the raw line it came from
            cands = [(sc * (xb if str(ns.src[f] or "").startswith("extract") else 1.0), lb, o, ns, f) for sc, lb, o, ns, f in cands]
        cands.sort(key=lambda c: -c[0])
        trace["search_ms"] = (t() - a) * 1000
        items, used, ids, taken = [], 0, [], set()

        whys = []

        seen_sets: list[set] = []

        def add(it: ContextItem, owner: str, f: int | None, cap: int, why: str = "profile") -> bool:
            nonlocal used
            n = _tokens(it.text)
            if used + n > cap:
                return False
            ts = set(fold(re.sub(r"^\[[^\]]*\]\s*", "", it.text)))  # same words (minus the date) = same item
            if len(ts) > 3 and any(len(ts & o) / len(ts | o) >= 0.8 for o in seen_sets):
                return True  # a duplicate costs nothing and adds nothing
            seen_sets.append(ts)
            items.append(it)
            whys.append(why)
            ids.append((owner, None if f is None else int(f)))
            used += n
            if f is not None:
                taken.add((owner, f))
            return True

        if route and spec.get("now"):  # "Now: Saturday 7:05 AM. Usual around now: Morning bhajans (6 am)."
            it = self._now_item(sources, now)
            if it:
                add(it, user, None, budget, "now")
        if route and spec.get("actions"):  # the exact past action, with its ref (video id/url, contact, link)
            for it, owner, f in self._past_actions(per, toks, rng, q, now):
                add(it, owner, f, budget, "recent")
        if route and intent == "call":  # the person she means, phrased from her side: "Amma is your wife. Phone: ..."
            for it, owner, f in self._contact_cards(per, user, now):
                add(it, owner, f, budget, "graph")
        if profile and not (route and intent == "call" and ent_names):  # always-on block, intent-specific kinds
            # (a call to a named person gets that person first, not the whole address book)
            pk = set(spec["profile"] if route else ("medication", "person", "routine"))
            cap = used + min(profile_tokens, budget // 3 if route else budget // 4)
            for label, owner, ns in sources:
                if label == "member" or not ns.ids:
                    continue
                rows = ns.profile_rows
                if route and intent in ("medicine", "health") and q is not None:  # the medicine she asked about first
                    rows = sorted(rows, key=lambda f: -float(ns.E[f] @ q))
                for f in rows:
                    if ns.kind[f] in pk and ns.until[f] > now and not add(self._item(ns, f, 1.0), owner, ns.ids[f], cap):
                        break
        if route and spec.get("doses"):  # "did I take my medicine?": today's status per medicine, no LLM
            for label, owner, ns in sources:
                if label != "household" and ns.ids:
                    for it, f in self._dose_status(ns, owner, now, toks, rng):
                        add(it, owner, f, budget)
        if recent and channels and (recency_cue or (rng and rng[1] >= now - DAY)) and (not route or spec.get("recent")):
            cap, got, ns = used + min(recent_tokens, budget // 4), 0, sources[0][2]
            for f in ns.episodes if ns.ids else ():
                if got >= recent:
                    break
                if ns.when[f] <= now and not (ns.emerg[f] and now - ns.when[f] > EMERGENCY_TTL):
                    if not add(self._item(ns, f, 1.0, compact=True), user, ns.ids[f], cap, "recent"):
                        break
                    got += 1
            trace["recent"] = got
        top = cands[0][0] if cands else 0
        nret = 0
        k_eff = k if k is not None else (spec.get("top_k") if route else None)
        if route and k is None and intent == "call" and not ent_names:  # "call the lady who..." needs the hop
            k_eff = None
        for sc, label, owner, ns, f in cands:
            if (owner, ns.ids[f]) in taken:
                continue
            if k_eff is not None and nret >= k_eff:
                break
            if k_eff is None and sc < cut * top:
                break
            if add(self._item(ns, f, sc), owner, ns.ids[f], budget, WHY.get(found_by[owner].get(f, (0, "dense"))[1], "vector")):
                nret += 1
            elif k_eff is None:
                break
        trace["pack_ms"] = (t() - a) * 1000
        pack = ContextPack(items=items, tokens=used)
        pack.ids, pack.trace, pack.whys, pack.skipped = ids, dict(trace), whys, max(0, len(cands) - nret)
        return pack

    def _past_actions(self, per, toks: list[str], rng, q, now: float, k: int = 3):
        """Rank her recent actions: recency, topic (query similarity + keyword hit + named entity), the time window
        she said ('kal', 'subah'), and the kind of thing she means (video/link/call/place)."""
        s = set(toks)
        want = {t for t, ws in REF_TYPES.items() if s & ws}
        for label, owner, ns, ranked, ents in per:
            if label != "personal" or not ns.actions:
                continue
            acts = [f for f in ns.actions[:300] if ns.when[f] <= now]
            if not acts:
                continue
            sim = ns.E[acts] @ q if q is not None else np.zeros(len(acts), np.float32)
            lo, hi = float(sim.min()), float(sim.max())
            hit = set(ranked.get("bm25", ())) | {f for e in ents for f in ns.ent_facts.get(e, ())}
            topical = any(t not in REF_FILLER for t in toks)  # "do that again" has no topic: newest wins
            scored = []
            for i, f in enumerate(acts):
                m = ns.meta[f]
                ref = m.get("ref") or {}
                age_h = max(0.0, now - ns.when[f]) / 3600
                fresh = 1 / (1 + age_h / 24)
                if topical:
                    sc = 0.3 * fresh + 0.4 * ((sim[i] - lo) / (hi - lo) if hi > lo else 0) + 0.25 * (f in hit)
                else:
                    sc = fresh
                if rng and rng[0] <= ns.when[f] < rng[1]:
                    sc += 0.3
                if want and _ref_type(m.get("tool"), ref) in want:
                    sc += 0.25
                scored.append((sc, f))
            for sc, f in sorted(scored, reverse=True)[:k]:
                yield self._item(ns, f, sc), owner, ns.ids[f]

    def _now_item(self, sources, now: float) -> ContextItem | None:
        """'Now: Saturday 07:05 AM. Usual around now: ...' from routines and learned preferences whose time matches."""
        d = datetime.fromtimestamp(now)
        hour = d.hour + d.minute / 60
        part = next((p for p, (a, b) in PART_HOURS.items() if a <= hour < b), "night")
        usual = []
        for label, owner, ns in sources:
            if label == "member" or not ns.ids:
                continue
            for f in ns.routines:
                m, text = ns.meta[f], ns.text[f]
                days = {WEEKDAYS[t] for t in fold(text) if t in WEEKDAYS}
                if days and d.weekday() not in days:
                    continue
                h = _hour_of(" ".join(map(str, [m.get("times") or "", m.get("schedule") or "", m.get("time") or ""])) or text)
                if (h is not None and abs(h - hour) <= 1.5) or (m.get("part") == part and ns.kind[f] == "preference"):
                    usual.append(str(m.get("title") or text)[:90])
        if not usual:
            return None
        return ContextItem(f"Now: {d:%A %I:%M %p}. Usual around now: {'; '.join(usual[:3])}.", "now", "now", 1.0)

    def _contact_cards(self, per, user: str, now: float):
        """One card per person the question resolves to: that person's defining entry, preferring the asker's own
        (her relation word, her name for them), rendered in second person for the asker."""
        seen = set()
        for label, owner, ns, ranked, ents in per:
            for e in ents:
                defs = [
                    f
                    for f in ns.ent_facts.get(e, ())
                    if ns.kind[f] in ("person", "doctor")
                    and not ns.old[f]
                    and ns.until[f] > now
                    and e in ns.alias.get(" ".join(fold(str(ns.meta[f].get("name") or ""))), ())
                ]
                if not defs:
                    continue
                mine = [f for f in defs if label == "personal" or ns.meta[f].get("by") == user or f"{user}'s" in ns.text[f].lower()]
                f = (mine or defs)[-1]
                m = ns.meta[f]
                name = str(m.get("name"))
                key = " ".join(fold(ns.ent_name[e]))
                if key in seen:
                    continue
                seen.add(key)
                rel = m.get("relation") or ("doctor" if ns.kind[f] == "doctor" else "")
                text = f"{name} is your {rel}." if mine and rel else f"{name}."
                phones = {ns.meta[g].get("phone") for g in defs if ns.meta[g].get("phone")}
                text += f" Phone: {m.get('phone') or next(iter(phones))}." if phones else " (no phone saved)"
                also = [a for a in m.get("aliases") or [] if a != name][:4]
                text += f" Also called: {', '.join(also)}." if also else ""
                yield ContextItem(text, "contact", ns.src[f] or f"fact:{ns.ids[f]}", 1.0), owner, ns.ids[f]

    @staticmethod
    def _item(ns: NS, f: int, score: float, compact: bool = False) -> ContextItem:
        text = _compact(ns.text[f]) if compact else ns.text[f]
        if ns.kind[f] in DATED:
            text = f"[{datetime.fromtimestamp(ns.when[f]):%a %d %b %Y %H:%M}] {text}"  # the year matters for "when"
        elif ns.kind[f] == "fact" and ns.src[f] and str(ns.src[f]).startswith("extract"):
            text = f"[{datetime.fromtimestamp(ns.when[f]):%d %b %Y}] {text}"  # when it was said
        if ns.old[f] or ns.until[f] < np.inf:
            text += f" (valid until {datetime.fromtimestamp(ns.until[f]):%d %b %Y})" if ns.until[f] < np.inf else " (outdated)"
        return ContextItem(
            text=text,
            kind="recent " + ns.kind[f] if compact else ns.kind[f],
            source=ns.src[f] or f"fact:{ns.ids[f]}",
            score=round(float(score), 4),
        )
