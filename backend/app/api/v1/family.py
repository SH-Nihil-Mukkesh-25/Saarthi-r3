"""Privacy-first family pairing, dose ring outcomes, and Remind Now endpoints (P2 B8)."""
from __future__ import annotations

import hmac
import secrets
import uuid
from datetime import UTC, date, datetime, timedelta
from pathlib import Path
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Request, status
from fastapi.responses import HTMLResponse
from pydantic import BaseModel, Field
from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family import letters as family_letters
from app.companion.family import medicine as family_medicine
from app.companion.family import memory as family_memory
from app.companion.family import tasks as family_tasks
from app.companion.family.brief import WEEK, build_brief
from app.companion.family.core import (
    claim_limiter,
    household_for_update,
    with_member_added,
    with_member_removed,
)
from app.companion.family.core import hash_token as _hash_token
from app.companion.family.core import members as _members
from app.companion.family.core import require_member as _require_member
from app.companion.family.core import require_valid_caregiver as _require_valid_caregiver
from app.core.auth import get_current_install_id
from app.core.logging import get_logger
from app.db.database import get_db
from app.db.models import FamilyHouseholdRow, FamilyReminderRow, SafetyEventRow, TaskRun
from app.db.models import Session as DbSession

router = APIRouter(prefix="/family", tags=["family"])
page_router = APIRouter(tags=["web"])
log = get_logger(__name__)
_FAMILY_HTML = Path(__file__).resolve().parents[2] / "web" / "family.html"


@page_router.get("/family", response_class=HTMLResponse, include_in_schema=False)
async def family_dashboard_page() -> HTMLResponse:
    return HTMLResponse(_FAMILY_HTML.read_text(encoding="utf-8"))


@page_router.get("/family/pair", response_class=HTMLResponse, include_in_schema=False)
async def family_pair_page() -> HTMLResponse:
    """Target of the QR on the senior's phone; the page reads ?code= and claims it."""
    return HTMLResponse(_FAMILY_HTML.read_text(encoding="utf-8"))

_DEMO_FAMILY_ID = "demo_meena_sundar"
_demo_doses: list[dict[str, str]] = [
    {"label": "Morning Medicine", "scheduled_hhmm": "08:00", "status": "taken"},
    {"label": "Evening Medicine", "scheduled_hhmm": "20:00", "status": "due"},
]
_demo_poke_label: str | None = None


class PairCreateRequest(BaseModel):
    elder_name: str = Field(default="Elder", min_length=1, max_length=40)
    consent_family_status: bool = False


class PairCreateResponse(BaseModel):
    family_id: str
    pairing_code: str
    pair_uri: str
    expires_at: str


class PairClaimRequest(BaseModel):
    # Optional: the QR carries only the code (unique among open codes).
    family_id: str | None = Field(default=None, min_length=3, max_length=64)
    pairing_code: str = Field(min_length=6, max_length=12)
    caregiver_name: str = Field(default="Family", min_length=1, max_length=40)


class PairClaimResponse(BaseModel):
    family_id: str
    caregiver_token: str
    caregiver_name: str


class ReminderOutcomeRequest(BaseModel):
    label: str = Field(min_length=1, max_length=64)
    scheduled_hhmm: str = Field(pattern=r"^\d{2}:\d{2}$")
    status: Literal["due", "taken", "skipped", "snoozed"]


class RemindNowRequest(BaseModel):
    label: str = Field(default="Medicine Check-In", min_length=1, max_length=64)


class DoseRingOut(BaseModel):
    label: str
    scheduled_hhmm: str
    status: str


class FamilyMemberOut(BaseModel):
    name: str
    language: str
    tasks_completed: int
    dose_status: str


class FamilyDayResponse(BaseModel):
    family_id: str
    caregiver_name: str
    consent_family_status: bool
    members: list[FamilyMemberOut]
    dose_rings: list[DoseRingOut]
    task_outcomes: list[dict[str, object]]
    safety_alerts: dict[str, int]
    pending_poke_label: str | None = None
    caregiver_language: str = "en"
    caregiver_relation: str | None = None


class FamilyBriefResponse(BaseModel):
    family_id: str
    summary: str
    consent_family_status: bool
    lang: str = "en"
    learned_week: str = ""


def _demo_day_payload() -> FamilyDayResponse:
    return FamilyDayResponse(
        family_id=_DEMO_FAMILY_ID,
        caregiver_name="Karthik",
        consent_family_status=True,
        members=[
            FamilyMemberOut(name="Meena", language="ta", tasks_completed=3, dose_status="taken"),
            FamilyMemberOut(name="Sundar", language="en", tasks_completed=2, dose_status="due"),
        ],
        dose_rings=[DoseRingOut(**d) for d in _demo_doses],
        task_outcomes=[
            {"category": "Display & Font Size", "outcome": "completed", "count": 3},
            {"category": "WhatsApp Calls", "outcome": "completed", "count": 2},
        ],
        safety_alerts={"scam_warnings_blocked": 1, "sensitive_holds": 1},
        pending_poke_label=_demo_poke_label,
    )


@router.post("/pair/create", response_model=PairCreateResponse, status_code=201)
async def create_pairing(
    body: PairCreateRequest,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> PairCreateResponse:
    if not body.consent_family_status:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Family status sharing consent must be enabled explicitly",
        )
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.install_id == install_id)
        )
    ).scalar_one_or_none()
    code = await _unused_code(db)
    expires = datetime.now(UTC) + timedelta(hours=24)
    if row is None:
        row = FamilyHouseholdRow(
            family_id=f"fam_{uuid.uuid4().hex[:12]}",
            install_id=install_id,
            elder_name=body.elder_name.strip(),
            pairing_code=code,
            pairing_expires_at=expires,
            consent_family_status=True,
        )
        db.add(row)
    else:
        row.elder_name = body.elder_name.strip()
        row.pairing_code = code
        row.pairing_expires_at = expires
        row.consent_family_status = True
    await db.commit()
    return PairCreateResponse(
        family_id=row.family_id,
        pairing_code=code,
        pair_uri=f"saarthi://pair?code={code}&id={row.family_id}",
        expires_at=expires.isoformat(),
    )


async def _unused_code(db: AsyncSession) -> str:
    """A 6-digit code no other household holds right now (the QR carries only the code)."""
    for _ in range(20):
        code = f"{secrets.randbelow(900000) + 100000:06d}"
        taken = (
            await db.execute(
                select(FamilyHouseholdRow.family_id).where(FamilyHouseholdRow.pairing_code == code)
            )
        ).first()
        if taken is None:
            return code
    raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="Try again")


@router.post("/pair/claim", response_model=PairClaimResponse)
async def claim_pairing(
    body: PairClaimRequest,
    request: Request,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> PairClaimResponse:
    client_key = request.client.host if request.client else "unknown"
    if claim_limiter.blocked(client_key):
        raise HTTPException(status_code=status.HTTP_429_TOO_MANY_REQUESTS, detail="Too many tries")
    code = body.pairing_code.strip()
    where = (
        FamilyHouseholdRow.family_id == body.family_id
        if body.family_id
        else FamilyHouseholdRow.pairing_code == code
    )
    row = (
        await db.execute(select(FamilyHouseholdRow).where(where).with_for_update())
    ).scalar_one_or_none()
    now = datetime.now(UTC)
    if (
        row is None
        or not row.consent_family_status
        or not row.pairing_code
        or not hmac.compare_digest(row.pairing_code, code)
    ):
        claim_limiter.fail(client_key)
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid pairing code")
    exp = row.pairing_expires_at
    if exp is not None:
        exp_utc = exp if exp.tzinfo is not None else exp.replace(tzinfo=UTC)
        if exp_utc < now:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN, detail="Pairing code expired"
            )

    raw_token = f"cg_{secrets.token_urlsafe(24)}"
    name = body.caregiver_name.strip()
    row.caregivers = with_member_added(row, _hash_token(raw_token), name)
    row.caregiver_name = name
    row.caregiver_relation = None
    # A new member is never silent: the phone says who joined on its next poll.
    row.connected_notice_pending = True
    row.pairing_code = None
    await db.commit()
    return PairClaimResponse(
        family_id=row.family_id,
        caregiver_token=raw_token,
        caregiver_name=row.caregiver_name,
    )


@router.post("/pair/revoke")
async def revoke_pairing(
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.install_id == install_id)
        )
    ).scalar_one_or_none()
    if row is not None:
        row.consent_family_status = False
        row.caregiver_token_hash = None
        row.caregivers = None
        row.pairing_code = None
        row.pending_poke_label = None
        # The family member's own details go too; only the bare household row remains.
        row.caregiver_name = None
        row.caregiver_relation = None
        row.caregiver_lang = None
        row.connected_notice_pending = False
        row.pending_contact_number = None
        row.setup_steps = None  # E19
        await db.execute(
            delete(FamilyReminderRow).where(FamilyReminderRow.family_id == row.family_id)
        )
        await db.execute(
            delete(SafetyEventRow).where(SafetyEventRow.household_id == row.family_id)
        )
        await family_tasks.purge(db, row.family_id)
        await family_letters.purge(db, row.family_id)
        row.consent_memory_share = False
        await db.commit()
        # Maga port M1: her shared memory file goes too.
        await family_memory.wipe_memory(row.family_id, row.install_id)
    return {"revoked": True}


@router.post("/reminders/outcome")
async def record_reminder_outcome(
    body: ReminderOutcomeRequest,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> DoseRingOut:
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.install_id == install_id)
        )
    ).scalar_one_or_none()
    if row is None or not row.consent_family_status:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Family status sharing consent is off",
        )
    existing = (
        await db.execute(
            select(FamilyReminderRow).where(
                FamilyReminderRow.family_id == row.family_id,
                FamilyReminderRow.label == body.label,
                FamilyReminderRow.scheduled_hhmm == body.scheduled_hhmm,
            )
        )
    ).scalar_one_or_none()
    if existing is None:
        existing = FamilyReminderRow(
            family_id=row.family_id,
            label=body.label,
            scheduled_hhmm=body.scheduled_hhmm,
            status=body.status,
        )
        db.add(existing)
    else:
        existing.status = body.status
        existing.updated_at = datetime.now(UTC)
    await db.commit()
    return DoseRingOut(
        label=existing.label,
        scheduled_hhmm=existing.scheduled_hhmm,
        status=existing.status,
    )


def _ring_status_today(row: FamilyReminderRow, today: date) -> str:
    """A ring set on an earlier day is due again today."""
    ts = row.updated_at
    if ts is None:
        return row.status
    ts = ts if ts.tzinfo else ts.replace(tzinfo=UTC)
    return row.status if ts.astimezone(family_letters.IST).date() == today else "due"


@router.get("/{family_id}/day", response_model=FamilyDayResponse)
async def get_family_day(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> FamilyDayResponse:
    if family_id == _DEMO_FAMILY_ID:
        return _demo_day_payload()
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
        )
    ).scalar_one_or_none()
    verified, member = _require_member(row, x_caregiver_token)
    rems = (
        await db.execute(
            select(FamilyReminderRow).where(FamilyReminderRow.family_id == verified.family_id)
        )
    ).scalars().all()
    run_count = len(
        (
            await db.execute(
                select(TaskRun.task_id)
                .join(DbSession, DbSession.session_id == TaskRun.session_id)
                .where(DbSession.install_id == verified.install_id)
            )
        ).scalars().all()
    )
    scam_count = len(
        (
            await db.execute(
                select(SafetyEventRow.id).where(
                    SafetyEventRow.household_id == verified.family_id,
                    SafetyEventRow.kind.in_(("scam_flagged", "scam_high")),
                )
            )
        ).all()
    )
    today = datetime.now(family_letters.IST).date()
    dose_rings = [
        DoseRingOut(
            label=r.label, scheduled_hhmm=r.scheduled_hhmm, status=_ring_status_today(r, today)
        )
        for r in sorted(rems, key=lambda r: r.scheduled_hhmm)
    ]
    top_status = dose_rings[0].status if dose_rings else "due"
    return FamilyDayResponse(
        family_id=verified.family_id,
        caregiver_name=member.get("name") or "Family",
        consent_family_status=verified.consent_family_status,
        members=[
            FamilyMemberOut(
                name=verified.elder_name,
                language="en",
                tasks_completed=run_count,
                dose_status=top_status,
            )
        ],
        dose_rings=dose_rings,
        task_outcomes=[{"category": "Guided Tasks", "outcome": "completed", "count": run_count}],
        safety_alerts={"scam_warnings_blocked": scam_count, "sensitive_holds": 0},
        pending_poke_label=verified.pending_poke_label,
        caregiver_language=member.get("lang") or "en",
        caregiver_relation=member.get("relation"),
    )


@router.get("/{family_id}/brief", response_model=FamilyBriefResponse)
async def get_family_brief(
    family_id: str,
    lang: Annotated[str | None, Query(pattern="^(en|ta|hi)$")] = None,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> FamilyBriefResponse:
    """One template line from counts (doses, scams, skills) plus the week's learning line."""
    now = datetime.now(UTC)
    if family_id == _DEMO_FAMILY_ID:
        b = build_brief([], lang=lang or "en", elder_name="", now=now)
        return FamilyBriefResponse(
            family_id=family_id, summary=b.summary, consent_family_status=True,
            lang=lang or "en", learned_week=b.learned_week,
        )
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
        )
    ).scalar_one_or_none()
    verified, member = _require_member(row, x_caregiver_token)
    use_lang = lang or member.get("lang") or "en"
    rows = (
        await db.execute(
            select(SafetyEventRow).where(
                SafetyEventRow.household_id == verified.family_id,
                SafetyEventRow.family_visible.is_(True),
                SafetyEventRow.ts >= now - WEEK,
            )
        )
    ).scalars().all()
    events = [
        {"kind": r.kind, "ts": _aware(r.ts), "params": dict(r.params or {})} for r in rows
    ]
    b = build_brief(events, lang=use_lang, elder_name=verified.elder_name, now=now)
    return FamilyBriefResponse(
        family_id=verified.family_id,
        summary=b.summary,
        consent_family_status=verified.consent_family_status,
        lang=use_lang,
        learned_week=b.learned_week,
    )


def _aware(ts: datetime) -> datetime:
    return ts if ts.tzinfo is not None else ts.replace(tzinfo=UTC)


@router.post("/{family_id}/remind-now")
async def trigger_remind_now(
    family_id: str,
    body: RemindNowRequest,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, str | bool]:
    global _demo_poke_label
    if family_id == _DEMO_FAMILY_ID:
        _demo_poke_label = body.label.strip()
        return {"queued": True, "label": _demo_poke_label}
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
        )
    ).scalar_one_or_none()
    verified = _require_valid_caregiver(row, x_caregiver_token)
    verified.pending_poke_label = body.label.strip()
    verified.pending_poke_at = datetime.now(UTC)
    await db.commit()
    return {"queued": True, "label": verified.pending_poke_label}


@router.get("/poke/poll")
async def poll_pending_poke(
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, object]:
    row = (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.install_id == install_id)
        )
    ).scalar_one_or_none()
    out: dict[str, object] = {"pending": False, "label": None}
    if row is None or not row.consent_family_status:
        return out
    if row.pending_poke_label:
        out = {"pending": True, "label": row.pending_poke_label}
        row.pending_poke_label = None
        row.pending_poke_at = None
    task = await family_tasks.next_for_phone(db, row)
    if task is not None:
        out["task"] = task
    if row.connected_notice_pending:
        # One-shot: the phone speaks "<name> is now connected" once.
        out["connected"] = {"name": row.caregiver_name, "relation": row.caregiver_relation}
        row.connected_notice_pending = False
    if row.pending_contact_number:
        # Relay only: the phone saves it on-device (memory_save) and the server forgets it.
        out["contact_number"] = row.pending_contact_number
        row.pending_contact_number = None
    medicines = family_medicine.take_pending(row)
    if medicines:
        # E04 relay: the phone saves them as FAMILY reminders (gated by medicine_from_family).
        out["medicines"] = medicines
    await db.commit()
    return out


class PhoneMemberOut(BaseModel):
    id: str
    name: str
    relation: str | None


async def _own_household(db: AsyncSession, install_id: str) -> FamilyHouseholdRow:
    row = (
        await db.execute(
            select(FamilyHouseholdRow)
            .where(FamilyHouseholdRow.install_id == install_id)
            .with_for_update()
        )
    ).scalar_one_or_none()
    if row is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No household")
    return row


# Registered before "/{family_id}/members" so "pair" is never read as a family id.
@router.get("/pair/members")
async def phone_list_members(
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[PhoneMemberOut]]:
    """B31: the elder's phone sees who is linked (names and relations only)."""
    row = await _own_household(db, install_id)
    return {
        "members": [
            PhoneMemberOut(
                id=str(m.get("id")), name=str(m.get("name") or "Family"), relation=m.get("relation")
            )
            for m in _members(row)
        ]
    }


@router.post("/pair/members/{member_id}/remove")
async def phone_remove_member(
    member_id: str,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    """B31: the elder removes one family member (a lost phone, a leaked code); others stay."""
    row = await _own_household(db, install_id)
    target = next((m for m in _members(row) if m.get("id") == member_id), None)
    if target is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No such member")
    row.caregivers = with_member_removed(row, member_id)
    if row.caregiver_token_hash and row.caregiver_token_hash == target.get("h"):
        row.caregiver_token_hash = None
    await db.commit()
    return {"removed": True}


class MemberOut(BaseModel):
    id: str
    name: str
    relation: str | None
    you: bool


async def _household(db: AsyncSession, family_id: str) -> FamilyHouseholdRow | None:
    return (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
        )
    ).scalar_one_or_none()


@router.get("/{family_id}/members")
async def list_members(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[MemberOut]]:
    """B31: who else is linked. Names and relations only, never a token or its hash."""
    row, me = _require_member(await _household(db, family_id), x_caregiver_token)
    return {
        "members": [
            MemberOut(
                id=str(m.get("id")),
                name=str(m.get("name") or "Family"),
                relation=m.get("relation"),
                you=m.get("id") == me.get("id"),
            )
            for m in _members(row)
        ]
    }


@router.post("/{family_id}/leave")
async def leave_household(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    """B31: one family member unlinks themself; the others keep their access."""
    row, me = _require_member(await household_for_update(db, family_id), x_caregiver_token)
    row.caregivers = with_member_removed(row, str(me.get("id")))
    if row.caregiver_token_hash and row.caregiver_token_hash == me.get("h"):
        row.caregiver_token_hash = None
    await db.commit()
    return {"left": True}
