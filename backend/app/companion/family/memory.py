"""Memory shared with the family (Maga port M1, Tier B).

Her phone keeps her memory. When she has turned on `memory_family_share` (OFF by default),
the phone syncs the facts she saved (people, medicines, places, routines) into the ported
context engine, one SQLite file per (family_id, install_id).
The family website reads them: Memory list and graph,
Remembers, X-ray. Forget on the phone deletes here; consent off or pairing revoke wipes the file.
"""

from __future__ import annotations

import asyncio
import json
from typing import Annotated, Any, Literal, get_args

from fastapi import APIRouter, Depends, Header, HTTPException, Path, Query, status
from pydantic import BaseModel, Field, field_validator
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.context_engine import make_engine
from app.companion.context_engine.engine import Engine
from app.companion.context_engine.lexicon import _describe
from app.companion.family.core import household_by_id, household_by_install, require_member
from app.companion.sensitive import contains_sensitive
from app.core.auth import get_current_install_id
from app.core.logging import get_logger
from app.db.database import get_db
from app.db.models import FamilyHouseholdRow

log = get_logger(__name__)
router = APIRouter(prefix="/family", tags=["family-memory"])

SharedKind = Literal[
    "person", "doctor", "medication", "condition", "place", "routine", "preference", "fact"
]
SHARED_KINDS = get_args(SharedKind)
ITEM_ID = r"^[A-Za-z0-9_.-]+$"
MAX_ITEMS = 200
MAX_LIST = 200
MAX_META_FIELDS = 20
MAX_META_CHARS = 1000
MAX_FACTS_PER_INSTALL = 2000
# Only these meta keys are accepted from the phone; engine-internal keys (_emb, src, scope,
# supersedes, deleted, entities, relations, keywords, ref, tool) are the server's alone.
ALLOWED_META = frozenset(
    {
        "name",
        "relation",
        "aliases",
        "dose",
        "times",
        "days",
        "food",
        "purpose",
        "prescribed_by",
        "title",
        "schedule",
        "address",
        "speciality",
        "clinic",
        "since",
        "notes",
        "part",
        "ts",
        "valid_from",
        "valid_to",
    }
)


def get_engine() -> Engine:
    """The process-wide engine; tests replace this with one rooted in a temp dir."""
    return make_engine()


def _no_secrets(value: str) -> str:
    if contains_sensitive(value):
        raise ValueError("memory text must not hold OTPs, PINs, card or account numbers")
    return value


class MemoryItemIn(BaseModel):
    id: str = Field(min_length=1, max_length=64, pattern=ITEM_ID)
    kind: SharedKind
    text: str = Field(default="", max_length=500)
    meta: dict[str, Any] = Field(default_factory=dict)

    @field_validator("text")
    @classmethod
    def _text_is_clean(cls, value: str) -> str:
        return _no_secrets(value)

    @field_validator("meta")
    @classmethod
    def _meta_is_small_and_clean(cls, value: dict[str, Any]) -> dict[str, Any]:
        if len(value) > MAX_META_FIELDS:
            raise ValueError("too many meta fields")
        unknown = set(value) - ALLOWED_META
        if unknown:
            raise ValueError(f"unknown meta fields: {sorted(unknown)[:5]}")
        for v in value.values():
            items = v if isinstance(v, list) else [v]
            if not all(x is None or isinstance(x, (str, int, float, bool)) for x in items):
                raise ValueError("meta values must be scalars or lists of scalars")
        flat = " ".join(str(v) for v in value.values())
        if len(flat) > MAX_META_CHARS:
            raise ValueError("meta too large")
        _no_secrets(flat)
        return value


class MemoryDeleteIn(BaseModel):
    id: str = Field(min_length=1, max_length=64, pattern=ITEM_ID)
    kind: SharedKind


class SyncIn(BaseModel):
    upserts: list[MemoryItemIn] = Field(default_factory=list, max_length=MAX_ITEMS)
    deletes: list[MemoryDeleteIn] = Field(default_factory=list, max_length=MAX_ITEMS)
    # True: `upserts` is everything she has saved now; synced rows not in it are deleted.
    replace: bool = False


class ConsentIn(BaseModel):
    on: bool


async def _phone_household(db: AsyncSession, install_id: str) -> FamilyHouseholdRow:
    row = await household_by_install(db, install_id)
    if row is None or not row.consent_family_status:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Not paired")
    return row


async def _shared_household(
    db: AsyncSession, family_id: str, caregiver_token: str | None
) -> FamilyHouseholdRow:
    row, _ = require_member(await household_by_id(db, family_id), caregiver_token)
    if not row.consent_memory_share:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Memory sharing is off")
    return row


async def wipe_memory(family_id: str, install_id: str) -> None:
    """Delete her server memory file. Called on consent off and on pairing revoke, after the
    consent is already off in the DB, so a failed delete must not fail the request; it is logged
    and the file is unreadable anyway (every read route checks the consent)."""
    try:
        await asyncio.to_thread(get_engine().wipe, family_id, install_id)
    except (OSError, ValueError) as e:
        log.error("family_memory_wipe_failed", family_id=family_id, reason=type(e).__name__)


@router.post("/phone/memory/consent")
async def set_memory_consent(
    body: ConsentIn,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    row = await _phone_household(db, install_id)
    row.consent_memory_share = body.on
    await db.commit()
    if not body.on:
        await wipe_memory(row.family_id, row.install_id)
    return {"on": body.on}


def _apply_sync(eng: Engine, fam: str, install: str, body: SyncIn, name: str) -> tuple[int, int]:
    """Apply one sync. Facts with no text are described with her name (the engine would use the
    install id, which the family must never see)."""
    for d in body.deletes:
        eng.purge(fam, install, d.kind, d.id)
    gone = 0
    if body.replace:
        keep = {f"{it.kind}:{it.id}" for it in body.upserts}
        gone = eng.purge_except(fam, install, SHARED_KINDS, keep)
    for it in body.upserts:
        if not _unchanged(eng, fam, install, it):
            meta = {**it.meta, "id": it.id}
            text = it.text or _describe(name, it.kind, meta)
            if contains_sensitive(text):  # the built line is checked too, not only its parts
                continue
            eng.write_sync(fam, install, text, it.kind, meta)
    return len(body.upserts), len(body.deletes) + gone


def _live_facts(eng: Engine, fam: str, install: str) -> int:
    ns = eng.ns(fam, install)
    return int(ns.db.execute("select count(*) from fact where superseded_by is null").fetchone()[0])


def _unchanged(eng: Engine, fam: str, install: str, it: MemoryItemIn) -> bool:
    """A snapshot resends every fact; skip rewriting one whose text and meta are the same."""
    ns = eng.ns(fam, install)
    row = ns.db.execute(
        "select meta from fact where src=? and superseded_by is null order by id desc limit 1",
        (f"{it.kind}:{it.id}",),
    ).fetchone()
    if row is None:
        return False
    old = json.loads(row[0] or "{}")
    return all(old.get(k) == v for k, v in {**it.meta, "id": it.id}.items()) and not it.text


@router.post("/phone/memory/sync")
async def sync_memory(
    body: SyncIn,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, int]:
    row = await _phone_household(db, install_id)
    if not row.consent_memory_share:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Memory sharing is off")
    eng = get_engine()
    have = await asyncio.to_thread(_live_facts, eng, row.family_id, row.install_id)
    if (0 if body.replace else have) + len(body.upserts) > MAX_FACTS_PER_INSTALL:
        raise HTTPException(status_code=413, detail="Too many memories to share")
    up, de = await asyncio.to_thread(
        _apply_sync, eng, row.family_id, row.install_id, body, row.elder_name
    )
    log.info("family_memory_sync", family_id=row.family_id, upserts=up, deletes=de)
    return {"upserts": up, "deletes": de}


@router.get("/{family_id}/memory")
async def list_memory(
    family_id: str,
    kind: SharedKind | None = None,
    q: Annotated[str | None, Query(max_length=120)] = None,
    limit: Annotated[int, Query(ge=1, le=MAX_LIST)] = 100,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    row = await _shared_household(db, family_id, x_caregiver_token)
    eng = get_engine()
    facts = await asyncio.to_thread(eng.list, row.family_id, row.install_id, kind, q, limit)
    return {"facts": facts}


@router.delete("/{family_id}/memory/{fact_id}")
async def hide_memory(
    family_id: str,
    fact_id: Annotated[str, Path(max_length=40, pattern=r"^(personal|household):\d+$")],
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    """The family hides a fact from the Memory pages (Maga's memory editor)."""
    row = await _shared_household(db, family_id, x_caregiver_token)
    eng = get_engine()
    try:
        ok = await asyncio.to_thread(eng.forget_id, row.family_id, row.install_id, fact_id)
    except ValueError:
        ok = False
    if not ok:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No such memory")
    return {"hidden": True}


@router.get("/{family_id}/memory/graph")
async def memory_graph(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    row = await _shared_household(db, family_id, x_caregiver_token)
    return await asyncio.to_thread(get_engine().graph, row.family_id, row.install_id)


@router.get("/{family_id}/context-traces")
async def context_traces(
    family_id: str,
    limit: Annotated[int, Query(ge=1, le=50)] = 20,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    """X-ray: what Saarthi looked at for her replies. Empty unless Maga mode records turns."""
    row = await _shared_household(db, family_id, x_caregiver_token)
    eng = get_engine()
    traces = await asyncio.to_thread(eng.traces, row.family_id, row.install_id, limit)
    return {"traces": traces}
