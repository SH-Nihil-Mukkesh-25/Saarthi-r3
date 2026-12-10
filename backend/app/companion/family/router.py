"""Family Link endpoints that extend family.py: caregiver profile (more added per task)."""

from __future__ import annotations

import re
from datetime import UTC, datetime
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Header, HTTPException, Query, status
from pydantic import BaseModel, Field, field_validator
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family import letters as family_letters
from app.companion.family import tasks as family_tasks
from app.companion.family.ask import answer_question
from app.companion.family.brief import skill_list
from app.companion.family.core import (
    household_by_id,
    household_by_install,
    household_for_update,
    publish,
    record_server_event,
    require_member,
    require_valid_caregiver,
    with_member_changed,
)
from app.companion.family.nudges import WINDOW as NUDGE_WINDOW
from app.companion.family.nudges import build_nudges
from app.companion.sensitive import contains_sensitive
from app.core.auth import get_current_install_id
from app.db.database import get_db
from app.db.models import SafetyEventRow

router = APIRouter(prefix="/family", tags=["family"])

Relation = Literal[
    "son", "daughter", "grandson", "granddaughter", "nephew", "niece", "sibling", "spouse", "other"
]
Lang = Literal["en", "ta", "hi"]


class ProfileIn(BaseModel):
    display_name: str = Field(min_length=1, max_length=40)
    relation: Relation
    language: Lang

    @field_validator("display_name")
    @classmethod
    def _name_is_a_name(cls, value: str) -> str:
        value = value.strip()
        if not value or contains_sensitive(value) or any(ch.isdigit() for ch in value):
            raise ValueError("display name must be a name")
        return value


_PHONE_RE = re.compile(r"^\+?[0-9]{6,15}$")


class ContactNumberIn(BaseModel):
    phone: str = Field(min_length=6, max_length=24)

    @field_validator("phone")
    @classmethod
    def _is_phone_number(cls, value: str) -> str:
        compact = re.sub(r"[\s-]", "", value)
        if not _PHONE_RE.fullmatch(compact):
            raise ValueError("phone must be digits with an optional leading +")
        return compact


class ProfileOut(BaseModel):
    display_name: str
    relation: str
    language: str


@router.post("/{family_id}/profile", response_model=ProfileOut)
async def set_caregiver_profile(
    family_id: str,
    body: ProfileIn,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> ProfileOut:
    row, member = require_member(await household_for_update(db, family_id), x_caregiver_token)
    first_time = member.get("relation") is None
    row.caregivers = with_member_changed(
        row,
        str(member.get("id")),
        name=body.display_name,
        relation=body.relation,
        lang=body.language,
    )
    # The household fields hold the latest profile: the phone's "connected" notice reads them.
    row.caregiver_name = body.display_name
    row.caregiver_relation = body.relation
    row.caregiver_lang = body.language
    public = None
    if first_time:
        row.connected_notice_pending = True
        public = await record_server_event(
            db,
            row,
            kind="pairing_connected",
            severity="info",
            summary_key="family.pairing.connected",
            params={"label": body.display_name},
        )
    await db.commit()
    publish(row.family_id, public)
    return ProfileOut(
        display_name=body.display_name, relation=body.relation, language=body.language
    )


@router.get("/{family_id}/skills")
async def list_skills(
    family_id: str,
    lang: Lang | None = None,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, str]]]:
    """The verified starter-curriculum skills, titled in the caregiver's language."""
    _, member = require_member(await household_by_id(db, family_id), x_caregiver_token)
    return {"skills": skill_list(lang or member.get("lang") or "en")}


# ---- family-sent guided tasks (L7) ---------------------------------------------------------


class TaskIn(BaseModel):
    skill_id: str = Field(min_length=3, max_length=64)


class AnswerIn(BaseModel):
    answer: family_tasks.Answer


@router.post("/{family_id}/tasks", status_code=status.HTTP_201_CREATED)
async def send_task(
    family_id: str,
    body: TaskIn,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    row = require_valid_caregiver(await household_by_id(db, family_id), x_caregiver_token)
    task = await family_tasks.create_task(db, row, body.skill_id)
    public = await record_server_event(
        db,
        row,
        kind="task_sent",
        severity="info",
        summary_key="family.task.sent",
        params={"skill_id": task.skill_id},
    )
    await db.commit()
    publish(row.family_id, public)
    return family_tasks.to_public(task)


@router.get("/{family_id}/tasks")
async def get_tasks(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    row = require_valid_caregiver(await household_by_id(db, family_id), x_caregiver_token)
    rows = await family_tasks.list_tasks(db, row.family_id)
    await db.commit()  # persists lazy expiry
    return {"tasks": [family_tasks.to_public(r) for r in rows]}


@router.post("/phone/tasks/{task_id}/answer")
async def answer_task(
    task_id: str,
    body: AnswerIn,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    row = await household_by_install(db, install_id)
    if row is None or not row.consent_family_status:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No such task")
    task = await family_tasks.answer_task(db, row, task_id, body.answer)
    kind, key = family_tasks.ANSWER_EVENT[body.answer]
    public = await record_server_event(
        db, row, kind=kind, severity="info", summary_key=key, params={"skill_id": task.skill_id}
    )
    await db.commit()
    publish(row.family_id, public)
    return family_tasks.to_public(task)


# ---- ask about the day (L9) ----------------------------------------------------------------


class AskIn(BaseModel):
    question: str = Field(min_length=2, max_length=200)
    lang: Lang | None = None


@router.post("/{family_id}/ask")
async def ask_about_day(
    family_id: str,
    body: AskIn,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    """Closed verdict + the event rows used; template text, never LLM prose."""
    row, member = require_member(await household_by_id(db, family_id), x_caregiver_token)
    return await answer_question(
        db, row.family_id, body.question.strip(), body.lang or member.get("lang") or "en"
    )


@router.post("/{family_id}/contact-number")
async def send_contact_number(
    family_id: str,
    body: ContactNumberIn,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    """Memory M1.3: queue the family member's own number for the phone's next poll.

    The server is a relay only: the poll hands the number over once and clears it, and no
    event or log line carries it. The phone keeps it on-device only when memory_save is ON.
    """
    row = require_valid_caregiver(await household_by_id(db, family_id), x_caregiver_token)
    row.pending_contact_number = body.phone
    await db.commit()
    return {"queued": True}


# ---- daily letters (E12) -------------------------------------------------------------------


@router.get("/{family_id}/letters")
async def daily_letters(
    family_id: str,
    lang: Annotated[Lang | None, Query()] = None,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    _, member = require_member(await household_by_id(db, family_id), x_caregiver_token)
    use_lang = lang or member.get("lang") or "en"
    return {
        "letters": await family_letters.letters(
            db, family_id, lang=str(use_lang), now=datetime.now(UTC)
        )
    }


# ---- nudges with evidence (E22) ------------------------------------------------------------


@router.get("/{family_id}/nudges")
async def family_nudges(
    family_id: str,
    lang: Annotated[Lang | None, Query()] = None,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    _, member = require_member(await household_by_id(db, family_id), x_caregiver_token)
    now = datetime.now(UTC)
    rows = (
        await db.execute(
            select(SafetyEventRow).where(
                SafetyEventRow.household_id == family_id,
                SafetyEventRow.family_visible.is_(True),
                SafetyEventRow.ts >= now - NUDGE_WINDOW,
            )
        )
    ).scalars()
    events = [
        {
            "id": r.id,
            "kind": r.kind,
            "ts": r.ts if r.ts.tzinfo else r.ts.replace(tzinfo=UTC),
            "params": dict(r.params or {}),
        }
        for r in rows
    ]
    return {"nudges": build_nudges(events, lang=str(lang or member.get("lang") or "en"), now=now)}
