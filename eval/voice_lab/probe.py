"""Phase 0 voice lab probe: live calls to Sarvam and ElevenLabs.

Pins model IDs, voices and latency per language before code depends on them.
Round trip per language: TTS (both providers) -> WAV on disk -> STT (both providers).

Usage (from repo root):
    python eval/voice_lab/probe.py            # keys read from backend/.env or the environment
Outputs: eval/voice_lab/out/*.wav and eval/voice_lab/out/probe.json. Keys are never printed.
"""
from __future__ import annotations

import base64
import io
import json
import os
import sys
import time
import wave
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[2]
OUT = Path(__file__).resolve().parent / "out"
SARVAM = "https://api.sarvam.ai"
ELEVEN = "https://api.elevenlabs.io"
TIMEOUT = 30.0

SAMPLES = {
    "en-IN": "Tap the green WhatsApp button at the bottom. Your OTP is 482913.",
    "ta-IN": "கீழே உள்ள பச்சை வாட்ஸ்அப் பட்டனை அழுத்துங்கள். உங்கள் ஓடிபி 482913.",
    "hi-IN": "नीचे हरे रंग का व्हाट्सऐप बटन दबाइए। आपका ओटीपी 482913 है।",
}


def load_keys() -> dict[str, str]:
    keys = {k: os.environ.get(k, "") for k in ("SARVAM_API_KEY", "ELEVENLABS_API_KEY")}
    env_file = ROOT / "backend" / ".env"
    if env_file.is_file():
        for line in env_file.read_text(encoding="utf-8").splitlines():
            name, sep, value = line.partition("=")
            if sep and name.strip() in keys and not keys[name.strip()]:
                keys[name.strip()] = value.strip()
    missing = [k for k, v in keys.items() if not v]
    if missing:
        sys.exit(f"missing keys: {', '.join(missing)}")
    return keys


def pcm_to_wav(pcm: bytes, rate: int = 16000) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm)
    return buf.getvalue()


def timed(fn):
    t0 = time.perf_counter()
    try:
        return fn(), round((time.perf_counter() - t0) * 1000), None
    except Exception as exc:  # probe: record every failure, keep going
        return None, round((time.perf_counter() - t0) * 1000), f"{type(exc).__name__}: {exc}"[:400]


def check(resp: httpx.Response) -> httpx.Response:
    if resp.status_code >= 400:
        raise RuntimeError(f"HTTP {resp.status_code}: {resp.text[:300]}")
    return resp


def sarvam_tts(c: httpx.Client, key: str, text: str, lang: str, model: str, speaker: str | None) -> bytes:
    body = {
        "text": text,
        "target_language_code": lang,
        "model": model,
        "pace": 0.9,
        "speech_sample_rate": 16000,
    }
    if speaker:
        body["speaker"] = speaker
    r = check(c.post(f"{SARVAM}/text-to-speech", headers={"api-subscription-key": key}, json=body))
    return base64.b64decode(r.json()["audios"][0])


def eleven_tts_first_byte(c: httpx.Client, key: str, text: str, lang: str, model: str, voice: str) -> dict:
    body: dict = {"text": text, "model_id": model}
    if model.startswith("eleven_flash") or model.startswith("eleven_turbo"):
        body["language_code"] = lang.split("-")[0]
    t0 = time.perf_counter()
    first_ms, pcm = None, bytearray()
    with c.stream(
        "POST",
        f"{ELEVEN}/v1/text-to-speech/{voice}/stream",
        params={"output_format": "pcm_16000"},
        headers={"xi-api-key": key},
        json=body,
    ) as r:
        if r.status_code >= 400:
            raise RuntimeError(f"HTTP {r.status_code}: {r.read()[:300]!r}")
        for chunk in r.iter_bytes():
            if first_ms is None:
                first_ms = round((time.perf_counter() - t0) * 1000)
            pcm += chunk
    return {"first_byte_ms": first_ms, "wav": pcm_to_wav(bytes(pcm[: len(pcm) & ~1]))}


def sarvam_stt(c: httpx.Client, key: str, wav: bytes, lang: str, model: str) -> dict:
    data = {"model": model, "language_code": lang, "mode": "codemix"}
    r = check(
        c.post(
            f"{SARVAM}/speech-to-text",
            headers={"api-subscription-key": key},
            data=data,
            files={"file": ("a.wav", wav, "audio/wav")},
        )
    )
    return {k: v for k, v in r.json().items() if k in ("transcript", "language_code", "request_id")}


def eleven_stt(c: httpx.Client, key: str, wav: bytes, lang: str, model: str) -> dict:
    r = check(
        c.post(
            f"{ELEVEN}/v1/speech-to-text",
            headers={"xi-api-key": key},
            data={"model_id": model, "language_code": lang.split("-")[0]},
            files={"file": ("a.wav", wav, "audio/wav")},
        )
    )
    body = r.json()
    return {"transcript": body.get("text"), "language_code": body.get("language_code")}


def main() -> None:
    keys = load_keys()
    OUT.mkdir(parents=True, exist_ok=True)
    report: dict = {"eleven": {}, "sarvam": {}, "runs": []}
    with httpx.Client(timeout=TIMEOUT) as c:
        models, _, err = timed(lambda: check(c.get(f"{ELEVEN}/v1/models", headers={"xi-api-key": keys["ELEVENLABS_API_KEY"]})).json())
        report["eleven"]["models"] = (
            [{"id": m["model_id"], "tts": m.get("can_do_text_to_speech"),
              "langs": [x["language_id"] for x in m.get("languages", [])]} for m in models]
            if models else err
        )
        voices, _, err = timed(lambda: check(c.get(f"{ELEVEN}/v2/voices", params={"page_size": 100},
                                                   headers={"xi-api-key": keys["ELEVENLABS_API_KEY"]})).json())
        voice_list = (voices or {}).get("voices", [])
        report["eleven"]["voices"] = [{"id": v["voice_id"], "name": v["name"], "labels": v.get("labels")} for v in voice_list] or err
        eleven_voice = voice_list[0]["voice_id"] if voice_list else None

        # A bad speaker name makes Sarvam list the valid ones in its error.
        _, _, err = timed(lambda: sarvam_tts(c, keys["SARVAM_API_KEY"], "hi", "hi-IN", "bulbul:v4-flash", "zz_invalid"))
        report["sarvam"]["speaker_error_v4"] = err
        _, _, err = timed(lambda: sarvam_tts(c, keys["SARVAM_API_KEY"], "hi", "hi-IN", "bulbul:v3", "zz_invalid"))
        report["sarvam"]["speaker_error_v3"] = err

        for lang, text in SAMPLES.items():
            run: dict = {"lang": lang}
            for model in ("bulbul:v4-flash", "bulbul:v3"):
                wav, ms, err = timed(lambda m=model: sarvam_tts(c, keys["SARVAM_API_KEY"], text, lang, m, None))
                run[f"sarvam_tts_{model}"] = {"ms": ms, "error": err, "bytes": len(wav) if wav else 0}
                if wav:
                    (OUT / f"sarvam_{model.replace(':', '_')}_{lang}.wav").write_bytes(wav)
                    run.setdefault("ref_wav", wav)
            if eleven_voice:
                for model in ("eleven_v3", "eleven_flash_v2_5", "eleven_multilingual_v2"):
                    res, ms, err = timed(lambda m=model: eleven_tts_first_byte(
                        c, keys["ELEVENLABS_API_KEY"], text, lang, m, eleven_voice))
                    run[f"eleven_tts_{model}"] = {"total_ms": ms, "error": err,
                                                  "first_byte_ms": res and res["first_byte_ms"]}
                    if res:
                        (OUT / f"eleven_{model}_{lang}.wav").write_bytes(res["wav"])
            ref = run.pop("ref_wav", None)
            if ref:
                for model in ("saaras:v4", "saaras:v3"):
                    out, ms, err = timed(lambda m=model: sarvam_stt(c, keys["SARVAM_API_KEY"], ref, lang, m))
                    run[f"sarvam_stt_{model}"] = {"ms": ms, "error": err, "result": out}
                for model in ("scribe_v2", "scribe_v1"):
                    out, ms, err = timed(lambda m=model: eleven_stt(c, keys["ELEVENLABS_API_KEY"], ref, lang, m))
                    run[f"eleven_stt_{model}"] = {"ms": ms, "error": err, "result": out}
            report["runs"].append(run)
    (OUT / "probe.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=1)[:12000])


if __name__ == "__main__":
    main()
