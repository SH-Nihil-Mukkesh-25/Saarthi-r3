"""Ask about the day (Family Link L9, P1).

The only facts are the household's derived events (no transcripts exist). The fast LLM tier picks
a closed verdict and cites row ids; the answer text is a template and the cited rows are shown
under it. No rows → "no record" without calling the LLM. A bad or missing reply → "unavailable".
A "yes"/"no" that cites no real row is downgraded to "not in records": never a guess.
"""

from __future__ import annotations

import json
from datetime import UTC, datetime, timedelta
from typing import Any, Literal

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family.brief import skill_title
from app.core.logging import get_logger
from app.db.models import SafetyEventRow
from app.integrations.groq_client import call_groq_structured

log = get_logger(__name__)

Verdict = Literal["yes", "no", "not_in_records", "unavailable"]
WINDOW = timedelta(days=7)
MAX_ROWS = 100
TIMEOUT_S = 8.0

_SCHEMA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "verdict": {"type": "string", "enum": ["yes", "no", "not_in_records"]},
        "row_ids": {"type": "array", "items": {"type": "string"}},
    },
    "required": ["verdict", "row_ids"],
    "additionalProperties": False,
}

_ANSWER: dict[str, dict[str, str]] = {
    "yes": {
        "en": "Yes. This is what Saarthi recorded:",
        "ta": "ஆம். சாரதி பதிவு செய்தது:",
        "hi": "हाँ। सारथी ने यह दर्ज किया:",
    },
    "no": {
        "en": "No. This is what Saarthi recorded:",
        "ta": "இல்லை. சாரதி பதிவு செய்தது:",
        "hi": "नहीं। सारथी ने यह दर्ज किया:",
    },
    "not_in_records": {
        "en": "Saarthi has no record that answers this.",
        "ta": "இதற்கு பதில் தரும் பதிவு சாரதியிடம் இல்லை.",
        "hi": "सारथी के पास इसका जवाब देने वाला कोई रिकॉर्ड नहीं है।",
    },
    "unavailable": {
        "en": "Saarthi could not answer right now. Please look at the timeline.",
        "ta": "சாரதியால் இப்போது பதில் தர முடியவில்லை. காலவரிசையைப் பாருங்கள்.",
        "hi": "सारथी अभी जवाब नहीं दे सका। कृपया टाइमलाइन देखें।",
    },
}

_PROMPT = """You answer a family member's question about an elderly parent's phone day.
You may use ONLY the event rows below. Each row: id | time (UTC) | kind | details.
Kinds: dose_taken, missed_dose, dose_snoozed (medicine), scam_flagged, scam_high (scam warnings),
task_* and skill_learned (phone lessons), read_done, red_flag, pairing_connected, consent_changed.
Reply with verdict "yes" if rows show it happened, "no" if rows show it did not happen
(for example missed_dose), otherwise "not_in_records". List the ids of the rows you used.
Never infer beyond the rows.

Question: {question}

Rows:
{rows}"""


def _aware(ts: datetime) -> datetime:
    return ts if ts.tzinfo is not None else ts.replace(tzinfo=UTC)


def row_text(row: SafetyEventRow, lang: str) -> str:
    """Human line for one event, from closed values only."""
    p = dict(row.params or {})
    bits = [row.kind]
    if isinstance(p.get("label"), str):
        bits.append(p["label"])
    if isinstance(p.get("skill_id"), str):
        bits.append(skill_title(p["skill_id"], lang) or "")
    if isinstance(p.get("scam_type"), str):
        bits.append(p["scam_type"])
    when = _aware(row.ts).strftime("%Y-%m-%d %H:%M UTC")
    return f"{when} · " + " · ".join(b for b in bits if b)


def _template(verdict: Verdict, lang: str) -> str:
    table = _ANSWER[verdict]
    return table.get(lang, table["en"])


async def answer_question(
    db: AsyncSession, household_id: str, question: str, lang: str
) -> dict[str, Any]:
    now = datetime.now(UTC)
    rows = list(
        (
            await db.execute(
                select(SafetyEventRow)
                .where(
                    SafetyEventRow.household_id == household_id,
                    SafetyEventRow.family_visible.is_(True),
                    SafetyEventRow.ts >= now - WINDOW,
                )
                .order_by(SafetyEventRow.ts.desc())
                .limit(MAX_ROWS)
            )
        ).scalars()
    )

    def result(verdict: Verdict, used: list[SafetyEventRow]) -> dict[str, Any]:
        return {
            "verdict": verdict,
            "answer": _template(verdict, lang),
            "rows": [{"id": r.id, "text": row_text(r, lang)} for r in used],
        }

    if not rows:
        return result("not_in_records", [])

    lines = "\n".join(
        f"{r.id} | {_aware(r.ts).isoformat()} | {r.kind} | {json.dumps(r.params or {})}"
        for r in rows
    )
    try:
        reply = await call_groq_structured(
            _PROMPT.format(question=question, rows=lines),
            _SCHEMA,
            timeout_seconds=TIMEOUT_S,
            tier="fast",
            schema_name="family_day_answer",
        )
    except Exception as exc:  # noqa: BLE001 - any LLM failure means "unavailable", never a guess
        log.warning("family_ask_llm_failed", error=type(exc).__name__)
        reply = None
    if not isinstance(reply, dict) or reply.get("verdict") not in ("yes", "no", "not_in_records"):
        return result("unavailable", [])
    by_id = {r.id: r for r in rows}
    cited = [by_id[i] for i in reply.get("row_ids") or [] if isinstance(i, str) and i in by_id]
    verdict: Verdict = reply["verdict"]
    if verdict in ("yes", "no") and not cited:
        return result("not_in_records", [])
    return result(verdict, cited if verdict != "not_in_records" else [])
