"""Phase A2 probe: 30 EN/TA/HI utterances x 10 apps, live STT check, and 429 hypothesis."""
from __future__ import annotations

import argparse
import asyncio
import inspect
import io
import json
import math
import os
import statistics
import struct
import sys
import time
import wave
from pathlib import Path
from typing import Any

import httpx

REPO_ROOT = Path(__file__).resolve().parents[1]
BACKEND_DIR = REPO_ROOT / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

DEVICE_APPS: list[dict[str, str]] = [
    {"label": "WhatsApp", "package_name": "com.whatsapp"},
    {"label": "Settings", "package_name": "com.android.settings"},
    {"label": "YouTube", "package_name": "com.google.android.youtube"},
    {"label": "Maps", "package_name": "com.google.android.apps.maps"},
    {"label": "Clock", "package_name": "com.google.android.deskclock"},
    {"label": "Phone", "package_name": "com.google.android.dialer"},
    {"label": "Camera", "package_name": "com.android.camera2"},
    {"label": "Instagram", "package_name": "com.instagram.android"},
    {"label": "Spotify", "package_name": "com.spotify.music"},
    {"label": "Uber", "package_name": "com.ubercab"},
]

_RAW_CASES: tuple[tuple[str, str, str, str, str], ...] = (
    ("wa_en", "WhatsApp", "com.whatsapp", "en", "Make WhatsApp chat text bigger"),
    ("wa_ta", "WhatsApp", "com.whatsapp", "ta", "வாட்ஸ்அப்பில் வீடியோ கால் எப்படி செய்வது"),
    ("wa_hi", "WhatsApp", "com.whatsapp", "hi", "व्हाट्सऐप में फ़ोटो कैसे भेजें"),
    ("set_en", "Settings", "com.android.settings", "en", "Turn on Wi-Fi in phone settings"),
    ("set_ta", "Settings", "com.android.settings", "ta", "ஃபோன் எழுத்தை பெரிதாக்க வேண்டும்"),
    ("set_hi", "Settings", "com.android.settings", "hi", "फोन की चमक तेज़ करो"),
    ("yt_en", "YouTube", "com.google.android.youtube", "en", "Turn on subtitles on YouTube"),
    ("yt_ta", "YouTube", "com.google.android.youtube", "ta", "யூடியூப்பில் பாடல் தேடுவது எப்படி"),
    ("yt_hi", "YouTube", "com.google.android.youtube", "hi", "यूट्यूब पर चैनल सब्सक्राइब कैसे करें"),
    ("map_en", "Maps", "com.google.android.apps.maps", "en",
     "Get directions to railway station on Google Maps"),
    ("map_ta", "Maps", "com.google.android.apps.maps", "ta",
     "கூகுள் மேப்ஸில் மருத்துவமனைக்கு வழி காட்டு"),
    ("map_hi", "Maps", "com.google.android.apps.maps", "hi",
     "गूगल मैप्स में घर का रास्ता दिखाओ"),
    ("clk_en", "Clock", "com.google.android.deskclock", "en", "Set an alarm for 7 AM in Clock"),
    ("clk_ta", "Clock", "com.google.android.deskclock", "ta",
     "Clock ஆப்பில் காலை 6 மணிக்கு அலாரம் வைக்கணும்"),
    ("clk_hi", "Clock", "com.google.android.deskclock", "hi",
     "Clock में सुबह 7 बजे का अलार्म लगा दो"),
    ("ph_en", "Phone", "com.google.android.dialer", "en",
     "Save a new phone number as a contact"),
    ("ph_ta", "Phone", "com.google.android.dialer", "ta",
     "Phone ஆப்பில் அப்பாவின் எண்ணுக்கு கால் செய்யணும்"),
    ("ph_hi", "Phone", "com.google.android.dialer", "hi",
     "फ़ोन में नया नंबर कैसे सेव करें"),
    ("cam_en", "Camera", "com.android.camera2", "en", "Take a selfie with the camera"),
    ("cam_ta", "Camera", "com.android.camera2", "ta",
     "கேமராவில் செல்ஃபி எடுப்பது எப்படி"),
    ("cam_hi", "Camera", "com.android.camera2", "hi", "कैमरा से सेल्फी कैसे लें"),
    ("ig_en", "Instagram", "com.instagram.android", "en",
     "Mute messages from an account on Instagram"),
    ("ig_ta", "Instagram", "com.instagram.android", "ta",
     "Instagram ஆப்பில் வீடியோவை சேமிப்பது எப்படி"),
    ("ig_hi", "Instagram", "com.instagram.android", "hi",
     "Instagram पर रील्स कैसे देखें"),
    ("sp_en", "Spotify", "com.spotify.music", "en",
     "Play classical music playlist on Spotify"),
    ("sp_ta", "Spotify", "com.spotify.music", "ta", "Spotify ஆப்பில் தமிழ் பாடல் போடு"),
    ("sp_hi", "Spotify", "com.spotify.music", "hi", "Spotify पर पुराने गाने चलाओ"),
    ("ub_en", "Uber", "com.ubercab", "en", "Book an auto ride to the airport on Uber"),
    ("ub_ta", "Uber", "com.ubercab", "ta", "Uber ஆப்பில் ஆட்டோ புக் செய்வது எப்படி"),
    ("ub_hi", "Uber", "com.ubercab", "hi", "Uber ऐप से कैब कैसे बुक करें"),
)

PROBE_CASES: list[dict[str, str]] = [
    {"id": cid, "app": app, "pkg": pkg, "lang": lang, "text": txt}
    for cid, app, pkg, lang, txt in _RAW_CASES
]


def _bootstrap_env() -> None:
    env_path = REPO_ROOT / ".env"
    if env_path.is_file():
        for raw in env_path.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                k = k.strip()
                if k and k not in os.environ:
                    os.environ[k] = v.strip().strip('"').strip("'")
    os.environ["APP_ENV"] = "test"
    os.environ["DATABASE_URL"] = "sqlite+aiosqlite:///:memory:"
    os.environ.setdefault("JWT_SECRET", "probe-jwt-secret-that-is-at-least-32-bytes")


def _make_sample_wav(duration_s: float = 0.6, sample_rate: int = 16000) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        frames = bytearray()
        for i in range(int(duration_s * sample_rate)):
            sample = int(4000 * math.sin(2.0 * math.pi * 440.0 * i / sample_rate))
            frames.extend(struct.pack("<h", sample))
        wf.writeframes(bytes(frames))
    return buf.getvalue()


def _detect_fallback(body: dict[str, Any], plan_layer: str) -> str:
    directive = body.get("directive") or {}
    d_type = str(directive.get("type") or "")
    caption = str(directive.get("caption_text") or "")
    cap_low = caption.lower()
    hlp = body.get("high_level_plan") or []
    if any(
        k in caption or k in cap_low
        for k in ("high demand", "quick guide", "விரைவு", "त्वरित", "try again later")
    ):
        return "http_200_fast_path_only"
    if plan_layer == "recipe_fallback":
        return "recipe_fallback"
    if len(hlp) == 2 and str(hlp[0]).startswith("Open ") and str(hlp[1]).startswith("Look for "):
        return "dynamic_2step_open_fallback"
    if body.get("live_agent_active") and not body.get("plan"):
        return "live_agent_grounded" if hlp else "live_agent_no_plan"
    if d_type == "ASK" and "which app" in cap_low:
        return "clarify_which_app"
    if d_type == "SPEAK" and "couldn't plan" in cap_low:
        return "plan_failed_speak"
    return "none"


async def run_probe(*, live: bool, pause_s: float) -> dict[str, Any]:
    _bootstrap_env()
    from app.core.config import get_settings
    from app.db.database import get_session_factory, init_db
    from app.db.models import LangGraphCheckpoint, NavAppRow
    from app.integrations.embedder import GroqRateLimitedError
    from app.llm.groq import GroqLLMClient
    from app.main import app
    from app.nav.importer import import_all_recipes
    from app.nav.seed_importer import import_kb_seed
    from app.recipes.loader import load_all_recipes
    from httpx import ASGITransport, AsyncClient
    from sqlalchemy import select

    class _Spy:
        def __init__(self, force_stages: set[str]) -> None:
            self.force_429_stages = force_stages
            self.stub_intent_case: dict[str, str] | None = None
            self.reset()

        def reset(self) -> None:
            self.calls = 0
            self.prompt_tokens = 0
            self.completion_tokens = 0
            self.total_tokens = 0
            self.http_429s = 0
            self.models: list[str] = []

        @staticmethod
        def _stage() -> str:
            frames = [Path(f.filename).name for f in inspect.stack()]
            if any(x in frames for x in ("grounded_plan.py", "subtask_graph.py", "plan.py")):
                return "plan"
            return "intent" if "intent.py" in frames else "other"

        async def post_chat(
            self, *, payload: dict[str, Any], timeout_seconds: float
        ) -> str:
            self.calls += 1
            self.models.append(str(payload.get("model") or ""))
            stage = self._stage()
            if stage == "intent" and self.stub_intent_case is not None:
                return json.dumps({
                    "intent_class": "task",
                    "app": self.stub_intent_case["app"],
                    "goal": self.stub_intent_case["text"],
                    "ambiguous_app": False,
                    "chips": [],
                    "answer_speech": None,
                    "answer_caption": None,
                })
            if "all" in self.force_429_stages or stage in self.force_429_stages:
                self.http_429s += 1
                raise GroqRateLimitedError(f"Simulated Groq 429 ({stage})")
            settings = get_settings()
            url = f"{settings.groq_base_url.rstrip('/')}/chat/completions"
            headers = {"Authorization": f"Bearer {settings.groq_api_key}"}
            async with httpx.AsyncClient(timeout=timeout_seconds) as client:
                resp = await client.post(url, headers=headers, json=payload)
            if resp.status_code == 429:
                self.http_429s += 1
                raise GroqRateLimitedError("Groq 429")
            resp.raise_for_status()
            data = resp.json()
            usage = data.get("usage") or {}
            self.prompt_tokens += int(usage.get("prompt_tokens") or 0)
            self.completion_tokens += int(usage.get("completion_tokens") or 0)
            self.total_tokens += int(usage.get("total_tokens") or 0)
            choices = data.get("choices") or []
            if not choices:
                return ""
            content = (choices[0].get("message") or {}).get("content")
            if isinstance(content, str):
                return content.strip()
            if isinstance(content, list):
                parts = [str(p.get("text", "")) for p in content if isinstance(p, dict)]
                return "".join(parts).strip()
            return ""

    await init_db(drop_first=True)
    async with get_session_factory()() as db:
        await import_all_recipes(db, compute_embeddings=True)
        await import_kb_seed(db, compute_embeddings=True)
        await db.commit()
        nav_packages = sorted(set((await db.execute(select(NavAppRow.package))).scalars().all()))

    recipe_packages = sorted({
        str(r.get("app_package") or "") for r in load_all_recipes().values() if r.get("app_package")
    })
    spy = _Spy(set() if live else {"all"})

    async def _run_case(
        ac: AsyncClient, headers: dict[str, str], case: dict[str, str], mode: str
    ) -> dict[str, Any]:
        s_resp = await ac.post(
            "/v1/sessions",
            headers=headers,
            json={"entry_point": "home_mic", "ui_locale": f"{case['lang']}_IN"},
        )
        session_id = s_resp.json()["session_id"]
        await ac.put("/v1/preferences", headers=headers, json={"language": case["lang"]})
        spy.reset()
        t0 = time.perf_counter()
        resp = await ac.post(
            f"/v1/sessions/{session_id}/events",
            headers=headers,
            json={
                "event_seq": 1,
                "type": "UTTERANCE",
                "utterance": {"text": case["text"], "device_apps": DEVICE_APPS},
            },
        )
        latency_ms = round((time.perf_counter() - t0) * 1000.0, 2)
        body = resp.json() if resp.status_code == 200 else {}
        async with get_session_factory()() as db:
            cp = (
                await db.execute(
                    select(LangGraphCheckpoint).where(LangGraphCheckpoint.session_id == session_id)
                )
            ).scalar_one_or_none()
            cp_data = json.loads(cp.checkpoint_json) if cp and cp.checkpoint_json else {}
        plan_layer = str(cp_data.get("plan_layer") or "")
        if not plan_layer and body.get("live_agent_active"):
            plan_layer = "live_agent_unlayered"
        elif not plan_layer:
            plan_layer = f"none({(body.get('directive') or {}).get('type', '')})"
        plan_steps = len((body.get("plan") or {}).get("steps") or [])
        return {
            "case_id": case["id"],
            "app": case["app"],
            "lang": case["lang"],
            "mode": mode,
            "http_status": resp.status_code,
            "directive_type": str((body.get("directive") or {}).get("type") or ""),
            "plan_layer": plan_layer,
            "resolved_package": body.get("app_package") or cp_data.get("app"),
            "steps": plan_steps or len(body.get("high_level_plan") or []),
            "llm_calls": spy.calls,
            "prompt_tokens": spy.prompt_tokens,
            "completion_tokens": spy.completion_tokens,
            "total_tokens": spy.total_tokens,
            "http_429s": spy.http_429s,
            "latency_ms": latency_ms,
            "fallback": _detect_fallback(body, plan_layer),
            "models_used": list(spy.models),
        }

    orig_post_chat = GroqLLMClient._post_chat

    async def _wrapped(
        _self: GroqLLMClient, *, payload: dict[str, Any], timeout_seconds: float
    ) -> str:
        return await spy.post_chat(payload=payload, timeout_seconds=timeout_seconds)

    GroqLLMClient._post_chat = _wrapped  # type: ignore[method-assign]
    try:
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://probe") as ac:
            reg = await ac.post(
                "/v1/devices/register",
                json={"platform": "android", "app_version": "0.1.0", "device_model": "Pixel 7"},
            )
            headers = {"Authorization": f"Bearer {reg.json()['device_token']}"}
            settings = get_settings()
            wispr_key = (settings.wispr_org_key or "").strip()
            wispr_live = bool(wispr_key) and wispr_key != "dev-placeholder"
            wispr_resp = await ac.post("/v1/voice/token", headers=headers)
            speech: dict[str, Any] = {
                "mobile_wired_path": "VoiceClipRecorder.kt -> /v1/voice/transcribe -> groq_stt.py",
                "unused_ws_path": "WisprStreamer.kt -> /v1/voice/token (WISPR_ORG_KEY unset)"
                if not wispr_live
                else "Wispr configured",
                "live_stt_provider": f"groq:{settings.groq_stt_model}",
                "wispr_org_key_configured": wispr_live,
                "wispr_token_endpoint_status": wispr_resp.status_code,
                "stt_probe_status": "skipped",
                "stt_probe_latency_ms": None,
            }
            if live:
                t0 = time.perf_counter()
                sr = await ac.post(
                    "/v1/voice/transcribe?language=en",
                    headers={**headers, "Content-Type": "audio/wav"},
                    content=_make_sample_wav(),
                )
                speech["stt_probe_latency_ms"] = round((time.perf_counter() - t0) * 1000.0, 2)
                speech["stt_probe_status"] = sr.status_code

            baseline: list[dict[str, Any]] = []
            for c in PROBE_CASES:
                baseline.append(await _run_case(ac, headers, c, "live" if live else "offline_429"))
                if live and pause_s > 0:
                    await asyncio.sleep(pause_s)

            hyp_sample = [c for c in PROBE_CASES if c["lang"] == "en"]
            spy.force_429_stages = {"intent"}
            hyp_intent = [await _run_case(ac, headers, c, "sim_429_intent") for c in hyp_sample]
            spy.force_429_stages = {"plan"}
            hyp_plan: list[dict[str, Any]] = []
            for c in hyp_sample:
                spy.stub_intent_case = c
                hyp_plan.append(await _run_case(ac, headers, c, "sim_429_plan"))
            spy.stub_intent_case = None
    finally:
        GroqLLMClient._post_chat = orig_post_chat  # type: ignore[method-assign]

    lats = sorted(r["latency_ms"] for r in baseline)
    return {
        "mode": "live" if live else "offline",
        "speech": speech,
        "kb_coverage": {
            "nav_apps_packages": nav_packages,
            "bundled_recipe_packages": recipe_packages,
            "probe_apps_in_kb": [c["app"] for c in hyp_sample if c["pkg"] in nav_packages],
            "probe_apps_outside_kb": [c["app"] for c in hyp_sample if c["pkg"] not in nav_packages],
        },
        "summary": {
            "total_utterances": len(baseline),
            "total_llm_calls": sum(r["llm_calls"] for r in baseline),
            "total_tokens": sum(r["total_tokens"] for r in baseline),
            "total_429s": sum(r["http_429s"] for r in baseline),
            "p50_latency_ms": round(statistics.median(lats), 2) if lats else 0.0,
            "p95_latency_ms": round(lats[min(len(lats) - 1, int(0.95 * len(lats)))], 2)
            if lats
            else 0.0,
        },
        "baseline_results": baseline,
        "hypothesis_429_on_intent": hyp_intent,
        "hypothesis_429_on_plan": hyp_plan,
    }


def main() -> int:
    ap = argparse.ArgumentParser(description="Saarthi multi-app EN/TA/HI probe + 429 check")
    ap.add_argument("--live", action="store_true", help="Call live Groq API via .env key")
    ap.add_argument("--pause-ms", type=int, default=150, help="Delay between live Groq calls")
    ap.add_argument("--json-out", type=Path, default=None, help="Optional JSON output path")
    args = ap.parse_args()
    rep = asyncio.run(run_probe(live=args.live, pause_s=args.pause_ms / 1000.0))
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(json.dumps(rep, indent=2, ensure_ascii=False), encoding="utf-8")
    print("=== SPEECH PROVIDER CHECK ===")
    for k, v in rep["speech"].items():
        print(f"  {k}: {v}")
    print("\n=== KB / OFFLINE PACKAGE COVERAGE ===")
    kb = rep["kb_coverage"]
    for k in ("nav_apps_packages", "bundled_recipe_packages", "probe_apps_in_kb",
              "probe_apps_outside_kb"):
        print(f"  {k}: {', '.join(kb[k])}")
    print(f"\n=== BASELINE 30-UTTERANCE PROBE ({rep['mode']}) ===")
    hdr = f"{'ID':7s} {'App':9s} {'Lg':2s} {'Layer':21s} {'Stp':3s} {'LLM':3s} "
    print(hdr + f"{'Tok':5s} {'429':3s} {'ms':7s} Fallback")
    for r in rep["baseline_results"]:
        print(
            f"{r['case_id']:7s} {r['app']:9s} {r['lang']:2s} {r['plan_layer']:21s} "
            f"{r['steps']:3d} {r['llm_calls']:3d} {r['total_tokens']:5d} {r['http_429s']:3d} "
            f"{r['latency_ms']:7.1f} {r['fallback']}"
        )
    s = rep["summary"]
    print(f"\nSUMMARY: n={s['total_utterances']} llm={s['total_llm_calls']} "
          f"tok={s['total_tokens']}")
    print(f"         429={s['total_429s']} p50={s['p50_latency_ms']}ms p95={s['p95_latency_ms']}ms")
    for label, key in (("INTENT 429", "hypothesis_429_on_intent"),
                       ("PLAN 429", "hypothesis_429_on_plan")):
        print(f"\n=== {label} ===")
        for r in rep[key]:
            print(f"  {r['case_id']:7s} {r['app']:9s} {r['directive_type']:14s} "
                  f"layer={r['plan_layer']:21s} stp={r['steps']} fb={r['fallback']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
