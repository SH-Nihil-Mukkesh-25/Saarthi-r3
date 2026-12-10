"""E22: nudges for the family, each from a fixed rule over the last week of derived events.

No LLM. Every nudge cites the event rows it came from (id, kind, time), so the family can
see why it appeared. Inputs are the same closed events the dashboard already shows.
TA/HI lines: NEEDS NATIVE REVIEW.
"""

from __future__ import annotations

from collections import defaultdict
from collections.abc import Iterable, Mapping
from datetime import datetime, timedelta
from typing import Any

WINDOW = timedelta(days=7)
QUIET_AFTER = timedelta(hours=48)
REPEAT_MISSES = 2
SCAMS_WEEK = 2
DECLINED_WEEK = 2
MAX_EVIDENCE = 10

_T: dict[str, dict[str, str]] = {
    "red_flag": {
        "en": "Health warnings this week: {n}. A call may help.",
        "ta": "இந்த வாரம் உடல்நல எச்சரிக்கைகள்: {n}. ஒரு அழைப்பு உதவலாம்.",
        "hi": "इस हफ़्ते स्वास्थ्य चेतावनियाँ: {n}। एक फ़ोन कॉल मदद कर सकता है।",
    },
    "missed_repeat": {
        "en": "{label} was missed {n} times this week.",
        "ta": "இந்த வாரம் {label} {n} முறை தவறியது.",
        "hi": "इस हफ़्ते {label} {n} बार छूटी।",
    },
    "scams_week": {
        "en": "{n} scam messages were flagged this week. A reminder about OTPs may help.",
        "ta": "இந்த வாரம் {n} மோசடி செய்திகள் கண்டறியப்பட்டன. OTP பற்றி ஒரு நினைவூட்டல் உதவலாம்.",
        "hi": "इस हफ़्ते {n} धोखाधड़ी संदेश पकड़े गए। OTP के बारे में याद दिलाना मदद कर सकता है।",
    },
    "lessons_declined": {
        "en": "{n} lessons were declined this week. Maybe ask what time suits better.",
        "ta": "இந்த வாரம் {n} பாடங்கள் மறுக்கப்பட்டன. எந்த நேரம் வசதி என்று கேட்கலாம்.",
        "hi": "इस हफ़्ते {n} पाठ मना किए गए। पूछ लें कि कौन सा समय ठीक रहेगा।",
    },
    "quiet": {
        "en": "No activity from the phone for {h} hours.",
        "ta": "{h} மணி நேரமாக போனில் இருந்து எந்த செயல்பாடும் இல்லை.",
        "hi": "{h} घंटे से फ़ोन से कोई गतिविधि नहीं।",
    },
}
_SEVERITY = {
    "red_flag": "high",
    "missed_repeat": "warn",
    "scams_week": "warn",
    "lessons_declined": "info",
    "quiet": "warn",
}


def _evidence(rows: list[Mapping[str, Any]]) -> list[dict[str, str]]:
    newest = sorted(rows, key=lambda r: r["ts"], reverse=True)[:MAX_EVIDENCE]
    return [{"id": str(r["id"]), "kind": str(r["kind"]), "ts": r["ts"].isoformat()} for r in newest]


def _nudge(kind: str, rows: list[Mapping[str, Any]], lang: str, **fmt: Any) -> dict[str, Any]:
    texts = _T[kind]
    return {
        "kind": kind,
        "severity": _SEVERITY[kind],
        "text": texts.get(lang, texts["en"]).format(**fmt),
        "evidence": _evidence(rows),
    }


def build_nudges(
    events: Iterable[Mapping[str, Any]], *, lang: str, now: datetime
) -> list[dict[str, Any]]:
    """Nudges, most urgent first. Empty when no rule fires; never a nudge without rows."""
    week = [r for r in events if timedelta(0) <= now - r["ts"] <= WINDOW]
    if not week:
        return []
    out: list[dict[str, Any]] = []

    flags = [r for r in week if r["kind"] == "red_flag"]
    if flags:
        out.append(_nudge("red_flag", flags, lang, n=len(flags)))

    misses: dict[str, list[Mapping[str, Any]]] = defaultdict(list)
    for r in week:
        label = str(r["params"].get("label") or "")
        if r["kind"] == "missed_dose" and label:
            misses[label].append(r)
    for label, rows in sorted(misses.items(), key=lambda kv: -len(kv[1])):
        if len(rows) >= REPEAT_MISSES:
            out.append(_nudge("missed_repeat", rows, lang, label=label, n=len(rows)))

    scams = [r for r in week if r["kind"] in ("scam_flagged", "scam_high")]
    if len(scams) >= SCAMS_WEEK:
        out.append(_nudge("scams_week", scams, lang, n=len(scams)))

    declined = [r for r in week if r["kind"] == "task_declined"]
    if len(declined) >= DECLINED_WEEK:
        out.append(_nudge("lessons_declined", declined, lang, n=len(declined)))

    last = max(week, key=lambda r: r["ts"])
    if now - last["ts"] >= QUIET_AFTER:
        hours = int((now - last["ts"]).total_seconds() // 3600)
        out.append(_nudge("quiet", [last], lang, h=hours))
    return out
