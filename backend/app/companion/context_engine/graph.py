# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""The family's Memory graph view (read-only)."""

from __future__ import annotations

import json
import time
from collections import defaultdict
from datetime import timedelta

from .lexicon import GRAPH_GENERIC, RELATION_WORDS, STOP, TITLES, _local, _tokens, fold


class GraphMixin:
    """Engine methods: graph. Composed into Engine in engine.py."""

    def graph(self, tenant: str, user: str, max_nodes: int = 150, facts_per_node: int = 30) -> dict:
        """The son's Memory graph (contracts: 'Son's app v3 data'). Read-only, a few ms.
        Nodes are the things her profile DEFINES (people, doctors, medicines, places, conditions, routines from the
        structured facts), labelled with their display name; every alias, script variant, name part or 'EUREPA 650'
        style variant folds into its owner; address fragments and bare alias words never become nodes. Entities the
        extraction found that match nothing are kept only if they're real (2+ live facts, not an alias or address
        word). Dose events attach to their medicine; episodes/actions sit on the nodes they mention or on her."""
        hid, h = self.household_of(tenant, user)
        me = next((m for m in (h or {}).get("members", []) if m["user"] == user), {"user": user})
        norm = lambda x: " ".join(fold(str(x or "")))  # noqa: E731
        my_names = {norm(x) for x in (user, me.get("name"), *(me.get("aliases") or [])) if x}
        center = "me"
        files = []
        for owner, scope in self._files(tenant, user):
            ns = self.ns(tenant, owner)
            with ns.lock:
                files.append(
                    (
                        scope,
                        ns.db.execute(
                            "select id, kind, text, observed, meta from fact where superseded_by is null order by id desc"
                        ).fetchall(),
                        ns.db.execute("select id, name, type from entity").fetchall(),
                        ns.db.execute("select norm, entity from alias").fetchall(),
                        ns.db.execute("select entity, fact from mention").fetchall(),
                        ns.db.execute("select src, rel, dst from edge").fetchall(),
                    )
                )
        kind_of = {
            "person": "person",
            "doctor": "doctor",
            "medication": "medicine",
            "place": "place",
            "condition": "condition",
            "routine": "routine",
        }
        nodes: dict[str, dict] = {center: {"id": center, "label": me.get("name") or user, "kind": "self", "scope": "personal", "facts": []}}
        alias_to: dict[str, str] = {k: center for k in my_names}
        addr_words: set[str] = set()
        rel_of: dict[str, str] = {}
        # 1. defining facts -> canonical nodes; a name always beats someone else's alias ('Priya' the granddaughter
        # is not 'Priya's house', even though the house lists 'priya' as an alias)
        defining = [
            (scope, kind, json.loads(meta or "{}"))
            for scope, rows, *_ in files
            for fid, kind, text, observed, meta in rows
            if kind in kind_of
        ]
        for scope, kind, m in defining:
            if (m.get("name") or m.get("title")) and norm(m.get("name") or m.get("title")) not in my_names:
                alias_to.setdefault(norm(m.get("name") or m.get("title")), f"n:{norm(m.get('name') or m.get('title'))}")
        for scope, kind, m in defining:
            name = m.get("name") or m.get("title")
            if not name or norm(name) in my_names:
                continue
            key = norm(name)
            nid = alias_to[key]
            n = nodes.setdefault(nid, {"id": nid, "label": str(name), "kind": kind_of[kind], "scope": scope, "facts": []})
            if scope == "household":
                n["scope"] = "household"
            parts = [t for t in fold(str(name)) if len(t) > 2 and t not in STOP and t not in TITLES]
            for a in (key, *(norm(x) for x in m.get("aliases") or []), *(parts if kind in ("person", "doctor") else [])):
                if a and a not in RELATION_WORDS:
                    alias_to.setdefault(a, nid)
            if kind == "place" and m.get("address"):
                addr_words |= set(fold(str(m["address"])))
            if kind in ("person", "doctor") and m.get("relation") and m.get("by") in (None, user):
                rel_of.setdefault(nid, str(m["relation"]))
        meds = [nid for nid, n in nodes.items() if n["kind"] == "medicine"]

        def owner_of(names: set[str]) -> str | None:
            for a in names:
                if a in alias_to:
                    return alias_to[a]
            for a in names:  # "eurepa 650" vs "eurepa": a medicine name variant
                for nid in meds:
                    k = nid[2:]
                    if a and (a.startswith(k + " ") or k.startswith(a + " ")):
                        return nid
            return None

        # 2. map every entity to an owner node (or a kept extra node, or nothing)
        edges, fact_nodes, live = [], {}, []
        for scope, rows, ents, aliases, mentions, rels in files:
            names_of = defaultdict(set)
            for a, e in aliases:
                names_of[e].add(a)
            facts = {fid: (kind, text, observed, json.loads(meta or "{}")) for fid, kind, text, observed, meta in rows}
            mentioned = defaultdict(set)
            for e, f in mentions:
                if f in facts:
                    mentioned[e].add(f)
            node_of = {}
            for eid, name, typ in ents:
                key = norm(name)
                nid = owner_of({key} | names_of[eid])
                if (
                    nid is None
                    and len(key) > 3
                    and key not in addr_words
                    and key not in GRAPH_GENERIC
                    and len(mentioned[eid]) >= 2
                    and not set(key.split()) <= (addr_words | GRAPH_GENERIC)
                ):
                    nid = f"n:{key}"
                    k = {"medication": "medicine", "drug": "medicine", "location": "place"}.get(str(typ or ""), "thing")
                    nodes.setdefault(nid, {"id": nid, "label": str(name), "kind": k, "scope": scope, "facts": []})
                    alias_to.setdefault(key, nid)
                    if k == "medicine":
                        meds.append(nid)
                node_of[eid] = nid
            for fid, (kind, text, observed, m) in facts.items():
                fid_s = f"{scope}:{fid}"
                live.append((scope, fid, kind, text, observed))
                fact_nodes[fid_s] = []
            for e, f in mentions:
                nid = node_of.get(e)
                if f in facts and nid and nid not in fact_nodes[f"{scope}:{f}"]:
                    fact_nodes[f"{scope}:{f}"].append(nid)
            for fid, (kind, text, observed, m) in facts.items():  # the defining fact and dose events find their node
                own = None
                if kind in kind_of and (m.get("name") or m.get("title")):
                    own = alias_to.get(norm(m.get("name") or m.get("title")))
                elif kind == "dose_event" and m.get("medication"):
                    own = owner_of({norm(m["medication"]), norm(fold(str(m["medication"]))[:1] and fold(str(m["medication"]))[0])})
                fs = fact_nodes[f"{scope}:{fid}"]
                if own and own not in fs:
                    fs.insert(0, own)
            for a, rel, b in rels:
                na, nb = node_of.get(a), node_of.get(b)
                if na and nb and na != nb:
                    edges.append({"src": na, "dst": nb, "rel": str(rel or "related")})
        # 3. facts on nodes (newest first, capped); a fact naming nothing sits on her node
        text_of = {f"{sc}:{fid}": (kind, text) for sc, fid, kind, text, _ in live}
        for fid_s, nids in fact_nodes.items():
            if not nids:
                nids.append(center)
            kind, text = text_of[fid_s]
            for nid in nids:
                n = nodes[nid]
                if len(n["facts"]) < facts_per_node:
                    n["facts"].append({"id": fid_s, "text": text, "kind": kind})
        keep = sorted((n for n in nodes.values() if n["id"] != center), key=lambda n: -len(n["facts"]))[: max_nodes - 1]
        kept = {center} | {n["id"] for n in keep}
        for n in keep:
            edges.append(
                {
                    "src": center,
                    "dst": n["id"],
                    "rel": rel_of.get(n["id"])
                    or {"medicine": "takes", "doctor": "sees", "place": "goes to", "condition": "has", "routine": "does"}.get(
                        n["kind"], "knows"
                    ),
                }
            )
        seen = set()
        edges = [
            e
            for e in edges
            if e["src"] in kept and e["dst"] in kept and (k := (e["src"], e["dst"], e["rel"])) not in seen and not seen.add(k)
        ]
        fact_nodes = {f: [x for x in nids if x in kept] or [center] for f, nids in fact_nodes.items()}
        by_kind: dict[str, int] = defaultdict(int)
        day0 = _local(time.time()).date()
        growth = {day0 - timedelta(days=i): 0 for i in range(6, -1, -1)}
        for scope, fid, kind, text, observed in live:
            by_kind[kind] += 1
            d = _local(observed).date()
            if d in growth:
                growth[d] += 1
        stats = {
            "facts": len(live),
            "tokens": sum(_tokens(t) for _, _, _, t, _ in live),
            "by_kind": dict(by_kind),
            "household": sum(1 for x in live if x[0] == "household"),
            "personal": sum(1 for x in live if x[0] == "personal"),
            "growth": [{"day": d.isoformat(), "n": n} for d, n in growth.items()],
        }
        return {"nodes": [nodes[center], *keep], "edges": edges, "center": center, "stats": stats, "fact_nodes": fact_nodes}
