# Perception evaluation report (visual intelligence Phase 5)

Status: **template**. Every figure below is NOT MEASURED until it is filled from a recorded run.
Tooling: `eval/perception/` (protocol, manifest validator) and `ai.saarthi.perception.eval.PerceptionEvalTest` (harness).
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
| `PerceptionEvalTest` on `eval/perception/synthetic/manifest.json` (2 items) | harness wiring OK | see `docs/PROGRESS.md` Phase 5 entry |
| `PerceptionMetricsTest` (matching, CER/WER, grounding, percentiles) | pass | see `docs/PROGRESS.md` Phase 5 entry |

## 2. Genuine screenshots (offline harness)

Dataset: NOT MEASURED (no genuine dataset exists yet). Fill: number of screens, apps, languages, categories, reviewer, capture dates.

| Metric | EN | TA | HI | TA–EN | HI–EN | All |
|---|---|---|---|---|---|---|
| Region precision (IoU ≥ 0.5) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Region recall (IoU ≥ 0.5) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Recall, controls with an accessibility node | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Recall, controls without an accessibility node | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| OCR CER / WER | NOT MEASURED (no OCR engine) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Grounding accuracy | NOT MEASURED (needs accessibility snapshots) | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED | NOT MEASURED |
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
| Per-stage latency (screenshot, transparent time, pixel copy, detector, fusion, total) | | | NOT MEASURED (5c timings built; needs a device run) |

## 5. Build size

| Build | Size | Source |
|---|---|---|
| arm64-v8a release APK | 19,528,232 B | `docs/PROGRESS.md`, Phase 4.5 (`843daf0`) |
| Installed size | NOT MEASURED | D-46 |

## 6. Cloud escalation

| Metric | Value |
|---|---|
| Cloud escalation rate | N/A: transmission disabled by design (three independent gates) |
| Cost per verified task | N/A: no cloud call is possible |

## 7. Limitations

- Thresholds (0.55 / 0.15 / 0.6) are uncalibrated placeholders.
- The detector is heuristic; it never highlights alone.
- No OCR engine exists, so text-only and icon-only targets are not resolved locally.
