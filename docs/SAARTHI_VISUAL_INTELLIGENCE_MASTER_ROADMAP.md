# Saarthi Visual Intelligence — Master Roadmap

Status of this document: **documentation only**. It records what was built (Phases 0–4, 2A and the Android 11–13 follow-up), what is known and unknown, and what remains. **Phase 5 tooling (5a–5e) was approved and built on 2026-12-09; every item in sections 6–9 remains UNAPPROVED.** Nothing here authorises further implementation.

Snapshot: branch `voice-upgrade`, HEAD `843daf0` (2026-12-09).
Sources:
- `docs/VISUAL_INTELLIGENCE_PLAN.md` (the approved Phase 0 plan; the original five-phase plan);
- `docs/PROGRESS.md` (visual-intelligence entries);
- `git log`;
- the untracked architecture audit `SAARTHI_NEXT_GEN_ARCHITECTURE_AUDIT.md`.
Where a figure appears below, it comes from those records; nothing is estimated unless marked as published-price arithmetic.

## Status labels

| Label | Meaning |
|---|---|
| **IMPLEMENTED** | Code exists on `voice-upgrade`. |
| **TESTED** | Covered by automated tests that were executed and passed (JVM / pytest / Flutter), using synthetic fixtures or mocks. |
| **PARTIALLY VERIFIED** | Some real-world evidence exists (e.g. a release build size), but not the full behaviour. |
| **NOT MEASURED** | No measurement exists. No figure may be quoted. |
| **DEFERRED** | Intentionally postponed by an owner decision or stop condition. |
| **REQUIRES APPROVAL** | Blocked on an explicit owner decision. |
| **PROPOSED** | A suggestion in this document; not part of any approved plan. |

No item is device-verified: **no physical device or emulator run has taken place for any visual-intelligence work.**

---

## 1. Vision, objectives and intended capabilities

**Saarthi** guides first-time and elderly smartphone users, in English, Tamil and Hindi, step by step through other apps. It points at the exact control, speaks the instruction, and the **user performs every action** (guide-only invariant, enforced by `scripts/check_guide_only.sh`: no `performAction`, `dispatchGesture` or `performGlobalAction`).

**Problem addressed by visual intelligence.** Before this work, Saarthi's perception was accessibility-only. Several gaps were documented in the audit:
- icon-only controls without labels;
- custom-drawn or canvas UI;
- WebViews and text that the accessibility tree does not expose.
- The existing "vision fallback" was effectively dead: it was never fed images in the guided flow, and its numbered marks covered only existing accessibility nodes.

**Objective** (from the implementation specification): a local-first, multilingual, hybrid visual intelligence layer that:
1. keeps Android Accessibility as the primary source;
2. adds on-device OCR (Tamil, Hindi, English) and on-device visual-region/icon detection;
3. fuses all evidence into one candidate contract;
4. escalates to a consent-controlled cloud vision model (Qwen 3.8 27B via Groq) only when local evidence is insufficient;
5. lets the cloud model choose only among phone-generated candidate IDs — never coordinates;
6. validates every candidate against a fresh screen before highlighting;
7. preserves guide-only behaviour, privacy (consent OFF by default, on-device redaction, fail-closed), latency budgets, the APK ceiling and frozen voice behaviour.

**Guiding principle:** understand locally, escalate selectively, ground on device-owned evidence, guide the user, verify the result.

**Out of scope throughout:** autonomous interaction, model-generated trusted coordinates, voice provider or behaviour changes (voice is frozen; the voice-provider change carries an open governance item, `APPROVAL NOT RECORDED`).

---

## 2. Implementation history (Phases 0–4, 2A, Android 11–13 follow-up)

### 2.1 Timeline

| Step | Commit | Date | Summary |
|---|---|---|---|
| Architecture audit | none (untracked file) | 2026-12-09 | `SAARTHI_NEXT_GEN_ARCHITECTURE_AUDIT.md`, research and gap analysis; left untracked by instruction. |
| Phase 0 — plan | none (plan only) | 2026-12-09 | File-level plan, later committed as `docs/VISUAL_INTELLIGENCE_PLAN.md` inside `675a79a`. |
| Phase 1 — perception foundation | `675a79a` | 2026-12-09 | 12 files, +1,146. |
| Phase 2 — local OCR + visual candidates | none | 2026-12-09 | **Stopped** on the APK-ceiling stop condition; licence evidence and size measurements recorded. |
| Phase 2A — OCR abstraction, model-free detector, fusion, confidence | `491caaa` | 2026-12-09 | 13 files, +1,343. |
| Phase 3 — cloud vision foundation | `5cff552` | 2026-12-09 | 36 files, +2,781 / −37. |
| Phase 4 — guidance integration | `03fa73c` | 2026-12-09 | 4 files, +431 / −18. |
| Android 11–13 overlay-free capture (follow-up, "Phase 4.5" in PROGRESS) | `843daf0` | 2026-12-09 | 6 files, +546 / −7. |
| Phase 5 — evaluation tooling 5a, 5b, 5d | `81166a9` | 2026-12-09 | Approved by the owner ("STAR IMPLEMENTING"). Tooling only; no measured figures. |
| Phase 5 — evaluation tooling 5c, 5e | see `docs/PROGRESS.md` | 2026-12-09 | Owner: "build fully complete till the end"; §5.5 recommended choices applied. Tooling only; no measured figures. |

Base before visual work: `97e4fa9`. Voice commits `537250a`, `fbaed00`, `68ee271`, `8e44dcc`, `2ac9007` precede it and are frozen scope.

### 2.2 Phase 0 — Audit and plan

- **Status:** IMPLEMENTED (documentation).
- Owner decisions recorded across phases:
  - Q1: shared settings files may receive additions only;
  - Q2: PP-OCRv5 conditional on licence and size;
  - Q3: arm64 release ceiling +15 MB;
  - Q4: OmniParser v3 allowed only as an offline developer tool;
  - Q5: two switches, Smart sight (local) and Cloud Vision (cloud consent);
  - Q6: separate `/vision/select` endpoint;
  - Q7: server-side consent for Circle-to-Ask images;
  - Q8: genuine screenshots outside Git;
  - Q9: provisional cloud limits;
  - Q10: caps reset at midnight IST.

### 2.3 Phase 1 — Unified perception foundation (`675a79a`)

- **Status:** IMPLEMENTED, TESTED.
- **Architecture** (`mobile/android/app/src/main/kotlin/ai/saarthi/perception/`):
  - `PerceptionCandidate.kt`:
    - `EvidenceSource` (ACCESSIBILITY, LOCAL_OCR, LOCAL_VISION, CLOUD_VISION), `Interactivity`, `Evidence`, `PerceptionResolution`;
    - the constructor rejects cloud-only candidates and cloud-supplied geometry.
  - `Observation.kt`: `ObservationId` (package, signature, windows, rotation, display size, scroll key, layout key, IME, frame sequence, capture time, overlay-in-frame).
  - `FreshnessPolicy.kt`: stale reasons APP_CHANGED, ROTATED, WINDOW_CHANGED, IME_CHANGED, SCREEN_CHANGED, SCROLLED, LAYOUT_CHANGED, TOO_OLD, OVERLAY_CONTAMINATED.
  - `CandidateValidator.kt`: freshness → device geometry → visibility → existing `TargetGeometryValidator`.
  - `AccessibilityCandidates.kt`, `PerceptionCoordinator.kt`: Level 1 = `StepResolver`, unchanged.
  - `OverlayManager.showStep(..., targetIsFresh = true)` was added; the default preserved behaviour.
- **Tests:** 21 new JVM tests; Android suite 385/385; guide-only and secrets checks OK.

### 2.4 Phase 2 — stopped (no commit)

- **Status:** DEFERRED (stop condition triggered).
- **Licence evidence:**
  - PaddlePaddle Hugging Face model repos for PP-OCRv5 det/rec (Tamil, Devanagari, English; Paddle and ONNX variants) declare `license: apache-2.0` in their model cards; none contains a LICENSE file;
  - ONNX Runtime is MIT;
  - character dictionaries live in each model's `inference.yml`.
- **Measured:**
  - release APK baseline (arm64-v8a 19,495,360 B; armeabi-v7a 17,155,566 B; x86_64 20,862,975 B);
  - ONNX Runtime 1.21.1 `libonnxruntime.so` arm64 17.9 MB, stored uncompressed in this APK;
  - PP-OCRv5 ONNX det 4.8 MB, Tamil rec 7.9 MB, Devanagari rec 7.9 MB.
  - The stack would exceed +15 MB, so the owner approved Phase 2A instead.

### 2.5 Phase 2A — Local visual candidates (`491caaa`)

- **Status:** IMPLEMENTED, TESTED.
- **Architecture:**
  - `OcrEngine.kt`: interface, `OcrResult`/`OcrFailure`, `ScriptDetector`. No production engine; `MockOcrEngine` exists in the test sources only.
  - `RegionProposer.kt` / `HeuristicRegionProposer`: model-free; luma → edges → dilation → 8-connected components → ICON/BUTTON shape rules; excludes OCR text boxes; priors ≤ 0.5.
  - `EvidenceFuser.kt`:
    - OCR attaches to the innermost accessibility node, or labels a visual region, or becomes a node-less text candidate;
    - visual vs accessibility: IoU ≥ 0.5 attach, (0.1, 0.5) drop, ≤ 0.1 node-less control;
    - NMS at IoU 0.5; invalid boxes counted.
  - `ConfidenceEvaluator.kt`: text match × source weight × interactivity weight (+ agreement bonus).
    - Resolves at ≥ 0.55 with no non-overlapping rival within 0.15, else AMBIGUOUS or NOT_FOUND.
    - Unlabelled visual regions never resolve.
    - The winner needs pixel evidence. Thresholds are uncalibrated.
  - `LocalVisualPipeline.kt`:
    - API 26–29 is accessibility-only;
    - missing, invalid or stale frames are not processed;
    - OCR failure degrades gracefully;
    - unchanged frames are reused.
  - `BoxMath.kt`, `PixelFrame.kt`.
- **Tests:** 30 new JVM tests (synthetic); Android 415/415; guide-only and secrets OK. arm64 release APK unchanged (code not yet referenced).

### 2.6 Phase 3 — Cloud vision foundation (`5cff552`)

- **Status:** IMPLEMENTED, TESTED. **Live transmission disabled by design.**
- **Backend** (`backend/app/vision/`, `backend/app/api/v1/vision.py`):
  - Consent: `GET/PUT /v1/vision/consent`; granting requires a `disclosure_version`; `VisionConsent` table.
  - Selection endpoint: `POST /v1/sessions/{id}/vision/select`.
  - `policy.py`, a fail-closed gate, in order:
    1. master switch `VISION_CLOUD_ENABLED=false`;
    2. consent;
    3. sensitive/secure screen;
    4. candidate count;
    5. redaction attestation (verified, allowlisted engine — the allowlist `VISION_REDACTION_ENGINES_ALLOWED` is empty — and uncovered-text ratio);
    6. JPEG magic bytes, real dimensions ≤ 768 px, ≤ 300 KB.
  - `budget.py`:
    - IST day; atomic conditional updates for global (2,000/day), per install (20/day) and per task (3);
    - a reserved escalation stays counted on failure;
    - tokens and a published-price cost estimate are recorded.
  - `provider.py`:
    - `GroqQwenVisionProvider` uses the existing Groq client: `vision_select()` with `reasoning_effort=low`, `reasoning_format=hidden`, JSON mode, 300 output tokens, 6 s timeout, no retries, no failover;
    - `MockVisionProvider` is keyless; its default is abstain.
  - `service.py`: the model may return only a submitted `candidate_id` or null; malformed output, unknown IDs and coordinates are rejected or ignored.
  - Circle-to-Ask images use the same gate.
  - Device deletion removes vision usage counters; consent rows cascade with the install.
- **Phone:**
  - `ScreenshotRedactor.kt`:
    - blocks without a verified OCR engine and result;
    - pixelates every OCR line (no allowlist);
    - blocks when edge-dense text-like areas are left uncovered;
    - crop ≤ 768 px.
  - `CloudVisionGate.kt`: consent re-checked immediately before sending.
  - `CloudVisionSelector.kt`, `VisionSelectProtocol`, `net/VisionSelectHttpTransport.kt`.
  - `OcrEngine.verifiedForRedaction` defaults to false.
  - Circle-to-Ask no longer uploads images.
- **Flutter:**
  - a separate Cloud Vision switch, OFF by default, with an explicit "I agree" dialog and a versioned EN/TA/HI disclosure naming Groq and Qwen 3.8 27B and its limits;
  - revocation is phone-first and works offline;
  - Smart sight wording now says pictures stay on the phone.
- **Docs:** `PRIVACY.md` (vision rows only), `CONFIG.md`, `.env.example`.
- **Tests and checks:**

| Check | Result |
|---|---|
| Backend pytest | 355 passed (19 new) |
| ruff, mypy | clean |
| Android | 426/426 (11 new) |
| Flutter | 431 passed, 6 failed |
| guide-only, secrets | OK |

  - The 6 Flutter failures are pre-existing Settings golden images that predate the Natural voice row from `68ee271`; not re-recorded, by owner decision.
- **APK:** arm64 19,495,464 B (+104 B).

### 2.7 Phase 4 — Guidance integration (`03fa73c`)

- **Status:** IMPLEMENTED, TESTED. Device behaviour NOT MEASURED.
- **Architecture** (`SaarthiAccessibilityService.kt`, `perception/GuidanceVisualPolicy.kt`):
  - `EscalationLadder` VISION rung → `runLocalPerception()`. Previously the rung's screenshot was discarded.
  - Preconditions: Smart sight ON, API ≥ 30, a step target, a non-sensitive snapshot.
  - Heavy work runs on `Dispatchers.Default`. OCR is `null`.
  - `GuidanceVisualPolicy.accept`: only RESOLVED Level-2/3 targets with device geometry, no rivals, and local confidence ≥ 0.55 (cloud: local evidence plus selection confidence ≥ 0.6).
  - `visualTargetForRender()`:
    - captures a fresh tree and revalidates (same step, freshness, geometry) immediately before each draw;
    - drops on any rejection; TOO_OLD triggers recapture;
    - an accessibility match always wins.
  - The cloud stage is wired but fail-closed (`ocrEngine = null` → redactor blocks).
  - Secure-window halt shared via `haltForSecureScreenshot()`.
- **What it can find today:** an accessibility label that `StepResolver` rejected, when the detector confirms a drawn control around it. Unlabelled icons are never highlighted.
- **Tests and checks:**

| Check | Result |
|---|---|
| Android | 431/431 (5 new) |
| Flutter | 431 passed, 6 failed (same goldens) |
| Backend | 354 passed, 1 failed |
| guide-only, secrets | OK |

  - The backend failure is the known timing flake `test_session_cost_counter_and_health_metrics_exposed`, which also fails on `491caaa`.
- **APK:** arm64 19,511,848 B.

### 2.8 Android 11–13 overlay-free capture follow-up (`843daf0`)

- **Status:** IMPLEMENTED, TESTED. Device behaviour NOT MEASURED.
- **Problem:** on API 30–33, Phase 4 marked display screenshots overlay-contaminated, so the Redmi (Android 12) path was inert.
- **Architecture:**
  - `perception/OverlayFreeCapture.kt`, a pure state machine:
    1. all Saarthi overlay roots go to alpha 0;
    2. wait for each root's frame commit plus one vsync;
    3. `takeScreenshot`;
    4. verify the same roots are attached and still at alpha 0, otherwise CONTAMINATED and discarded;
    5. restore exactly once on success, failure, exception, commit timeout (250 ms) or watchdog (700 ms); late results are discarded; concurrent starts get BUSY.
  - `overlay/OverlayCaptureSupport.kt`: `ViewCaptureRoot`, `AndroidCaptureScheduler`. Below API 29 there is no commit signal, so capture fails closed.
  - `OverlayManager`: process-wide registry and `allCaptureRoots()`.
  - At most 3 overlay-free captures per guidance step. The API 34+ `takeScreenshotOfWindow` path is unchanged.
  - Lint NewApi/WrongConstant issues in the Phase 4 screenshot code were fixed.
- **Tests and checks:**

| Check | Result |
|---|---|
| Android | 442/442 (11 new) |
| `:app:lintDebug` | 1 error, pre-existing (`GestureBackNavigation` in `launcher/LauncherActivity.kt`) |
| guide-only, secrets | OK |
| Flutter, backend | not re-run (no Dart/Python change) |

- **APK:** arm64 19,528,232 B (+32,872 B vs baseline).

---

## 3. Current end-to-end architecture and data flow

```
User goal / voice (frozen) ─► existing task pipeline (backend plan, Nav KB, recipes)
                                         │ step target (TargetSpecDto)
                                         ▼
 Accessibility snapshot (ScreenNormalizer, Redactor) ─► StepResolver (Level 1)
        │ found ─────────────────────────────────────────────► spotlight/arrow (existing)
        │ not found → EscalationLadder: RESETTLE → SCROLL_HINT → OVERFLOW_MENU → REPLAN → VISION → HONEST_FAILURE
        ▼ VISION rung (Smart sight ON, API ≥ 30, not sensitive)
 Screenshot: API 34+ takeScreenshotOfWindow (app window)
             API 30–33 OverlayFreeCapture (overlays alpha 0 → commit + vsync → capture → verify → restore)
             secure window → sensitive halt
        ▼ worker thread
 LocalVisualPipeline: OCR = null (no verified engine) + HeuristicRegionProposer
        ▼
 EvidenceFuser (a11y + OCR + visual, provenance) ─► ConfidenceEvaluator (Level 2)
        │ unresolved
        ▼
 CloudVisionSelector (Level 3) — only with Cloud Vision consent + server switch;
   CloudVisionGate → ScreenshotRedactor → BLOCKED today (no verified OCR) → nothing sent
   [if ever allowed: redacted crop + candidate IDs → POST /vision/select → server gate
    (switch, consent, redaction allowlist, image checks, IST budgets) → Qwen picks an ID or abstains]
        ▼ main thread
 GuidanceVisualPolicy.accept → revalidate on a fresh observation → visualTarget
        ▼ every render
 visualTargetForRender: fresh tree capture → FreshnessPolicy + CandidateValidator + TargetGeometryValidator
        ▼ valid only
 OverlayManager.showStep (spotlight, card, arrow, voice) ─► user taps ─► postcondition verification (existing)
```

Privacy boundaries: Smart sight is on-device only. Cloud Vision is separate, OFF by default, consent versioned and re-checked; the server switch is off; the redaction-engine allowlist is empty; no OCR engine is verified.

---

## 4. Current status, limitations and unverified assumptions

### 4.1 Capability status

| Capability | Status |
|---|---|
| Unified candidate contract, freshness, validation | IMPLEMENTED, TESTED |
| Model-free visual region detection | IMPLEMENTED, TESTED (synthetic) · accuracy NOT MEASURED |
| OCR interface | IMPLEMENTED, TESTED (mock) |
| PP-OCRv5 mobile (det + en/ta/devanagari rec) on NCNN, on-device, models downloaded per language with SHA-256 verification | IMPLEMENTED (P1–P3, P11); real weights & device NOT MEASURED (disabled until `saarthi.ocrModelBaseUrl` configured) |
| Evidence fusion and confidence | IMPLEMENTED, TESTED · thresholds uncalibrated, NOT MEASURED |
| Guidance integration (VISION rung, revalidated highlights) | IMPLEMENTED, TESTED · device NOT MEASURED |
| Android 14+ window capture | IMPLEMENTED · NOT MEASURED |
| Android 11–13 overlay-free capture | IMPLEMENTED, TESTED (state machine) · NOT MEASURED on device |
| Cloud consent UI and server consent | IMPLEMENTED, TESTED |
| `/vision/select`, budgets, mock provider | IMPLEMENTED, TESTED (mock only; no live Groq call ever made) |
| On-device screenshot redaction | IMPLEMENTED, TESTED (synthetic) · inert until a verified OCR engine exists |
| Live cloud transmission | DEFERRED · REQUIRES APPROVAL (disabled at three independent gates) |
| APK impact | PARTIALLY VERIFIED (release builds measured; installed size NOT MEASURED) |

### 4.2 Known limitations

- No OCR: text-only and icon-only targets stay unresolved locally. Unlabelled icons are never highlighted.
- The detector misses low-contrast controls and produces blobs on busy images (scores are low, and it never highlights alone).
- Confidence and acceptance thresholds (0.55 / 0.15 / 0.6) are placeholders.
- The redactor's uncovered-text ratio is 0, which is strict: most real screens with images or dividers would be refused.
- Visual targets expire after 10 s and are recaptured; layout churn can drop them.
- Android 11–13 capture makes overlays briefly transparent (at most 3 times per step); taps on Saarthi's card or controls during that window may be swallowed.
- Tap attribution on node-less targets relies on the existing screen-change verification.
- The server cannot prove the phone redacted anything; the attestation is defense in depth.
- The cost estimate uses the published Groq price ($0.80 / $4.00 per 1M tokens), not billing.

### 4.3 Unverified assumptions (all NOT MEASURED)

- An alpha-0 frame plus one vsync is what `takeScreenshot` composes on the Redmi / MIUI.
- `takeScreenshotOfWindow` excludes Saarthi overlays on API 34+ devices.
- Flicker duration, per-stage latency, memory and battery on a 2020 mid-range phone.
- Detector precision and recall on real Indian apps.
- PP-OCRv5 accuracy on real Tamil, Hindi and English app screens (published figures are on PaddleOCR's own datasets only).
- Groq `qwen/qwen3.8-27b` (Preview) behaviour with images, JSON mode and `reasoning_format=hidden` in practice.
- Native-speaker quality of the Tamil and Hindi consent text.

---

## 5. Phase 5 — Evaluation roadmap (tooling approved and built 2026-12-09)

This is Phase 5 of the **original five-phase plan** (`docs/VISUAL_INTELLIGENCE_PLAN.md` §13). It is evaluation, not new capability. Status: **tooling IMPLEMENTED; measurements NOT MEASURED** (need the genuine dataset and a device).

### 5.1 Metrics (from the plan)

| Metric | Measurable at present? |
|---|---|
| OCR CER/WER | No — no OCR engine (NOT MEASURED until the OCR decision) |
| Region precision/recall | Yes, after a labelled genuine dataset exists |
| Grounding accuracy, false-highlight rate, abstention rate | Partly (accessibility labels confirmed by the detector only) |
| Stale-candidate rejection | Synthetic now; real rates need on-device counters |
| Per-stage latency, flicker duration | Requires new debug-only instrumentation |
| Memory, battery | Physical device only |
| APK and installed size | APK yes; installed size needs a device |
| Cloud escalation %, cost per verified task | Zero by construction (transmission disabled); report as N/A |

Results must be separated: automated, emulator, synthetic, genuine screenshots, physical device. Every figure carries its dataset size and limitations. No accuracy figure comes from synthetic fixtures. Tamil and Hindi accuracy is reported only after genuine labelled data exists.

### 5.2 Proposed Phase 5 work packages (from the Phase 5 planning response; UNAPPROVED)

| Package | Content | Status |
|---|---|---|
| 5a | `eval/perception/README.md` (protocol: consent, test accounts, exclusions, storage outside Git, review); `manifest.schema.json`; `validate_manifest.py` + pytest (refuses image paths inside the repo) | IMPLEMENTED, TESTED (`81166a9`) |
| 5b | Test-source `PerceptionMetrics.kt` (+ unit tests) and `PerceptionEvalTest.kt`: runs over a dataset dir given by environment variable (outside the repo), writes `metrics.json` there, skips when unset; a small committed synthetic set proves the harness | IMPLEMENTED, TESTED (`81166a9`) |
| 5c | Debug-only `ai.saarthi.debug.PERCEPTION_CAPTURE` broadcast: production capture path, saves a lossless screenshot + Redactor-masked snapshot + timings to app-private `files/perception_eval/`, `adb pull` then `--clear`; debug-only stage timings (screenshot, transparent duration, pixel copy, detector, fusion, total) | IMPLEMENTED, TESTED (JVM); device behaviour NOT MEASURED |
| 5d | `docs/DEVICE_CHECKS.md` D-39…D-46 (no overlay pixels, flicker, swallowed taps, secure halt, capture cap, stale drop on scroll/rotation, memory, battery, installed size); `docs/evals/PERCEPTION_EVAL.md` template with every cell NOT MEASURED | IMPLEMENTED (`81166a9`) |
| 5e | Offline OmniParser v3 pre-labelling script on a developer machine (never shipped) | IMPLEMENTED, TESTED (fake detector); real-weights I/O UNVERIFIED |

### 5.3 Datasets

- Genuine Redmi Note 9 Pro Max (Android 12) screenshots, captured with consent from test accounts, stored in a private local directory outside Git.
- Exclusions: personal, credential, account and financial screens.
- A separate, manually reviewed annotation file.
- Coverage targets: Tamil, Hindi, English, mixed TA–EN and HI–EN, small text, icon-only, custom-drawn, dialogs, forms, dense settings, node-less controls.

### 5.4 Phase 5 acceptance criteria (proposed)

- Tooling merged; Android, Flutter and backend suites green, except the documented pre-existing goldens and flake.
- `check_guide_only.sh` and `check_secrets.sh` OK; lint has no new errors.
- Debug-only code proven absent from release; arm64 release size delta within a few KB.
- No screenshots or private annotations in Git.
- `PERCEPTION_EVAL.md` committed with honest NOT MEASURED cells.
- Genuine-data numbers are added only after the owner captures and labels the dataset.

### 5.5 Phase 5 decisions

Resolved 2026-12-09 by the owner's instruction "build fully complete till the end", applying the recommended options: (1) yes, app-private and debug-only; (3) 5e included, developer machine only; (4) timings debug-only. (2) The private dataset folder is the owner's choice; the README uses `D:\saarthi-eval-private\perception\` as an example.

Original questions:


1. The debug-only capture tool storing genuine screenshots temporarily in app-private storage.
2. The private dataset directory location.
3. Include or defer 5e (OmniParser).
4. Stage timings debug-only (recommended) or also numbers-only in release.

---

## 6. Deferred work and pending decisions (beyond the approved phases)

| # | Item | Current state | Why deferred | Status |
|---|---|---|---|---|
| D1 | **PP-OCRv5 mobile (det + en/ta/devanagari rec) on NCNN, on-device, models downloaded per language with SHA-256 verification** | Option C settled by owner: CPU-only static NCNN `20261020` (`BSD-3-Clause`) bundled (+5.44 MB arm64 APK in P3); official Apache-2.0 det + EN/TA/Devanagari rec models converted offline (`tools/ocr/convert_ppocrv5.py`) and downloaded per language on demand over HTTPS with SHA-256 verify; `saarthi.ocrModelBaseUrl` left empty until owner hosts models. | Real-device latency & genuine CER/WER await host URL + physical device | IMPLEMENTED (P1–P3, P11) · DONE-UNVERIFIED on device |
| D2 | **Detector improvements** | Heuristic only. A learned ONNX detector (MIT/Apache training stack, not Ultralytics/AGPL) was named in the plan as later, separate approval. | Needs a labelled genuine dataset and the APK budget | DEFERRED · REQUIRES APPROVAL |
| D3 | **Confidence tuning** | 0.55 / 0.15 / 0.6 and source weights are uncalibrated. | Needs Phase 5 data | DEFERRED |
| D4 | **Uncovered-text threshold** | `VISION_MAX_UNCOVERED_TEXT_RATIO=0` and the phone redactor are maximally strict. | Needs genuine screens and a real OCR engine | DEFERRED |
| D5 | **Qwen configuration** | `reasoning_effort=low`; a `none` A/B was named in the plan; JSON-schema mode with images unverified; Preview model. | Requires live calls (transmission disabled) | DEFERRED · REQUIRES APPROVAL |
| D6 | **Live cloud activation** | Blocked by: no verified OCR (`verifiedForRedaction=false`), an empty `VISION_REDACTION_ENGINES_ALLOWED`, `VISION_CLOUD_ENABLED=false`. | Owner rule: not until real OCR and redaction are independently verified | DEFERRED · REQUIRES APPROVAL |
| D7 | **Provisional cloud limits** | 20 / 3 / 2,000, 768 px, 300 KB, 6 s, 0 retries, 300 tokens — "approved provisionally". | Need measured usage and cost | REQUIRES APPROVAL (to lock) |
| D8 | **Native-speaker review** | Tamil and Hindi Cloud Vision disclosure and updated Smart sight wording drafted, not reviewed. | Requires a reviewer | DEFERRED |
| D9 | **Device validation** | No visual-intelligence check has run on any device or emulator. | Requires device time | DEFERRED (Phase 5 dependent) |
| D10 | **Settings golden tests** | 6 Flutter goldens fail because they predate the Natural voice row (`68ee271`). | Owner: re-record in a separate voice-work commit | DEFERRED |
| D11 | **Backend flaky test** | Fixed in P13: injected `clock` into `_ModelBucket` and `GroqLLMClient` (`backend/app/llm/groq.py`) so `test_session_cost_counter_and_health_metrics_exposed` freezes bucket timestamps across `/v1/health/ready` and `/v1/health` (50/50 pass vs 33/50 before). | Resolved | DONE |
| D12 | **Lint error** | `GestureBackNavigation` in `launcher/LauncherActivity.kt` fixed in `27f015c`; 5 pre-existing backend ruff/mypy lines resolved in P13. | Resolved | DONE |
| D13 | **Legacy vision paths** | Dead no-op `captureVisionFallbackIfSparse` + `visionCaptureAttemptedForSig` removed from `SaarthiAccessibilityService.kt` in P13; tested/active paths (`VisionFallbackHelper`, `startCircleToAsk`, backend `vision_fallback_node`) audited in `docs/PROGRESS.md`. | Kept paths covered by tests | DONE |
| D14 | **Voice-provider governance** | Owner approved Sarvam STT, Sarvam TTS, ElevenLabs TTS (request of 2026-12-09) and ElevenLabs Scribe as STT fallback (answer of 2026-12-09). Recorded as `docs/decisions.md` D12. Nothing else approved. | Recorded | DONE |
| D15 | **DPDP / cross-border review** | `PRIVACY.md` lists Groq (Cloud Vision) alongside Sarvam/ElevenLabs as needing residency/transfer review. | Legal review | REQUIRES APPROVAL (legal) |
| D16 | **Server-side model of "verified engine"** | **TODO (D16):** Owner to define the independent verification criterion before `PpOcrV5Engine.verifiedForRedaction` may be set to `true` or `VISION_REDACTION_ENGINES_ALLOWED` populated. Both stay `false` / empty and `OcrRedactionCoverage` fails closed until then. | Needs an owner-defined criterion | REQUIRES APPROVAL |

---

## 7. Possible future workstreams beyond Phase 5 (PROPOSED — not approved phases)

These are **not** part of the original five-phase plan. Each would need its own plan and approval.

| ID | Proposal | Purpose | Prerequisites |
|---|---|---|---|
| P-A | **OCR integration workstream** | Implement the chosen D1 option; mark the engine `verifiedForRedaction` only after the D16 criterion is met | D1 decision, Phase 5 dataset, APK re-measure |
| P-B | **Calibration workstream** | Fit confidence thresholds, source weights and the uncovered-text ratio from genuine labelled data; publish calibration evidence | Phase 5 metrics, P-A for OCR-dependent parts |
| P-C | **Learned detector workstream** | Train or adopt a small ONNX UI detector; adopt only if it beats the heuristic within the APK ceiling | Phase 5 dataset, licence review, APK budget |
| P-D | **Cloud activation readiness** | Staged enablement plan: redaction audit on genuine screens, keyed Qwen smoke tests on synthetic non-personal images, reasoning A/B, measured cost, lock limits, legal sign-off, kill-switch runbook | P-A, P-B, D15, owner approval |
| P-E | **Maintenance** | Re-record goldens (voice work), fix the backend flake, fix the `LauncherActivity` lint error, retire unreachable legacy vision paths | Owner scheduling |
| P-F | **UX validation with users** | Elder-user sessions on the Redmi: flicker acceptability, highlight trust, abstention messaging | Device validation, consent for user studies |

### 7.1 Work-package status (P1–P13)

| Package | Scope | Status |
|---|---|---|
| **P1** | PP-OCRv5 provenance, `docs/ocr/LICENCE_REVIEW.md`, `tools/ocr/convert_ppocrv5.py` | DONE (developer conversion pending weights) |
| **P2** | `PpOcrV5Engine` (NCNN CPU-only JNI), `OcrModelStore` + WorkManager | DONE-UNVERIFIED (device/models) |
| **P3** | Variant selection rule (FP16 default), NCNN pool allocators, release APK delta | DONE (variant accuracy NOT MEASURED) |
| **P4** | `EvidenceFuser` OCR text attachment, `LabelNormalizer` (EN/TA/HI), uncover/rival abstain | DONE (thresholds uncalibrated) |
| **P5** | Learned PP-PicoDet UI detector & AGPL-safe export tooling | BUILT-OFF (`not enabled: no evidence`) |
| **P6** | `PerceptionThresholds` JSON asset + `PerceptionCalibration` sweep | DONE (genuine calibration NOT MEASURED) |
| **P7** | `PerceptionEval` OCR CER/WER + coordinator grounding + `tools/device/measure.ps1` | DONE (genuine dataset NOT MEASURED) |
| **P8** | `OcrRedactionCoverage` solid-fill masking + backend `coordinates_present` abstain | BUILT-OFF (cloud master & consent OFF) |
| **P9** | OCR `ObservationId` freshness check + postcondition regression test | DONE |
| **P10** | Real-device checklist `D-48..D-53` | DONE-UNVERIFIED (0 adb devices) |
| **P11** | Multilingual EN/TA/HI OCR model UX + bridge/settings (voice untouched) | DONE (TA/HI `NEEDS NATIVE REVIEW`) |
| **P12** | `docs/ux/USER_TEST_PROTOCOL.md` (EN/TA/HI consent + 6 scenarios) | DONE (0 studies conducted) |
| **P13** | Backend clock-flake 50/50 fix, lint/mypy cleanup, dead vision hook prune, roadmap | DONE |

---

## 8. Dependencies, risks, approval checkpoints and recommended order

### 8.1 Dependencies

- Physical device time (Redmi Note 9 Pro Max, Android 12); ideally also an Android 14+ device for the window-capture path.
- Consented genuine screenshots and a human annotator/reviewer.
- An owner decision on OCR (D1) and the verification criterion (D16) before any redaction-dependent work.
- A legal review (D15) before any live transmission.
- A native-speaker reviewer for Tamil and Hindi (D8).

### 8.2 Risks

| Risk | Impact | Mitigation in place / proposed |
|---|---|---|
| Overlay-free capture not reliable on MIUI | Contaminated frames | Post-capture state check, discard on doubt, freshness rejection; device check D-39 (proposed) |
| Visible flicker or swallowed taps on Android 11–13 | UX degradation | 3 captures/step cap; measure in Phase 5 |
| Heuristic false positives | Wrong highlights | Unlabelled regions never resolve; acceptance policy; fresh revalidation |
| OCR stack size | APK ceiling breach | Stop condition enforced; options C/D/E/F |
| Redaction misses text | Privacy leak if cloud enabled | Fail-closed redactor, strict ratio, empty allowlist, master switch off, consent |
| Qwen Preview model changes | Cloud behaviour drift | Provider abstraction, mock tests, strict ID-only parsing |
| Uncalibrated thresholds | Over- or under-abstention | Phase 5 measurement, P-B |
| `SaarthiAccessibilityService` size (god class) | Maintenance risk | Logic kept in pure `perception/` classes; seams documented |

### 8.3 Approval checkpoints (in order)

1. ~~Approve Phase 5 scope (5a–5d, 5e optional) and its four decisions (§5.5).~~ Done 2026-12-09.
2. After the genuine dataset and device checks: review the Phase 5 report.
3. Decide the OCR option (D1) and the verification criterion (D16).
4. Approve each PROPOSED workstream separately (P-A … P-F).
5. Before any live cloud call: legal review (D15), locked limits (D7), explicit activation approval (D6).

### 8.4 Recommended implementation order (PROPOSED)

1. Phase 5 tooling (5a → 5b → 5c → 5d).
2. Device validation of capture (Redmi), then dataset capture and labelling.
3. Phase 5 report with measured figures only.
4. OCR decision (D1/D16) → P-A.
5. P-B calibration.
6. P-C only if Phase 5 shows detector gaps that justify it.
7. P-D cloud readiness last.
8. P-E maintenance in parallel whenever scheduled; P-F after device validation.

---

## 9. Completion checklist — "production-ready visual intelligence" for Saarthi (PROPOSED definition)

Every item must be evidenced (test output, measurement record or signed decision), not asserted.

**Safety and invariants**
- [ ] `check_guide_only.sh` green; no autonomous interaction anywhere; no model-generated coordinates reach the overlay.
- [ ] Every highlight passes fresh-screen revalidation; stale, ambiguous, invalid and low-confidence candidates are measured as rejected on genuine data.
- [ ] Secure and sensitive screens never captured, never uploaded (device-verified).

**Perception quality (genuine data, per language EN/TA/HI and mixed)**
- [ ] Production OCR engine selected, licensed, within the APK ceiling, with measured CER/WER per language.
- [ ] Region precision/recall, grounding accuracy, false-highlight and abstention rates measured, with dataset size and limitations stated.
- [ ] Thresholds calibrated from that data; calibration recorded.

**Device behaviour (Redmi Note 9 Pro Max, Android 12; plus an Android 14+ device)**
- [ ] Overlay-free capture verified free of Saarthi pixels; flicker and swallowed-tap behaviour measured and accepted.
- [ ] Per-stage latency, memory and battery measured and within agreed budgets.
- [ ] Release APK and installed size measured and within the ceiling.
- [ ] API 26–29 fallback verified accessibility-only.

**Privacy and cloud** (only if cloud is to be activated)
- [ ] OCR engine independently verified against the D16 criterion; engine allowlisted.
- [ ] Redaction audited on genuine screens; uncovered-text ratio set from evidence.
- [ ] Legal (DPDP / cross-border) sign-off; `PRIVACY.md` matches the live flow.
- [ ] Limits locked; measured cost per verified task; kill switch documented.
- [ ] Native-speaker-reviewed EN/TA/HI disclosure; consent version updated if text changes.

**Engineering hygiene**
- [ ] All suites green (goldens re-recorded in voice work; backend flake fixed or quarantined with justification); lint free of new errors.
- [ ] `docs/PROGRESS.md`, `PRIVACY.md`, `CONFIG.md` and this roadmap updated with measured results.
- [ ] Voice behaviour unchanged, and the voice-provider governance item resolved by the owner.
