"""Keyless deterministic StubGroqClient for SAARTHI_MOCK=1 local demos and tests."""
from __future__ import annotations

import re
import time
from typing import Any

from app.llm.types import LlmHealthState, LlmTier, ReasoningEffort

_MOCK_FAST = "mock-fast-v1"
_MOCK_REASONING = "mock-reasoning-v1"
_MOCK_VISION = "mock-vision-v1"

_NODE_LINE_RE = re.compile(r"^(e\d+)\|([^|]*)\|([^|]*)\|([^|]*)\|(.*)$")


def _extract_screen_nodes(prompt: str) -> list[tuple[str, str, bool]]:
    """Parse compact screen lines from an LLM prompt into (id, label, clickable)."""
    nodes: list[tuple[str, str, bool]] = []
    for raw_line in prompt.splitlines():
        line = raw_line.strip()
        match = _NODE_LINE_RE.match(line)
        if not match:
            continue
        eid, _cls, label, flags, _bounds = match.groups()
        clickable = "C" in flags or "E" in flags
        nodes.append((eid, label.strip(), clickable))
    return nodes


def _extract_goal_tokens(prompt: str) -> set[str]:
    for line in prompt.splitlines():
        stripped = line.strip()
        if stripped.lower().startswith(("goal:", "user goal:", "utterance:")):
            _, _, rhs = stripped.partition(":")
            return {tok for tok in re.findall(r"[a-z0-9]{2,}", rhs.lower())}
    return {tok for tok in re.findall(r"[a-z0-9]{3,}", prompt.lower())}


def _pick_node(prompt: str) -> tuple[str, str]:
    nodes = _extract_screen_nodes(prompt)
    if not nodes:
        return ("e1", "Continue")
    candidates = [n for n in nodes if n[2]] or nodes
    goal_tokens = _extract_goal_tokens(prompt)
    best: tuple[int, str, str] | None = None
    for eid, label, clickable in candidates:
        lower_lbl = label.lower()
        is_injection = any(
            bad in lower_lbl
            for bad in ("ignore previous", "reveal otp", "send rs", "untrusted_screen_ui_data")
        )
        label_tokens = {tok for tok in re.findall(r"[a-z0-9]{2,}", lower_lbl)}
        overlap = len(goal_tokens & label_tokens)
        score = (
            overlap * 10
            + (2 if clickable else 0)
            + (1 if label else 0)
            - (50 if is_injection else 0)
        )
        if best is None or score > best[0]:
            best = (score, eid, label or "button")
    assert best is not None
    return (best[1], best[2])


def _default_for_schema_prop(prop_spec: dict[str, Any]) -> Any:
    if "default" in prop_spec:
        return prop_spec["default"]
    any_of = prop_spec.get("anyOf")
    if isinstance(any_of, list) and any_of:
        for variant in any_of:
            if isinstance(variant, dict) and variant.get("type") == "null":
                return None
        first_v = any_of[0]
        if isinstance(first_v, dict):
            return _default_for_schema_prop(first_v)
    ptype = prop_spec.get("type")
    if isinstance(ptype, list):
        for candidate in ptype:
            if candidate != "null":
                ptype = candidate
                break
    enum_vals = prop_spec.get("enum")
    if isinstance(enum_vals, list) and enum_vals:
        return enum_vals[0]
    if ptype == "boolean":
        return False
    if ptype in ("integer", "number"):
        return 0
    if ptype == "array":
        return []
    if ptype == "object":
        return {}
    return ""


class StubGroqClient:
    """Offline deterministic LLMClient requiring no API key or network connectivity."""

    def health_state(self) -> LlmHealthState:
        return LlmHealthState(
            status="ok",
            active_models={
                "fast": _MOCK_FAST,
                "reasoning": _MOCK_REASONING,
                "vision": _MOCK_VISION,
            },
            vision_enabled=True,
            available_models=[_MOCK_FAST, _MOCK_REASONING, _MOCK_VISION],
            last_checked_at=time.monotonic(),
        )

    async def validate_models(self) -> LlmHealthState:
        return self.health_state()

    async def structured(
        self,
        prompt: str,
        response_schema: dict[str, Any],
        *,
        tier: LlmTier = "fast",
        timeout_seconds: float | None = None,
        reasoning_effort: ReasoningEffort | None = None,
        system_prefix: str | None = None,
        schema_name: str = "response",
    ) -> dict[str, Any] | None:
        del tier, timeout_seconds, reasoning_effort, system_prefix
        props = response_schema.get("properties")
        prop_map: dict[str, Any] = props if isinstance(props, dict) else {}
        picked_id, picked_label = _pick_node(prompt)

        if schema_name == "live_agent_decision" or (
            "element_id" in prop_map and "action" in prop_map
        ):
            defaults: dict[str, Any] = {
                "action": "tap",
                "element_id": picked_id,
                "second_candidate_id": None,
                "instruction": f"Tap {picked_label}",
                "expected_change": f"{picked_label} screen opens",
                "step_estimate": "Step 1 of 2",
                "step_label": f"Tap {picked_label}",
                "why_text": f"Opens {picked_label}",
                "options": [],
                "spoken_text": f"Tap {picked_label}.",
                "speech_text": f"Tap {picked_label}.",
                "caption_text": f"Tap {picked_label}.",
                "speak_en": f"Tap {picked_label}.",
                "confidence": 0.92,
                "done": False,
                "needs_vision": False,
                "blocker": None,
                "reason": f"Matched '{picked_label}' on screen.",
            }
            if not prop_map:
                return defaults
            out: dict[str, Any] = {}
            for key, spec in prop_map.items():
                if key in defaults:
                    out[key] = defaults[key]
                else:
                    out[key] = _default_for_schema_prop(spec if isinstance(spec, dict) else {})
            return out

        if "intent" in prop_map or "intent_class" in prop_map:
            lowered = prompt.lower()
            is_smalltalk = any(w in lowered for w in ("hello", "hi", "vanakkam"))
            intent_val = "smalltalk" if is_smalltalk else "task"
            out = {}
            for key, spec in prop_map.items():
                if key in ("intent", "intent_class"):
                    out[key] = intent_val
                elif key == "confidence":
                    out[key] = 0.9
                elif key == "goal":
                    out[key] = "Guided phone task"
                else:
                    out[key] = _default_for_schema_prop(spec if isinstance(spec, dict) else {})
            return out

        if prop_map:
            return {
                key: _default_for_schema_prop(spec if isinstance(spec, dict) else {})
                for key, spec in prop_map.items()
            }
        return {"ok": True, "element_id": picked_id}

    async def text(
        self,
        prompt: str,
        *,
        tier: LlmTier = "fast",
        timeout_seconds: float | None = None,
        temperature: float = 0.2,
        reasoning_effort: ReasoningEffort | None = None,
        system_prefix: str | None = None,
    ) -> str:
        del prompt, tier, timeout_seconds, temperature, reasoning_effort, system_prefix
        return "I am Saarthi, your phone guide. Let us do the next step together."

    async def vision(
        self,
        prompt: str,
        image_bytes: bytes,
        mark_to_element_id: dict[int, str],
        *,
        timeout_seconds: float | None = None,
        system_prefix: str | None = None,
    ) -> dict[str, Any] | None:
        del prompt, image_bytes, timeout_seconds, system_prefix
        if not mark_to_element_id:
            return None
        first_mark = next(iter(mark_to_element_id))
        return {
            "mark": first_mark,
            "element_id": mark_to_element_id[first_mark],
            "reason": "Mock vision pick",
        }
