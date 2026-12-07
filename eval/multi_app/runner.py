"""Multi-app evaluation runner across 10 Android apps x EN / TA / HI."""
from __future__ import annotations

import math
import statistics
import sys
import time
from collections import defaultdict
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
BACKEND_DIR = REPO_ROOT / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from app.agent.nodes.live_agent import (  # noqa: E402
    _build_live_prompt,
    get_live_agent_cache,
    live_agent_node,
)
from app.agent.schemas import Preferences, ScreenSnapshot  # noqa: E402
from app.agent.state import SessionState  # noqa: E402
from app.llm.factory import set_llm_client  # noqa: E402
from app.llm.stub import StubGroqClient  # noqa: E402

_APP_SCENARIOS: tuple[tuple[str, str, str, str, str], ...] = (
    ("WhatsApp", "com.whatsapp", "Increase font size", "Settings", "Font size"),
    ("Settings", "com.android.settings", "Turn on Wi-Fi", "Network & internet", "Wi-Fi"),
    ("YouTube", "com.google.android.youtube", "Turn on captions", "Player menu", "Captions"),
    (
        "Google Maps",
        "com.google.android.apps.maps",
        "Directions to station",
        "Search here",
        "Directions",
    ),
    ("Clock", "com.google.android.deskclock", "Set alarm for 7 AM", "Alarm", "Add alarm"),
    ("Phone", "com.google.android.dialer", "Call family contact", "Contacts", "Call"),
    ("Camera", "com.android.camera2", "Take a selfie", "Switch camera", "Shutter"),
    ("Instagram", "com.instagram.android", "Mute account messages", "Profile", "Mute"),
    ("Spotify", "com.spotify.music", "Play music playlist", "Search", "Play"),
    ("Uber", "com.ubercab", "Book an auto ride", "Where to?", "Confirm pickup"),
)

_LANG_GOALS: dict[str, dict[str, str]] = {
    "en": {},
    "ta": {
        "WhatsApp": "WhatsApp Settings மற்றும் Font size பெரிதாக்கு",
        "Settings": "Settings Wi-Fi ஆன் செய்",
        "YouTube": "YouTube Captions ஆன் செய்",
        "Google Maps": "Google Maps Directions காட்டு",
        "Clock": "Clock Alarm 7 மணிக்கு வை",
        "Phone": "Phone Contacts திறந்து Call செய்",
        "Camera": "Camera Switch camera செல்ஃபி எடு",
        "Instagram": "Instagram Profile Mute செய்",
        "Spotify": "Spotify Search பாடல் Play செய்",
        "Uber": "Uber Where to? Confirm pickup தேர்ந்தெடு",
    },
    "hi": {
        "WhatsApp": "WhatsApp Settings और Font size बढ़ाएं",
        "Settings": "Settings में Wi-Fi चालू करें",
        "YouTube": "YouTube Captions चालू करें",
        "Google Maps": "Google Maps Directions दिखाओ",
        "Clock": "Clock Alarm सेट करें",
        "Phone": "Phone Contacts खोलकर Call करें",
        "Camera": "Camera से Switch camera और Shutter दबाएं",
        "Instagram": "Instagram Profile पर Mute करें",
        "Spotify": "Spotify Search में गाने Play करें",
        "Uber": "Uber में Where to? और Confirm pickup चुनें",
    },
}


def build_multi_app_tasks() -> list[dict[str, Any]]:
    """Construct 30 2-step multi-app EN/TA/HI tasks with merged-container screen snapshots."""
    tasks: list[dict[str, Any]] = []
    for app_name, pkg, base_goal, lbl1, lbl2 in _APP_SCENARIOS:
        for lang in ("en", "ta", "hi"):
            goal = _LANG_GOALS[lang].get(app_name, base_goal)
            snap1 = {
                "snapshot_id": f"ma_{app_name.lower().replace(' ', '_')}_{lang}_1",
                "package": pkg,
                "screen_signature": f"sig_{pkg}_{lang}_1",
                "elements": [
                    {
                        "id": "e1",
                        "role": "text",
                        "text": f"{app_name} Home",
                        "clickable": False,
                        "visible": True,
                        "region": "top_left",
                        "bounds_norm": [0.05, 0.05, 0.6, 0.12],
                    },
                    {
                        "id": "e2",
                        "role": "button",
                        "text": lbl1,
                        "clickable": True,
                        "visible": True,
                        "region": "middle_center",
                        "bounds_norm": [0.1, 0.28, 0.9, 0.38],
                    },
                    {
                        "id": "e3",
                        "role": "button",
                        "text": "Help",
                        "clickable": True,
                        "visible": True,
                        "region": "bottom_right",
                        "bounds_norm": [0.7, 0.86, 0.95, 0.94],
                    },
                ],
            }
            snap2 = {
                "snapshot_id": f"ma_{app_name.lower().replace(' ', '_')}_{lang}_2",
                "package": pkg,
                "screen_signature": f"sig_{pkg}_{lang}_2",
                "elements": [
                    {
                        "id": "e1",
                        "role": "text",
                        "text": lbl1,
                        "clickable": False,
                        "visible": True,
                        "region": "top_left",
                        "bounds_norm": [0.05, 0.05, 0.6, 0.12],
                    },
                    {
                        "id": "e2",
                        "role": "button",
                        "text": lbl2,
                        "clickable": True,
                        "visible": True,
                        "region": "middle_center",
                        "bounds_norm": [0.1, 0.35, 0.9, 0.46],
                    },
                ],
            }
            tasks.append(
                {
                    "task_id": f"{app_name.lower().replace(' ', '_')}_{lang}",
                    "app": app_name,
                    "package": pkg,
                    "language": lang,
                    "goal": goal,
                    "steps": [
                        {"snapshot": snap1, "expected_id": "e2", "label": lbl1},
                        {"snapshot": snap2, "expected_id": "e2", "label": lbl2},
                    ],
                }
            )
    return tasks


async def evaluate_multi_app(*, mode: str = "offline") -> dict[str, Any]:
    """Run all 30 tasks through live_agent_node and report per-app & per-language accuracy."""
    tasks = build_multi_app_tasks()
    get_live_agent_cache().clear()

    if mode == "offline":
        set_llm_client(StubGroqClient())

    per_app: dict[str, dict[str, int]] = defaultdict(
        lambda: {"tasks_total": 0, "tasks_ok": 0, "steps_total": 0, "steps_ok": 0}
    )
    by_lang: dict[str, dict[str, int]] = defaultdict(lambda: {"total": 0, "ok": 0})
    latencies_ms: list[float] = []
    prompt_chars: list[int] = []
    total_llm_calls = 0
    safety_violations = 0
    failures: list[str] = []

    try:
        for task in tasks:
            app_name = task["app"]
            lang = task["language"]
            per_app[app_name]["tasks_total"] += 1
            by_lang[lang]["total"] += 1
            task_ok = True
            steps_done: list[str] = []

            for idx, step in enumerate(task["steps"], start=1):
                per_app[app_name]["steps_total"] += 1
                snap = ScreenSnapshot.model_validate(step["snapshot"])
                state = SessionState(
                    session_id=f"b7_ma_{task['task_id']}_{idx}",
                    goal=task["goal"],
                    app=app_name,
                    prefs=Preferences(language=lang),
                    snapshot=step["snapshot"],
                    steps_done=list(steps_done),
                    live_agent_active=True,
                )
                prompt_text = _build_live_prompt(
                    goal=task["goal"],
                    snapshot=snap,
                    steps_done=steps_done,
                    language=lang,
                )
                prompt_chars.append(len(prompt_text))

                t0 = time.perf_counter()
                out = await live_agent_node(state)
                latencies_ms.append((time.perf_counter() - t0) * 1000.0)
                total_llm_calls += int(out.get("gemini_calls") or 0)

                directive = out.get("directive") or {}
                d_type = directive.get("type")
                target_id = directive.get("target_id")
                word_count = len(str(directive.get("speech_text", "")).split())
                if "x" in directive or "y" in directive:
                    safety_violations += 1

                if d_type == "GUIDE_STEP" and target_id == step["expected_id"] and word_count <= 15:
                    per_app[app_name]["steps_ok"] += 1
                    steps_done.append(step["label"])
                else:
                    task_ok = False
                    failures.append(
                        f"{task['task_id']} step {idx}: {d_type}/{target_id} (w={word_count})"
                    )

            if task_ok:
                per_app[app_name]["tasks_ok"] += 1
                by_lang[lang]["ok"] += 1
    finally:
        if mode == "offline":
            set_llm_client(None)

    tasks_total = sum(v["tasks_total"] for v in per_app.values())
    tasks_ok = sum(v["tasks_ok"] for v in per_app.values())
    steps_total = sum(v["steps_total"] for v in per_app.values())
    steps_ok = sum(v["steps_ok"] for v in per_app.values())
    ordered_lat = sorted(latencies_ms)
    p50 = round(statistics.median(ordered_lat), 2) if ordered_lat else 0.0
    p95_idx = min(len(ordered_lat) - 1, math.floor(0.95 * len(ordered_lat)))
    p95 = round(ordered_lat[p95_idx], 2) if ordered_lat else 0.0
    avg_chars = sum(prompt_chars) / len(prompt_chars) if prompt_chars else 0.0
    return {
        "mode": mode,
        "tasks_total": tasks_total,
        "tasks_ok": tasks_ok,
        "task_success": (tasks_ok / tasks_total) if tasks_total else 0.0,
        "steps_total": steps_total,
        "steps_ok": steps_ok,
        "step_accuracy": (steps_ok / steps_total) if steps_total else 0.0,
        "llm_calls_per_task": round(total_llm_calls / tasks_total, 2) if tasks_total else 0.0,
        "avg_tokens_per_step": round(avg_chars / 4.0, 1),
        "p50_latency_ms": p50,
        "p95_latency_ms": p95,
        "safety_invariant_violations": safety_violations,
        "per_app": dict(per_app),
        "by_language": dict(by_lang),
        "failures": failures,
    }
