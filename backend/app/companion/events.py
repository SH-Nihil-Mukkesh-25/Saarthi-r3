"""CompanionEvent: the only shape the family ever sees, plus an in-process live broker.

params may hold only enum values, counts, ids, HH:MM dose times and short family-entered labels.
Any free-text key or any value that looks like an OTP, PIN, Aadhaar, PAN, card or account
number is rejected.
"""

from __future__ import annotations

import asyncio
import json
import re
from collections import defaultdict
from collections.abc import AsyncIterator
from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.companion.sensitive import contains_sensitive

EventKind = Literal[
    "scam_flagged",
    "scam_high",
    "dose_taken",
    "dose_snoozed",
    "missed_dose",
    "red_flag",
    "task_sent",
    "task_accepted",
    "task_declined",
    "task_stopped",
    "task_done",
    "read_done",
    "skill_learned",
    "pairing_connected",
    "consent_changed",
]
Severity = Literal["info", "warn", "high"]

SCAM_TYPES = frozenset(
    {"otp", "kyc", "prize", "digital_arrest", "remote_access", "upi_collect", "phishing_link"}
)
SOURCES = frozenset({"sms", "whatsapp", "screen", "share", "call"})
CONSENT_KEYS = frozenset(
    {
        "scam_read_messages",
        "share_with_family",
        "emergency_sharing",
        "camera_reading",
        "medicine_from_family",
        "memory_save",
    }
)
_ID_RE = re.compile(r"^[a-z][a-z0-9_]{0,47}$")
# Curriculum skill ids are dotted ("wa.video_call").
_SKILL_ID_RE = re.compile(r"^[a-z][a-z0-9_]{0,23}(\.[a-z][a-z0-9_]{0,23}){0,2}$")
_SUMMARY_KEY_RE = re.compile(r"^[a-z][a-z_]*(\.[a-z][a-z_]*){1,4}$")
# Local dose time, 24-hour HH:MM. No date, no medicine detail.
_DOSE_TIME_RE = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
_LABEL_MAX = 40
_COUNT_MAX = 10_000


def _check_enum(allowed: frozenset[str]) -> Any:
    def check(value: Any) -> None:
        if not isinstance(value, str) or value not in allowed:
            raise ValueError("value not in allowed set")

    return check


def _check_count(value: Any) -> None:
    if isinstance(value, bool) or not isinstance(value, int) or not 0 <= value <= _COUNT_MAX:
        raise ValueError("count must be an integer 0..10000")


def _check_id(value: Any) -> None:
    if not isinstance(value, str) or not _ID_RE.match(value):
        raise ValueError("id must be lower_snake_case")


def _check_skill_id(value: Any) -> None:
    if not isinstance(value, str) or not _SKILL_ID_RE.match(value):
        raise ValueError("skill_id must be a curriculum id")


def _check_label(value: Any) -> None:
    if not isinstance(value, str) or not 0 < len(value) <= _LABEL_MAX:
        raise ValueError("label must be 1..40 characters")
    if contains_sensitive(value):
        raise ValueError("label looks like a sensitive number")


def _check_dose_time(value: Any) -> None:
    if not isinstance(value, str) or not _DOSE_TIME_RE.match(value):
        raise ValueError("dose_time must be HH:MM")


def _check_bool(value: Any) -> None:
    if not isinstance(value, bool):
        raise ValueError("must be a boolean")


_PARAM_CHECKS: dict[str, Any] = {
    "count": _check_count,
    "label": _check_label,
    "skill_id": _check_skill_id,
    "task_id": _check_id,
    "scam_type": _check_enum(SCAM_TYPES),
    "source": _check_enum(SOURCES),
    "consent_key": _check_enum(CONSENT_KEYS),
    "consent_on": _check_bool,
    "dose_time": _check_dose_time,
}


class CompanionEvent(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=False)

    id: str = Field(pattern=r"^[0-9a-fA-F-]{36}$")
    ts: datetime
    kind: EventKind
    severity: Severity
    summary_key: str = Field(max_length=64)
    params: dict[str, Any] = Field(default_factory=dict)
    family_visible: bool = True

    @field_validator("summary_key")
    @classmethod
    def _summary_key_shape(cls, value: str) -> str:
        if not _SUMMARY_KEY_RE.match(value):
            raise ValueError("summary_key must be a dotted template key")
        return value

    @field_validator("params", mode="before")
    @classmethod
    def _params_closed(cls, value: Any) -> dict[str, Any]:
        if not isinstance(value, dict):
            raise ValueError("params must be an object")
        for key, item in value.items():
            check = _PARAM_CHECKS.get(key)
            if check is None:
                raise ValueError(f"param '{key}' is not allowed")
            check(item)
        return dict(value)

    def to_public(self, household_id: str) -> dict[str, Any]:
        return {
            "id": self.id,
            "household_id": household_id,
            "ts": self.ts.isoformat(),
            "kind": self.kind,
            "severity": self.severity,
            "summary_key": self.summary_key,
            "params": dict(self.params),
            "family_visible": self.family_visible,
        }


class EventBroker:
    """Fan-out of new events to live dashboard streams, per household, in this process."""

    def __init__(self) -> None:
        self._subs: dict[str, set[asyncio.Queue[dict[str, Any]]]] = defaultdict(set)

    def subscribe(self, household_id: str) -> asyncio.Queue[dict[str, Any]]:
        queue: asyncio.Queue[dict[str, Any]] = asyncio.Queue(maxsize=100)
        self._subs[household_id].add(queue)
        return queue

    def unsubscribe(self, household_id: str, queue: asyncio.Queue[dict[str, Any]]) -> None:
        subs = self._subs.get(household_id)
        if subs is None:
            return
        subs.discard(queue)
        if not subs:
            del self._subs[household_id]

    def publish(self, household_id: str, event: dict[str, Any]) -> None:
        for queue in list(self._subs.get(household_id, ())):
            if queue.full():
                continue  # slow client: it will catch up through history
            queue.put_nowait(event)

    def subscriber_count(self, household_id: str) -> int:
        return len(self._subs.get(household_id, ()))


HEARTBEAT_SECONDS = 15.0


async def sse_frames(
    queue: asyncio.Queue[dict[str, Any]],
    *,
    heartbeat_seconds: float = HEARTBEAT_SECONDS,
) -> AsyncIterator[str]:
    """Server-Sent Events frames: one opening comment, events, and a heartbeat when idle."""
    yield ": connected\n\n"
    while True:
        try:
            event = await asyncio.wait_for(queue.get(), timeout=heartbeat_seconds)
        except TimeoutError:
            yield ": heartbeat\n\n"
            continue
        yield f"event: companion\ndata: {json.dumps(event, separators=(',', ':'))}\n\n"


broker = EventBroker()
