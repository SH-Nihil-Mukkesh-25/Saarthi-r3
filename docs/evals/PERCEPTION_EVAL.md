# Perception evaluation report (visual intelligence Phase 5)

Status: **updated in P7** — automated synthetic/JVM harness checks & P3 build size recorded; all genuine-screenshot, emulator, and physical-device cells remain **NOT MEASURED**.
Tooling: `eval/perception/` (protocol, manifest validator), `tools/device/measure.ps1` (read-only ADB collector), and `ai.saarthi.perception.eval.PerceptionEvalTest` / `PerceptionCalibrationTest` (harness).
Device checklist: `docs/DEVICE_CHECKS.md` §8 (D-39 … D-47).

Rules:
- Results are kept separate by origin: automated, emulator, synthetic, genuine screenshots, physical device.
- Every figure states its dataset size, date, commit and limitations.
- No accuracy figure comes from synthetic items.
- Tamil and Hindi figures appear only after genuine labelled data exists for them.

## 1. Automated (JVM, synthetic)

Proves the harness, not accuracy.

| Check | Result | Date / commit |
|---|---|---|
| `PerceptionEvalTest` on `eval/perception/synthetic/manifest.json` (2 items, origin: synthetic / JVM) | 3/3 controls matched (recall 1.0, precision 1.0 on synthetic frames; harness wiring only) | P7 / `PerceptionEvalTest` |
| `PerceptionEvalTest.ocrCerWerTimingsAndCoordinatorGroundingFrom5cSnapshot` (1 synthetic 5c snapshot, `MockOcrEngine`) | latin CER 0.0, tamil CER 0.0, grounding accuracy 1.0, false highlight 0.0 (wiring proof only) | P7 / `PerceptionEvalTest` |
| `PerceptionCalibrationTest` (2 synthetic sweep cases) | sweep eliminates synthetic false highlight at recall floor 1.0 | P6 / `PerceptionCalibrationTest` |
| `PerceptionMetricsTest` (matching, CER/WER, grounding, percentiles) | pass | Phase 5b / P7 |

## 2. Genuine screenshots (offline harness)

Dataset: NOT MEASURED (no genuine dataset exists yet). Fill: number of screens, apps, languages, categories, reviewer, capture dates.

| Metric | EN | TA | HI | TA–EN | HI–EN | All |
|---|---|---|---|---|---|---|
| Region precision (IoU ≥ 0.5) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Region recall (IoU ≥ 0.5) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Recall, controls with an accessibility node | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Recall, controls without an accessibility node | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| OCR CER / WER | NOT MEASURED (no genuine dataset or converted model run on eval set) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Grounding accuracy | NOT MEASURED (no genuine snapshot dataset) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| False-highlight rate | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Abstention rate | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Detector time, JVM p50 / p95 (not phone latency) | NOT MEASURED | | | | | NOT MEASURED |

## 3. Emulator

NOT MEASURED. No emulator run has taken place.

## 4. Physical device

| Check | Phone / Android | Runs | Result |
|---|---|---|---|
| D-39 no Saarthi pixels in capture | | | NOT MEASURED (5c tool built; needs a device run) |
| D-40 flicker duration | | | NOT MEASURED |
| D-41 swallowed taps | | | NOT MEASURED |
| D-42 secure-screen halt | | | NOT MEASURED |
| D-43 capture cap (≤ 3 per step) | | | NOT MEASURED |
| D-44 stale highlight dropped on scroll / rotation | | | NOT MEASURED |
| D-45 memory (TOTAL PSS), battery | | | NOT MEASURED |
| D-46 installed size | | | NOT MEASURED |
| D-47 API 26–29 accessibility-only | | | NOT MEASURED |
| D-48 OCR first-download flow & SHA-256 verify | | | NOT MEASURED (DONE-UNVERIFIED — no physical device connected) |
| D-49 Offline OCR after download (airplane mode) | | | NOT MEASURED (DONE-UNVERIFIED — no physical device connected) |
| D-50 OCR latency p50 / p95 (`timings.jsonl` / `measure.ps1`) | | | NOT MEASURED (DONE-UNVERIFIED — no physical device connected) |
| D-51 Memory peak & `onTrimMemory` release (`dumpsys meminfo`) | | | NOT MEASURED (DONE-UNVERIFIED — no physical device connected) |
| D-52 Thermal / battery across 10 sessions (`batterystats` + `gfxinfo`) | | | NOT MEASURED (DONE-UNVERIFIED — no physical device connected) |
| D-53 Consent revoke / delete models clears `noBackupFilesDir/ocr` | | | NOT MEASURED (DONE-UNVERIFIED — no physical device connected) |
| Per-stage latency (screenshot, transparent time, pixel copy, ocr, detector, fusion, total) | | | NOT MEASURED (5c timings built; needs a device run) |

## 5. Build size

| Build | Size | Source |
|---|---|---|
| arm64-v8a release APK (P3 w/ NCNN OCR native lib) | 25,763,521 B (+5,436,708 B vs 20,326,813 B baseline) | `docs/PROGRESS.md`, P3 (`2b9b6e7`) |
| armeabi-v7a release APK (P3) | 20,684,393 B | `docs/PROGRESS.md`, P3 (`2b9b6e7`) |
| `lib/arm64-v8a/libsaarthi_ocr.so` / `armeabi-v7a` | 5,325,616 B / 2,671,312 B | `docs/PROGRESS.md`, P3 (`2b9b6e7`) |
| Installed size | NOT MEASURED | D-46 |

## 6. Cloud escalation

| Metric | Value |
|---|---|
| Cloud escalation rate | N/A: transmission disabled by design (three independent gates) |
| Cost per verified task | N/A: no cloud call is possible |

## 7. Limitations

- Thresholds in `mobile/android/app/src/main/assets/perception_thresholds.json` (0.55 / 0.15 / 0.3) are uncalibrated defaults until reviewed data exists.
- Learned PP-PicoDet detector is wired behind `PerceptionFeatureFlags.learnedDetectorEnabled = false` (`not enabled: no evidence`).
- `PpOcrV5Engine` is wired (`MODEL_NOT_AVAILABLE` until the owner sets `saarthi.ocrModelBaseUrl` and models download after Smart Sight consent).
