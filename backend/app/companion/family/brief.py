"""Template-built family brief (never LLM-written) from derived events, in EN/TA/HI.

Input rows carry only kind, time and closed params. Skill names come from the verified starter
curriculum by id; an unknown id renders as nothing, never as the raw id.
"""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Any

from app.recipes.starter_curriculum import STARTER_CURRICULUM

LANGS = ("en", "ta", "hi")
DAY = timedelta(hours=24)
WEEK = timedelta(days=7)
LEARN_KINDS = frozenset({"task_done", "skill_learned"})

_TITLES: dict[str, dict[str, str]] = {e["id"]: dict(e["title"]) for e in STARTER_CURRICULUM}

_T: dict[str, dict[str, str]] = {
    "doses": {
        "en": "Took {a} of {b} doses",
        "ta": "{b} மருந்துகளில் {a} எடுத்தார்",
        "hi": "{b} में से {a} खुराक ली",
    },
    "no_doses": {
        "en": "No doses logged yet",
        "ta": "இன்னும் மருந்து பதிவு இல்லை",
        "hi": "अभी कोई खुराक दर्ज नहीं",
    },
    "scam_one": {"en": "1 scam flagged", "ta": "1 மோசடி எச்சரிக்கை", "hi": "1 धोखाधड़ी चेतावनी"},
    "scam_many": {
        "en": "{n} scams flagged",
        "ta": "{n} மோசடி எச்சரிக்கைகள்",
        "hi": "{n} धोखाधड़ी चेतावनियाँ",
    },
    "learned": {"en": "learned: {list}", "ta": "கற்றது: {list}", "hi": "सीखा: {list}"},
    "week": {
        "en": "What {name} learned this week: {list}",
        "ta": "இந்த வாரம் {name} கற்றது: {list}",
        "hi": "इस हफ़्ते {name} ने सीखा: {list}",
    },
    "week_none": {
        "en": "Nothing new learned this week yet",
        "ta": "இந்த வாரம் இன்னும் புதிதாக எதுவும் கற்கவில்லை",
        "hi": "इस हफ़्ते अभी कुछ नया नहीं सीखा",
    },
}
_SEP = " · "


def _lang(lang: str | None) -> str:
    return lang if lang in LANGS else "en"


def skill_title(skill_id: str, lang: str) -> str | None:
    titles = _TITLES.get(skill_id)
    if titles is None:
        return None
    return titles.get(_lang(lang)) or titles.get("en")


def skill_list(lang: str) -> list[dict[str, str]]:
    return [{"id": sid, "title": skill_title(sid, lang) or sid} for sid in _TITLES]


def is_known_skill(skill_id: str) -> bool:
    return skill_id in _TITLES


@dataclass(frozen=True)
class Brief:
    summary: str
    learned_week: str


def _learned(rows: Iterable[Mapping[str, Any]], lang: str) -> list[str]:
    seen: list[str] = []
    for r in rows:
        if r["kind"] not in LEARN_KINDS:
            continue
        title = skill_title(str(r["params"].get("skill_id", "")), lang)
        if title and title not in seen:
            seen.append(title)
    return seen


def build_brief(
    events: Iterable[Mapping[str, Any]], *, lang: str, elder_name: str, now: datetime
) -> Brief:
    lang = _lang(lang)
    rows = list(events)
    day = [r for r in rows if now - r["ts"] <= DAY]
    week = [r for r in rows if now - r["ts"] <= WEEK]

    taken = sum(1 for r in day if r["kind"] == "dose_taken")
    missed = sum(1 for r in day if r["kind"] == "missed_dose")
    parts = [
        _T["doses"][lang].format(a=taken, b=taken + missed)
        if taken + missed
        else _T["no_doses"][lang]
    ]
    scams = sum(1 for r in day if r["kind"] in ("scam_flagged", "scam_high"))
    if scams == 1:
        parts.append(_T["scam_one"][lang])
    elif scams > 1:
        parts.append(_T["scam_many"][lang].format(n=scams))
    learned_today = _learned(day, lang)
    if learned_today:
        parts.append(_T["learned"][lang].format(list=", ".join(learned_today)))

    learned_week = _learned(week, lang)
    week_line = (
        _T["week"][lang].format(name=elder_name, list=", ".join(learned_week))
        if learned_week
        else _T["week_none"][lang]
    )
    return Brief(summary=_SEP.join(parts), learned_week=week_line)
