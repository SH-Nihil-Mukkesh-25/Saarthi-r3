"""B10: her last few turns for the intent prompt, so "that one" and "yes, do it" have context.

Only her own words are kept (role "user"). Every number run is masked with the same
redaction the companion layer uses, and each line is capped, so the prompt never
carries an OTP, account number or a long paste.
"""

from __future__ import annotations

from app.companion.sensitive import redact_for_companion

MAX_TURNS = 2
MAX_CHARS = 120


def recent_turns_block(turns: list[dict[str, str]]) -> str:
    """A prompt block with her last [MAX_TURNS] non-blank turns, oldest first; "" when none."""
    said = [
        " ".join(str(t.get("text") or "").split())
        for t in turns
        if t.get("role") == "user"
    ]
    said = [s for s in said if s][-MAX_TURNS:]
    if not said:
        return ""
    lines = [f"- {redact_for_companion(s)[:MAX_CHARS]}" for s in said]
    return "Her recent turns (oldest first):\n" + "\n".join(lines) + "\n"
