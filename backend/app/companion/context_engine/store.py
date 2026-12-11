# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""One namespace: a per-person SQLite file and its in-RAM matrices; worker pools."""

from __future__ import annotations

import json
import sqlite3
import threading
from collections import OrderedDict, defaultdict
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from pathlib import Path

import numpy as np
import scipy.sparse as sp

from .embed import embedder
from .lexicon import (
    DATED,
    EMERGENCY_KINDS,
    EMERGENCY_RE,
    PROFILE_ORDER,
    RELATION_WORDS,
    STOP,
    _tokens,
    fold,
)

READ_POOL = ThreadPoolExecutor(max_workers=4, thread_name_prefix="ctx-read")


WRITE_POOL = ThreadPoolExecutor(max_workers=2, thread_name_prefix="ctx-write")  # LLM calls, off the read pool


# prefetch gets its own thread: a retrieve running on READ_POOL that waits on an embed queued on READ_POOL could deadlock
PREFETCH_POOL = ThreadPoolExecutor(max_workers=1, thread_name_prefix="ctx-prefetch")


TRACE_POOL = ThreadPoolExecutor(max_workers=1, thread_name_prefix="ctx-trace")  # X-ray records, off the read path


TRACE_KEEP = 200


SCHEMA = """
pragma journal_mode=wal; pragma synchronous=normal;
create table if not exists fact(id integer primary key, text text not null, keywords text not null default '',
  kind text not null, src text, importance real not null, observed real not null,
  valid_from real, valid_to real, superseded_by integer, emb blob not null, meta text);
create index if not exists fact_src on fact(src);
create virtual table if not exists fact_fts using fts5(body, content='', contentless_delete=1,
  tokenize="unicode61 remove_diacritics 2 categories 'L* N* Co Mn Mc'");
create table if not exists entity(id integer primary key, name text not null, type text);
create table if not exists alias(norm text not null, entity integer not null, primary key(norm, entity));
create table if not exists mention(entity integer not null, fact integer not null, primary key(entity, fact));
create table if not exists edge(src integer not null, rel text, dst integer not null, fact integer);
create table if not exists trace(id integer primary key, ts real not null, data text not null);
"""


@contextmanager
def _tx(db: sqlite3.Connection):
    db.execute("begin immediate")
    try:
        yield db
        db.execute("commit")
    except BaseException:
        db.execute("rollback")
        raise


# --- one namespace (tenant, user) ----------------------------------------------
class NS:
    def __init__(self, path: Path):
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path, check_same_thread=False, isolation_level=None)
        self.db.executescript(SCHEMA)
        try:  # files from before structured kinds
            self.db.execute("alter table fact add column meta text")
        except sqlite3.OperationalError:
            pass
        self.household = path.stem.startswith("household-")
        self.lock = threading.RLock()
        self.dirty, self.data_version, self.memo, self.gen = True, None, OrderedDict(), 0
        self.closed = False

    def close(self) -> None:
        """Close under the lock so the X-ray writer (another thread) never touches a closed connection."""
        with self.lock:
            if not self.closed:
                self.closed = True
                self.db.close()

    def fresh(self):
        """Reload the RAM view if we or another process wrote since the last load."""
        dv = self.db.execute("pragma data_version").fetchone()[0]
        if not self.dirty and dv == self.data_version:
            return
        with self.lock:
            self.dirty, self.data_version = False, dv
            self.memo.clear()
            self.gen += 1
            rows = self.db.execute(
                "select id,text,kind,src,importance,observed,valid_from,valid_to,superseded_by,emb,meta"
                " from fact where superseded_by is not 0 order by id"
            ).fetchall()  # 0 = forgotten
            self.meta = [json.loads(r[10]) if r[10] else {} for r in rows]
            self.ids = [r[0] for r in rows]
            self.row = {fid: i for i, fid in enumerate(self.ids)}
            self.text = [r[1] for r in rows]
            # what a retrieve could draw on (for the X-ray's "reads N of M tokens"); recomputed only on reload
            self.known_facts = sum(r[8] is None for r in rows)
            self.known_tokens = sum(_tokens(r[1]) for r in rows if r[8] is None)
            self.kind = [r[2] for r in rows]
            self.src = [r[3] for r in rows]
            self.imp = np.array([r[4] for r in rows], np.float32)
            self.when = np.array([r[6] if r[6] is not None else r[5] for r in rows], np.float64)
            self.until = np.array([r[7] if r[7] is not None else np.inf for r in rows], np.float64)
            self.old = np.array([r[8] is not None for r in rows], bool)
            self.episodes = sorted(
                (f for f in range(len(rows)) if self.kind[f] == "episode" and not self.old[f]), key=lambda f: -self.when[f]
            )
            # the always-on profile is the curated profile (family CRUD, learned preferences), not every claim the
            # extraction pulled out of a chat ("Joanna is writing a script" is not her profile)
            self.profile_rows = sorted(
                (
                    f
                    for f in range(len(rows))
                    if self.kind[f] in PROFILE_ORDER and not self.old[f] and not str(self.src[f] or "").startswith("extract")
                ),
                key=lambda f: (-self.imp[f], PROFILE_ORDER[self.kind[f]], f),
            )
            self.doses = [f for f in range(len(rows)) if self.kind[f] == "dose_event"]
            self.emerg = [self.kind[f] in EMERGENCY_KINDS and bool(EMERGENCY_RE.search(self.text[f])) for f in range(len(rows))]
            self.actions = sorted((f for f in range(len(rows)) if self.kind[f] == "action"), key=lambda f: -self.when[f])
            self.routines = [f for f in range(len(rows)) if self.kind[f] in ("routine", "preference") and not self.old[f]]
            self.E = np.vstack([np.frombuffer(r[9], np.float32) for r in rows]) if rows else np.zeros((0, embedder().dim), np.float32)
            ents = self.db.execute("select id, name from entity order by id").fetchall()
            erow = {e: i for i, (e, _) in enumerate(ents)}
            self.ent_name = [n for _, n in ents]
            self.alias = defaultdict(set)
            for norm, e in self.db.execute("select norm, entity from alias"):
                self.alias[norm].add(erow[e])
            men = [(erow[e], self.row[f]) for e, f in self.db.execute("select entity, fact from mention") if f in self.row]
            self.ent_facts = defaultdict(list)
            for e, f in men:
                self.ent_facts[e].append(f)
            edges = [(erow[s], erow[d]) for s, d in self.db.execute("select src, dst from edge")]
            ne, nf = len(ents), len(rows)
            self.ne = ne
            r = [e for e, _ in men] + [ne + f for _, f in men] + [a for a, _ in edges] + [b for _, b in edges]
            c = [ne + f for _, f in men] + [e for e, _ in men] + [b for _, b in edges] + [a for a, _ in edges]
            A = sp.csr_matrix((np.ones(len(r), np.float32), (r, c)), shape=(ne + nf, ne + nf))
            deg = np.asarray(A.sum(1)).ravel()
            deg[deg == 0] = 1
            self.PT = (sp.diags((1 / deg).astype(np.float32)) @ A).T.tocsr()

    # each channel returns fact rows, best first
    @staticmethod
    def top(s: np.ndarray, k: int = 50) -> list[int]:
        top = np.argpartition(-s, k)[:k] if len(s) > k else np.arange(len(s))
        return top[np.argsort(-s[top])].tolist()

    def bm25(self, toks: list[str], k: int = 50) -> list[int]:
        toks = [t for t in dict.fromkeys(toks) if t not in STOP]
        if not toks:
            return []
        rows = self.db.execute(
            "select rowid from fact_fts where fact_fts match ? order by rank limit ?", (" OR ".join(f'"{t}"' for t in toks), k)
        ).fetchall()
        return [self.row[r[0]] for r in rows if r[0] in self.row]

    def link(self, toks: list[str], user: str = "", relations: bool = True) -> list[int]:
        """Entity rows whose alias matches a 1-3 token span of the query. In a household file, relation words are
        stored per speaker ('amma|husband' -> Appa, 'appa|wife' -> Amma), so 'my son' resolves for whoever asks.
        relations=False (another member's own file) matches names only: her 'husband' is not the asker's."""
        hits: dict[int, int] = {}
        for n in (3, 2, 1):
            for i in range(len(toks) - n + 1):
                span = " ".join(toks[i : i + n])
                if n == 1 and span in STOP:
                    continue
                if not relations and set(toks[i : i + n]) & RELATION_WORDS:
                    continue
                for e in (*self.alias.get(span, ()), *self.alias.get(f"{user}|{span}", ())):
                    # a whole-name match beats a name part: "Ravi" is Ravi, not Ravi Kumar
                    hits[e] = max(hits.get(e, 0), n + 0.5 * (span == " ".join(fold(self.ent_name[e]))))
        return sorted(hits, key=lambda e: -hits[e])

    def entity_facts(self, ents: list[int], sim: np.ndarray, k: int = 50) -> list[int]:
        """Facts mentioning the linked entities: most entities matched first, then by query similarity."""
        count: dict[int, int] = defaultdict(int)
        for e in ents:
            for f in self.ent_facts.get(e, ()):
                count[f] += 1
        return sorted(count, key=lambda f: (-count[f], -sim[f]))[:k]

    def ppr(self, ents: list[int], dense_seeds: list[int], k: int = 50, alpha: float = 0.5, iters: int = 10) -> list[int]:
        """HippoRAG-2 style personalized PageRank: reset on linked entities (1) and dense top facts (0.05).
        10 iterations at damping 0.5 leave <0.1% of the mass unconverged.
        ponytail: full-graph power iteration, ~7 ms at 100k facts; push-style local PPR if one namespace gets that big"""
        if self.PT.nnz == 0:
            return []
        s = np.zeros(self.PT.shape[0], np.float32)
        s[ents] = 1.0
        s[[self.ne + f for f in dense_seeds]] += 0.05
        if s.sum() == 0:
            return []
        s /= s.sum()
        x = s.copy()
        for _ in range(iters):
            x = (1 - alpha) * s + alpha * (self.PT @ x)
        f = x[self.ne :].copy()
        f[dense_seeds] = 0  # the dense channel already ranks its seeds; surface what they lead to
        top = np.argpartition(-f, k)[:k] if len(f) > k else np.arange(len(f))
        return [int(i) for i in top[np.argsort(-f[top])] if f[i] > 0]

    def in_window(self, rng: tuple[float, float], now: float, k: int = 50) -> list[int]:
        a, b = rng
        rows = np.nonzero((self.when >= a) & (self.when < b))[0]
        rows = [f for f in rows.tolist() if self.kind[f] not in DATED or self.when[f] <= now]
        return sorted(rows, key=lambda f: (self.kind[f] not in DATED, -self.when[f]))[:k]
