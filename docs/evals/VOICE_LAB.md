# Voice lab results (Phase 0)

Date: 2026-12-09. Script: `eval/voice_lab/probe.py`. Audio for listening: `eval/voice_lab/out/` (gitignored, local only).
Test text per language: one step instruction plus a 6-digit OTP.
Network: developer machine, India. One run per cell (except where noted), so treat numbers as indicative.

## TTS

Time to first audio byte (streaming, 16 kHz PCM) and total time.

| Provider / model | Voice | en-IN | ta-IN | hi-IN |
|---|---|---|---|---|
| Sarvam `bulbul:v4-flash` `/text-to-speech/stream` | default | 170 / 839 ms | 176 / 813 ms | 182 / 825 ms |
| Sarvam `bulbul:v4-flash` stream | `shalini_en_companion` / `vijay_ta_narration` / `roopa_hi_companion` | 182 / 730 ms | 196 / 842 ms | 189 / 625 ms |
| Sarvam `bulbul:v3` stream | `kavitha` | 320 / 1471 ms | 721 / 1936 ms | 357 / 1617 ms |
| Sarvam `bulbul:v3` stream | `shruti` | — | 309 / 1378 ms | — |
| ElevenLabs `eleven_flash_v2_5` | alice (premade) | — | 451 / 550 ms | 246 / 400 ms |
| ElevenLabs `eleven_multilingual_v2` | alice | — | 501 / 619 ms | 445 / 488 ms |
| ElevenLabs `eleven_v3` | alice | — | 651 / 2537 ms | 642 / 2359 ms |
| ElevenLabs `eleven_v3` | george (premade) | — | **2060** / 4114 ms | 571 / 1760 ms |

Sarvam non-streaming `/text-to-speech` (base64 WAV): 926–1490 ms total.

Findings:
- Sarvam `bulbul:v4-flash` streaming is the fastest in all three languages (~180 ms first byte).
- `bulbul:v4-flash` has 224 speakers, but only 4 are Tamil (`gokul_ta_narration`, `vijay_ta_narration`, `aravind_ta_ads`, `aravind_ta_suspense`), all male narrators. Non-Tamil speakers (e.g. `shalini_en_companion`) also speak Tamil; accent needs a listening check.
- `bulbul:v3` has 37 language-neutral speakers (incl. `kavitha`, `shruti`, `gokul`, `vijay`, `mani`), slower first byte.
- `eleven_v3` first byte reached 2 s for Tamil. It is too slow as a default; tone tags apply only when it is chosen.
- The supplied ElevenLabs key is **restricted**: no `models_read`, no `voices_read`. TTS and STT work. Premade voice IDs must be set in config; the app cannot list voices.

## STT

Round trip: Sarvam v4-flash TTS audio → STT. Latency is total request time.

| Provider / model | en-IN | ta-IN | hi-IN |
|---|---|---|---|
| Sarvam `saaras:v4` codemix | 708 ms, exact | 645 ms, exact (Latin `WhatsApp`, `OTP`, `button-ஐ`) | 601 ms, exact |
| Sarvam `saaras:v3` codemix | 649 ms, exact | 624 ms, exact | 744 ms, exact (no punctuation) |
| ElevenLabs `scribe_v2` | 1215 ms, OTP spelled as words | 1073 ms, `OTP`→`ODB`, digits as words | 1824 ms, exact |
| ElevenLabs `scribe_v1` | 1537 ms, exact | 1798 ms, exact | 1538 ms, exact |

Findings:
- Sarvam `saaras:v4` is fastest and exact in all three languages; keeps digits as digits.
- `scribe_v1` is more accurate than `scribe_v2` on digits in this sample; `scribe_v2` turned "OTP" into "ODB" in Tamil.

## Chosen defaults (config, change any time)

| Setting | Value |
|---|---|
| TTS primary | Sarvam `bulbul:v4-flash`, streaming, 16 kHz linear16 |
| Sarvam speakers | en `roopa_en_conversational`, hi `roopa_hi_conversational` (v4-flash); ta `kavitha` (`bulbul:v3`) |
| TTS fallback | ElevenLabs `eleven_multilingual_v2` (then `eleven_flash_v2_5`), voice alice `Xb7hH8MSUJpSbSDYk0k2` |
| STT primary | Sarvam `saaras:v4`, `mode=codemix` |
| STT fallback | ElevenLabs `scribe_v1` |

## Natural voice pass (2026-12-09)

Goal: the most natural voice per language. Speech rate 0.85, streaming. Every clip below round-tripped
through `saaras:v4` exactly (digits kept). Clips: `eval/voice_lab/out/natural/` (local only).

| Lang | Model | Speaker | First byte |
|---|---|---|---|
| en-IN | v4-flash | `shalini_en_companion` (old) | 377 ms |
| en-IN | v4-flash | **`roopa_en_conversational`** | 207 ms |
| en-IN | v4-flash | `simran_en_conversation` / `sophia_en_conversational` / `dev_en_conversational` | 198–214 ms |
| hi-IN | v4-flash | `roopa_hi_companion` (old) | 324 ms |
| hi-IN | v4-flash | **`roopa_hi_conversational`** | 198 ms |
| hi-IN | v4-flash | `ritu_hi_conversation` / `simran_hi_conversation` / `shreya_hi_conversational` | 197–232 ms |
| ta-IN | v4-flash | `vijay_ta_narration` (old) / `gokul_ta_narration` | 206–210 ms |
| ta-IN | v3 | **`kavitha`** | 359 ms |
| ta-IN | v3 | `shruti` / `roopa` / `vijay` / `gokul` | 317–388 ms |

Choice:
- Conversational speakers over narration, ads and companion styles: a guide speaks to one person.
- en and hi share the Roopa persona, so the app keeps one voice when the user switches language.
- v4-flash has only male narrator and ads voices for Tamil. `bulbul:v3` `kavitha` is a native Tamil
  conversational voice; ~150 ms slower first byte, still well under the 1.2 s phone-voice fallback.
- Picked by style and latency, not by ear. To swap, set `SARVAM_TTS_SPEAKER_*` / `SARVAM_TTS_MODEL_*`.
