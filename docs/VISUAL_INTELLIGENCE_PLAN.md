# Saarthi Visual Intelligence — Phase 0 Implementation Plan

Date: 2026-12-09. Status: PLAN ONLY. No repo file was modified in Phase 0.

## 0. Repository state (recorded before any change)

| Item | Value |
|---|---|
| Branch | `voice-upgrade` |
| HEAD | `97e4fa9` chore: add pubspec.lock for mobile application dependencies |
| Uncommitted | `?? SAARTHI_NEXT_GEN_ARCHITECTURE_AUDIT.md` (audit report, untracked), `?? logs/` (pre-existing `latency.jsonl`, untracked) |
| Tracked changes | none |
| Guide-only gate | `scripts/check_guide_only.sh` → OK (run in the audit session) |
| Toolchain present | `flutter` at `C:/Users/Nihil/flutter/bin/flutter`, `java` on PATH |
| Existing APK | only `mobile/build/app/outputs/flutter-apk/app-debug.apk` = 95,834,574 bytes (debug, 2026-12-08). **No release baseline exists.** |

Commit mapping correction (the spec swaps two hashes): `537250a` = neural TTS via Sarvam with ElevenLabs fallback; `fbaed00` = STT via Sarvam saaras with ElevenLabs Scribe fallback (Groq STT deleted). Other voice commits: `68ee271` (phone neural voice + Android TTS fallback), `8e44dcc` (streaming STT + captions), `2ac9007` (voice caps, PRIVACY, Wispr removal). All frozen. `APPROVAL NOT RECORDED` stays an open governance item.

## 1. Existing component and responsibility map

| Component | File | Responsibility today | Role in new layer |
|---|---|---|---|
| `SaarthiAccessibilityService` | `accessibility/SaarthiAccessibilityService.kt` (3,446 lines) | events, snapshot, guidance loop, overlays, safety halts, Circle, `takeScreenshot` | host only; new logic goes into `perception/` and is called from 3 seams (below) |
| `AndroidSnapshotSource` | `accessibility/AndroidSnapshotSource.kt` | builds `ScreenSnapshot` from node tree | S0 source, unchanged |
| `SnapshotBuilder` | `screen/SnapshotBuilder.kt` | `ScreenSnapshot` (on-device, unredacted, no node refs) | unchanged; observation id derived from it |
| `ScreenNormalizer` / `Redactor` | `screen/` | `RedactedSnapshot` (only type allowed to leave device, invariant G3) | unchanged; cloud requests carry only redacted labels |
| `ScreenSignature`, `SignatureScorer`, `FuzzyScreenFingerprint` | `screen/` | screen identity, dynamic-content stripping | reused for observation identity / freshness |
| `SettleDetector`, `EventDebouncer` | `accessibility/` | wait for quiet screen | gate before screenshot/OCR |
| `StepResolver` | `resolve/StepResolver.kt` | a11y scoring → `ResolveResult(status RESOLVED/AMBIGUOUS/NOT_FOUND)`; `resolveOnSnapshot` → `Resolution(Confidence HIGH/LOW)` | stays authoritative for a11y; on NOT_FOUND/AMBIGUOUS the coordinator is asked |
| `LiveBoundsTracker` | `resolve/LiveBoundsTracker.kt` | realign node bounds on content/scroll changes | a11y candidates keep using it; OCR/vision candidates are invalidated on scroll instead |
| `EscalationLadder` | `resolve/EscalationLadder.kt` | RESETTLE→SCROLL_HINT→OVERFLOW_MENU→REPLAN→VISION→HONEST_FAILURE | `VISION` rung becomes the entry to local OCR/vision then cloud |
| `PathVerifier`, `PostconditionEvaluator` | `resolve/` | path + 4 postcondition variants on a11y | extended (Phase 4) with OCR-text evidence; a11y semantics unchanged |
| `SessionCoordinator` | `session/SessionCoordinator.kt` | target-found/missing/idle timers | unchanged; receives `onTargetFound()` when a validated candidate is drawn |
| `TargetGeometryValidator` | `overlay/TargetGeometryValidator.kt` | last check before ring: EMPTY/TOO_SMALL/OFF_SCREEN/CLIPPED/UNDER_KEYBOARD/NOT_VISIBLE/OTHER_WINDOW/STALE; doc already allows "on-device text boxes" | reused unchanged; `snapshotIsCurrent` fed by the new freshness check |
| `OverlayManager`, `FloatingOverlayService`, `SpotlightGeometry`, `CardPlacement` | `overlay/` | spotlight, arrows, card, controls | unchanged; consume device-validated `RectF` only |
| `PerceptionStrategy` | `ai/PerceptionStrategy.kt` | Circle tier decision A11Y_ONLY/HYBRID/VISION_ONLY | kept; Circle untouched |
| `ModelRouter` | `ai/ModelRouter.kt` | advisory routing strings | updated text only if needed |
| `VisionFallbackHelper` | `screen/VisionFallbackHelper.kt` | blur non-clickable text/input + numbered marks | **kept for Circle** (preserve behaviour); not used as privacy proof for the new path |
| `CircleSession`, `SelectionResolver` | `circle/` | Circle-to-Ask | untouched (see Q7) |
| `NativeSettings` | `settings/NativeSettings.kt` | `smart_sight`, `speech_rate`, `natural_voice`, `orb` | **shared with voice** — see §12 |
| Bridge | `bridge/SaarthiHostApiImpl.kt:294-306` `applySettings` → `NativeSettings.save(smartSight, rate)` | | **shared with voice** |
| Flutter settings | `lib/core/settings_store.dart`, `preferences_screen.dart`, `consent_screen.dart`, `saarthi_bridge.dart` | Smart-sight toggle (default false) | consent UI extended |
| Backend graph | `agent/graph.py` `_should_use_vision` | routes to `vision_fallback` only if `state.visual_image_bytes` — never set (dead) | repaired in Phase 3 |
| `vision_fallback_node` | `agent/nodes/vision_fallback.py` | numbered-mark selection, opt-in check | replaced by candidate-id selection service |
| `GroqLlmClient.vision` | `llm/groq.py:661-718` | Qwen call; JSON mode; **no reasoning_effort, no token bucket, no max tokens, resolve timeout default** | new `vision_select` path |
| `StubGroqClient.vision` | `llm/stub.py:202` | returns first mark | basis for keyless mock provider |
| `circle_ask` | `api/v1/sessions.py:1249-1323` | sends image if `perception_mode` HYBRID/VISION_ONLY; **no server-side consent check** | untouched unless Q7 approved |
| Prefs | `db/models.py:134` `visual_fallback`, `api/v1/preferences.py`, `agent/schemas.py:590` | server-side copy of consent | used for server enforcement |

Seams in `SaarthiAccessibilityService` (only places touched): (1) the `resolvedNull` branch near line 2514 that today calls `captureVisionFallbackIfSparse`; (2) `captureVisionFallbackIfSparse` (line 3391), which keeps its secure-window halt but stops discarding work; (3) the draw path into `TargetGeometryValidator` (freshness flag).

## 2. Exact proposed file changes

New Kotlin package `mobile/android/app/src/main/kotlin/ai/saarthi/perception/`:

| File | Phase | Purpose |
|---|---|---|
| `PerceptionCandidate.kt` | 1 | data contract, `EvidenceSource`, `Evidence`, `Interactivity` |
| `Observation.kt` | 1 | `ObservationId` (package, screen signature, window id/layer set, rotation, display size, scroll hash, IME state, captured time, frame seq) |
| `FreshnessPolicy.kt` | 1 | `validate(candidate, current)` → `Fresh` / `Stale(reason)` |
| `CandidateValidator.kt` | 1 | freshness + `TargetGeometryValidator` → `Validated(RectF)` / `Rejected(reason)` |
| `AccessibilityCandidates.kt` | 1 | `RedactedSnapshot`/`ScreenSnapshot` → a11y candidates (no behaviour change) |
| `PerceptionCoordinator.kt` | 1 (skeleton), 2, 3 | levels 1→2→3 routing; pure, injectable |
| `ScreenshotSource.kt` | 2 | API-30+ `takeScreenshot` wrapper, API 34+ `takeScreenshotOfWindow` optional, secure-window → halt, bitmap recycle, generation guard |
| `OcrEngine.kt` (+ `OnnxOcrEngine.kt` or `MlKitOcrEngine.kt` per decision) | 2 | interface + implementation |
| `RegionProposer.kt`, `HeuristicRegionProposer.kt` | 2 | node-less control proposals |
| `EvidenceFuser.kt` | 2 | association, IoU dedup, provenance merge |
| `ConfidenceEvaluator.kt` | 2 | evidence-based score + ambiguity margin, abstain rule |
| `ScreenshotRedactor.kt` | 3 | fail-closed redaction for upload |
| `CloudVisionGate.kt` | 3 | consent + sensitivity + redaction-success + budget + network check |
| `CloudVisionClient.kt` (or method in `net/BackendClient.kt`) | 3 | POST candidates + redacted crop; validates returned id ∈ submitted set |

Modified Kotlin:

| File | Phase | Change |
|---|---|---|
| `accessibility/SaarthiAccessibilityService.kt` | 1–4 | 3 seams only (above) |
| `resolve/EscalationLadder.kt` | 4 | `VISION` rung `applies` uses real availability (local OCR always on API 30+, cloud only if gate passes) |
| `resolve/PostconditionEvaluator.kt` | 4 | optional OCR-text evidence for `AnyOfLabels` when a11y empty |
| `settings/NativeSettings.kt` | 3 | new key `cloud_vision_consent` + `cloud_vision_consented_at` (separate method; **shared voice file**, §12) |
| `bridge/SaarthiHostApiImpl.kt` | 3 | new `applyCloudVisionConsent` call (**shared voice file**, §12) |
| `net/BackendClient.kt` | 3 | `visionSelect(...)` |
| `mobile/android/app/build.gradle(.kts)` | 2 | OCR runtime dependency (after approval) |

New/modified Flutter: `lib/features/preferences/preferences_screen.dart`, `lib/features/onboarding/consent_screen.dart` (cloud-vision consent EN/TA/HI), `lib/core/settings_store.dart` (new field), `lib/core/saarthi_bridge.dart` (new method), new `lib/features/preferences/cloud_vision_consent_sheet.dart`, `mobile/pigeons/saarthi.dart` only if the method channel there is Pigeon-generated (verify in Phase 3).

New backend package `backend/app/vision/`:

| File | Phase | Purpose |
|---|---|---|
| `schemas.py` | 3 | `VisionSelectRequest` (redacted candidates, crop b64, goal, lang, observation_id), `VisionSelectResponse` (`candidate_id | null`, `selection_confidence`, `reason_code`) |
| `provider.py` | 3 | `VisionProvider` protocol; `GroqQwenVisionProvider`; `MockVisionProvider` (valid / malformed / unknown id / timeout / 429 / network error modes) |
| `policy.py` | 3 | server consent check (`Preference.visual_fallback` or new column), image-size check, budget check |
| `budget.py` | 3 | per-install and global daily counters (new `usage_vision` table) |
| `service.py` | 3 | orchestration, response validation, telemetry (no image, no OCR text logged) |

Modified backend: `api/v1/sessions.py` (new `POST /v1/sessions/{id}/vision/select`), `agent/graph.py` + `agent/nodes/vision_fallback.py` (remove the dead route or delegate to `vision/service.py` — Q6), `llm/groq.py` (new `vision_select` with explicit `reasoning_effort`, `reasoning_format: hidden`, `max_completion_tokens`, token bucket), `llm/stub.py`, `core/config.py` (**new `vision_*` keys only, shared file**), `db/models.py` + new Alembic revision `0007_usage_vision.py`, `docs/schemas/*.json` + `scripts/gen_models.py` regen if the request is part of the generated contract.

Docs: `docs/PRIVACY.md` (vision rows; voice rows untouched), `docs/PROGRESS.md` (per phase), `docs/CONFIG.md` (vision keys), `.env.example` (vision keys).

Tests/eval: see §10.

## 3. Proposed perception interfaces (Kotlin, sketch)

```kotlin
enum class EvidenceSource { ACCESSIBILITY, LOCAL_OCR, LOCAL_VISION, CLOUD_VISION }

data class ObservationId(
    val packageName: String, val screenSignature: String, val windowKey: String,
    val rotation: Int, val displayW: Int, val displayH: Int,
    val scrollKey: String, val imeVisible: Boolean, val frameSeq: Long, val capturedAtMs: Long,
)

data class Evidence(val source: EvidenceSource, val score: Float, val a11yNodeId: String?,
                    val ocrText: String?, val boxPx: CardPlacement.RectF?)

data class PerceptionCandidate(
    val id: String,                       // "c<frameSeq>-<n>", unique per observation
    val label: String?,                   // device-side, never from cloud
    val sources: Set<EvidenceSource>,
    val boundsPx: CardPlacement.RectF?,   // device-owned only (a11y, OCR box, local detector)
    val a11yNodeId: String?,
    val ocrText: String?,                 // kept on device; never logged
    val localConfidence: Float,           // from ConfidenceEvaluator
    val modelSelectionConfidence: Float?, // cloud, advisory only
    val visible: Boolean,
    val interactivity: Interactivity,     // A11Y_CLICKABLE, A11Y_ANCESTOR, VISUAL_CONTROL, TEXT_ONLY, UNKNOWN
    val observation: ObservationId,
    val ambiguityMargin: Float?,
    val provenance: List<Evidence>,
)

sealed interface Freshness { object Fresh : Freshness; data class Stale(val reason: StaleReason) : Freshness }
enum class StaleReason { SCREEN_CHANGED, ROTATED, SCROLLED, WINDOW_CHANGED, APP_CHANGED, LAYOUT_CHANGED, IME_CHANGED, TOO_OLD, OVERLAY_CONTAMINATED }
```
Rules: CLOUD_VISION never creates a candidate and never sets `boundsPx`; it only sets `modelSelectionConfidence` on an existing id. Overlay accepts only `CandidateValidator.Validated.box`.

## 4. OCR recommendation

Evidence (web research this session; not measured on device):
- ML Kit Text Recognition v2: Latin + Devanagari (+CJK); **Tamil not supported**; bundled ≈ +4 MB per script per ABI, unbundled ≈ +260 KB but downloads via Play services; minSdk 23; "real-time for Latin, slower for others".
- PaddleOCR PP-OCRv5: `ta_PP-OCRv5_mobile_rec` (Tamil+English, 94.2 on its own Tamil set of 2,121 images), `devanagari_PP-OCRv5_mobile_rec` (Hindi+English, 84.96 on 3,611 images), `en_PP-OCRv5_mobile_rec`; shared `PP-OCRv5_mobile_det`. Official Android demo uses ONNX Runtime 1.21.1, minSdk 26; sample pipeline 420 ms for 5 lines on an Android 9 phone (model not named). Code Apache-2.0; **weight licence and file sizes not stated** on pages read.

Recommendation: **one engine — PP-OCRv5 mobile via ONNX Runtime**: shared det model + one rec model chosen per screen (`ta` or `devanagari`; both also read English; `en` rec only if benchmark shows gain). Avoids shipping two OCR stacks; covers Tamil, which ML Kit cannot.
Gate before adoption (Phase 2 step 1, needs approval): spike on genuine fixtures comparing PP-OCRv5 vs ML Kit on EN/HI, PP-OCRv5 on TA; measure APK delta, load time, latency, RAM on the Redmi. If ML Kit wins clearly on EN/HI and APK budget allows, fallback design = ML Kit for Latin/Devanagari + PP-OCRv5 Tamil rec only. Script choice per screen: from app UI locale guess (`RedactedSnapshot.uiLocaleGuess`) + user language; mixed screens run det once and rec per line with a cheap script detector on the first pass (Phase 2 detail).
Open: verify PP-OCRv5 weight licence (Q2).

## 5. Visual detection recommendation

- OmniParser: only `icon_detect_v3` (YOLOv9-E, MIT) + Florence-2 caption (MIT) are licence-clean; server-GPU class (0.6–0.8 s/frame on A100/4090); `icon_detect` v1 is AGPL; HF loader uses `trust_remote_code`. **Not suitable to ship on a phone.** Can be used offline, on a developer machine, to pre-label fixture candidates for human review (dev tool only, never in the app or backend runtime) — needs approval (Q4).
- Phase 2 production proposal: `HeuristicRegionProposer` (no model asset): downscaled grayscale → edge/contrast map → connected components → icon-sized, roughly square blobs and button-like rectangles; drop regions covered by a11y clickables (IoU > 0.10, UFO2 rule) and by OCR text lines; boost by layout priors (bottom/top bars, FAB corners). Emits `LOCAL_VISION` candidates with device geometry, `interactivity = VISUAL_CONTROL`, low base confidence. Deterministic, pure-Kotlin core (operates on `IntArray` pixels like `VisionFallbackHelper.pixelateRegion`), unit-testable with SYNTHETIC images.
- Icon *recognition* (what the icon means) is not solved locally in Phase 2: unlabeled visual candidates are resolved by position hints ("the round button at the bottom right") only when unique, or by consented cloud selection, or the system abstains.
- Phase 5 / later (separate approval): a small learned detector (ONNX, trained on labelled genuine screenshots with an MIT/Apache training stack, not Ultralytics/AGPL) plugged in behind `RegionProposer`, adopted only if it beats the heuristic on the benchmark within the APK ceiling.

## 6. Qwen integration approach

Facts (Groq docs, read 2026-12-09): model `qwen/qwen3.8-27b` (Preview); ≤3 images/request; request with image ≤20 MB; each image = 2,048 input tokens; `reasoning_effort` ∈ `none|default|low|medium|high`; JSON mode with images shown in docs; `reasoning_format` must be `parsed` or `hidden` with JSON mode (`raw` → 400); `include_reasoning` is mutually exclusive with `reasoning_format`; context 131,072, max output 16,384; price $0.80 / 1M input, $4.00 / 1M output (input annotation on the page is inconsistent); rate limits not stated. HF: Apache-2.0.

Design:
- `GroqQwenVisionProvider.select(request)`: one image (redacted crop), text lists only candidate ids + redacted device labels + coarse region; `response_format` JSON object (json_schema if Groq accepts it with images — verified by a keyed smoke test only after approval); `reasoning_effort: "low"` default, `"none"` evaluated as cheaper alternative, `"medium"` never automatic; `reasoning_format: "hidden"`; `max_completion_tokens` from budget; `temperature` from existing setting.
- Response validated: parse JSON; `candidate_id` must be in the submitted set or null; else reason `UNKNOWN_CANDIDATE` → abstain. No coordinates accepted; any numeric box fields are ignored and logged as a counter.
- Errors: timeout → abstain (no retry); 429 → record, honour existing `Retry-After` handling, abstain; 400 for unsupported param → abstain + counter (no silent param stripping in production); malformed → abstain.
- Uses existing Groq token buckets in `llm/groq.py`; keyless → `MockVisionProvider` automatically (same pattern as `SAARTHI_MOCK=1`).

## 7. Privacy and consent design (fail-closed)

Order of checks, on phone, immediately before upload, then again on server:
1. Cloud-vision consent ON and `consented_at` set (phone `NativeSettings`; server `Preference`). Revocation clears both; server rejects with 403 even if phone sends.
2. Screen not sensitive: `SensitiveScreenDetector`, `SafetyConfigCache` package denylist, password fields, `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` → no capture at all (existing halt kept).
3. Capture only after `SettleDetector`; never while Saarthi's own overlay is visible in the frame (prefer `takeScreenshotOfWindow` on API 34+; on 30–33 hide scrim/ring before capture or reject frame as `OVERLAY_CONTAMINATED`).
4. `ScreenshotRedactor` (new, not the Circle blur):
   - Crop to a region around the unresolved candidates (≤ 768 px long edge, JPEG ≤ ~300 KB — size to be confirmed by benchmark).
   - Run local OCR on the crop; **every OCR text line is pixelated** unless it exactly matches a short allowlist of UI words for the current language set (e.g. "Settings", "Book", "Search", their TA/HI forms) or a redacted a11y label already sent as text. Digits-heavy lines, emails, @, ₹ amounts, long words, names in rows → always blurred.
   - Clickable rows are treated like any other text (no clickable exemption).
   - Regions of a11y nodes of type text/input/WebView are pixelated regardless of OCR result.
   - **Fail-closed:** if OCR is unavailable, failed, timed out, or OCR coverage of the crop's high-frequency area is below a threshold (likely text it could not read, e.g. canvas/handwriting/unsupported script), the upload is aborted with reason `REDACTION_UNCERTAIN`.
   - Strip metadata; bytes in memory only; buffers zeroed/recycled; nothing written to `cacheDir`.
5. Budget available (per install and global) and network up.
6. Server: re-checks consent, size limit, budget; never stores or logs image bytes or OCR text; telemetry = counts, latency, outcome codes, estimated cost.
Consent UI: separate "Cloud vision" switch (Smart sight remains the local OCR/vision switch? — Q5), OFF by default, explicit affirmative sheet before first use explaining: what leaves the phone (a blurred crop of part of the screen + button names already shown to Saarthi), when (only when Saarthi cannot find the next button on its own), provider (Groq, model Qwen 3.8 27B, region per provider terms, to be verified), limitations ("blurring is automatic and can miss things; do not use on screens with private information"), how to turn off. EN/TA/HI copy, natural language; Tamil/Hindi copy should be reviewed by a native speaker (I will draft; marked DONE-UNVERIFIED until reviewed).
`PRIVACY.md`: replace the Gemini vision row with the real flow; voice rows untouched.

## 8. Proposed cloud escalation limits (for approval; not locked)

Basis: Groq published price $0.80/1M input, $4.00/1M output; image = 2,048 tokens; assumed prompt ≈ 800 text tokens (candidate list ≤ 30 ids + labels); output ≤ 150 tokens with `reasoning_format: hidden`. Hidden reasoning tokens may still be billed — unknown, so the estimate uses the output cap.
Per call ≈ (2,048 + 800) × 0.80e-6 + 300 × 4e-6 ≈ **$0.0023 + $0.0012 ≈ $0.0035** (upper estimate with 300 output tokens). Published-price arithmetic, not measured spend.

| Limit | Proposed default | Rationale |
|---|---|---|
| Per-install daily escalations | 20 | ~5 hard steps/task × 4 tasks; ≤ ~$0.07/install/day |
| Per-task escalations | 3 | after 3, abstain → honest failure / landmark help |
| Global daily escalations | 2,000 | ≤ ~$7/day, ~$210/month ceiling at published price |
| Max image | 768 px long edge, ≤ 300 KB JPEG, 1 image/request | far under Groq 20 MB / 3 images; crop not full screen |
| Request timeout | 6 s | existing `llm_resolve_timeout_seconds` (3 s) too tight for 27B + image (to be measured) |
| Retries | 0 (timeout, 429, 5xx, malformed) | spec: avoid unnecessary retries; abstain instead |
| Output tokens | `max_completion_tokens` 300 | JSON id + short reason |
| Reasoning | `low` default; `none` A/B in Phase 5 | spec |
| Same-screen cache | reuse result for identical `ObservationId` + goal for 60 s | no duplicate spend |
Day boundary: IST (voice caps use UTC; not changed).

## 9. Proposed APK-size ceiling (for approval)

Baseline: **not measured** (only a 95.8 MB debug APK exists). Step 1 of Phase 2 (needs approval to run `flutter build apk --release --split-per-abi` and `flutter build appbundle`; writes only to `mobile/build/`): record per-ABI release APK and installed size.
Expected additions (to verify by measurement): ONNX Runtime Android native lib (size not stated in sources read), PP-OCRv5 mobile det + 2 rec models (sizes not stated), OpenCV if required by the demo pipeline (avoid if possible; pre/post-processing in Kotlin). ML Kit alternative: ≈ +4 MB per script per ABI bundled.
Proposed ceiling: **≤ +15 MB per arm64-v8a release APK**, models stored uncompressed in assets and loaded lazily on first escalation; if exceeded, Tamil rec model becomes an on-demand verified download (SHA-256 pinned) behind consent — that option needs its own approval. Report APK and installed size separately.

## 10. Test and fixture plan

Pure, device-free units (JVM tests in `mobile/android/app/src/test/kotlin/ai/saarthi/perception/`): `FreshnessPolicyTest` (scroll, rotation, dialog, IME, app switch, multi-window, overlay contamination, bounds drift), `CandidateValidatorTest`, `AccessibilityCandidatesTest` (parity with current `StepResolver` outcomes), `EvidenceFuserTest` (a11y+OCR association, node-less icons kept, IoU dedup, provenance), `ConfidenceEvaluatorTest` (ambiguity → abstain), `HeuristicRegionProposerTest` (SYNTHETIC pixel arrays), `ScreenshotRedactorTest` (WebView/canvas/clickable-row/digits, fail-closed when OCR fails or coverage low), `CloudVisionGateTest` (consent off/on, revoked just before send, sensitive, secure window, budget, offline), `PerceptionCoordinatorTest` (level routing, API 26–29 path skips screenshots).
Existing suites to keep green: all `src/test` Kotlin (notably `Phase1PerceptionResolveTest`, `VisionFallbackTest`, `Phase4CircleAndRouterTest`, `TargetGeometryValidatorTest`, `HighlightGateTest`, replay suites), Flutter `mobile/test/*`, backend `pytest`, `scripts/check_guide_only.sh`, `scripts/check_secrets.sh`.
Backend (`backend/tests/vision/`): provider validation (valid, malformed, unknown id, timeout, 429, network error, unsupported reasoning param → 400), budget per-install/global, consent enforcement incl. revoked, size limit, no image/OCR text in logs (extend `test_log_lint.py`), keyless mock; all with `httpx.MockTransport` / mock provider — **no live Groq calls in tests**.
Integration: replay harness fixtures where a11y misses a target and OCR/visual candidates resolve it (SYNTHETIC, labelled as such); offline guidance unchanged; completion only on verified postcondition.
Fixtures: `eval/perception/fixtures/{synthetic,genuine}/` + `manifest.schema.json` (fields: id, source SYNTHETIC|GENUINE, device, android version, app package+version, language tags, expected text lines with boxes, expected control boxes, a11y node present/absent per control, target label, reviewer, review date, consent note). Genuine screenshots: captured by you on the Redmi Note 9 Pro Max from test accounts, manually labelled; **storage decision needed** (Q8) because they may contain personal data. No accuracy figure is reported from synthetic fixtures.

## 11. Dependency and licensing analysis

| Candidate | Licence | Use | Status |
|---|---|---|---|
| ONNX Runtime Android | MIT (to verify version notice) | OCR inference | proposed |
| PaddleOCR code / PP-OCRv5 models | code Apache-2.0; **weights licence not stated** | OCR | verify before bundling (Q2) |
| RapidOCR / RapidOcrAndroidOnnx | Apache-2.0 | reference for ORT pre/post-processing | reference only |
| ML Kit text recognition v2 | Google ML Kit terms (not read) | alternative EN/HI | benchmark only |
| OpenCV | Apache-2.0 | avoid unless needed | not planned |
| OmniParser `icon_detect_v3` + Florence-2 caption | MIT | dev-only fixture pre-labelling | optional, Q4 |
| OmniParser `icon_detect` (v1), Ultralytics, Mobilerun Portal | AGPL-3.0 | — | **rejected** |
| Ferret-UI weights | Apple research-only | — | rejected (concepts only) |
| UFO / UFO2 | MIT | concepts (IoU dedup, pseudo-controls, pre-action validation) | no code imported |
| Qwen 3.8 27B | Apache-2.0 (HF), Groq Preview terms | cloud selection | via existing Groq client |
No new backend Python dependency planned (httpx, pydantic, sqlalchemy already present).

## 12. Risks and unresolved questions

Shared voice-related files (spec §1 requires stopping to explain):
- `settings/NativeSettings.kt` — stores `natural_voice` and `speech_rate` next to `smart_sight`. Plan adds new keys and new methods only; `save(context, smartSight, speechRate)` and all voice keys untouched.
- `bridge/SaarthiHostApiImpl.kt` `applySettings` — saves smart sight and speech rate together. Plan adds a separate method; existing branch untouched.
- `lib/core/settings_store.dart`, `preferences_screen.dart` — also hold Natural voice. Plan adds fields/widgets only.
- `backend/app/core/config.py` — holds voice settings. Plan appends `vision_*` keys only.
- `docs/PRIVACY.md`, `docs/CONFIG.md`, `.env.example` — contain voice rows/keys. Plan edits vision rows/keys only.
- `SaarthiAccessibilityService.kt` — hosts TTS calls. Plan touches only the 3 perception seams.
No voice code path, default, dependency or provider changes. If you prefer, consent can live in a new `PerceptionSettings.kt` / new bridge channel to avoid touching the shared files at all (Q1).

Other risks: Qwen 3.8 27B is Preview on Groq (may change); OCR latency on a 2020 mid-range phone may exceed budgets; heuristic proposer false positives (mitigated: low base confidence, never highlighted without unique resolution or consented selection); API 30–33 overlay contamination in screenshots; god-class growth; screenshot of other people's data on WebView/canvas screens (fail-closed rule); genuine fixtures holding personal data.

Questions needing your decision:
- Q1: Touch shared settings files (additive only) or isolate consent in new files?
- Q2: OK to verify PP-OCRv5 weight licence and, if Apache-2.0, choose PP-OCRv5 + ONNX Runtime as the single OCR engine (with an ML Kit comparison in the Phase 2 spike)?
- Q3: Approve running release builds to measure the APK baseline, and the +15 MB arm64 ceiling?
- Q4: Allow OmniParser v3 (MIT) as an offline, developer-only fixture pre-labelling tool?
- Q5: One switch or two? Proposed: keep "Smart sight" = local OCR/visual detection (no data leaves the phone), add a new separate "Cloud vision" consent (OFF). Note: today Smart sight already gates Circle-to-Ask image upload.
- Q6: Repair the dead backend route by deleting `vision_fallback` routing in `graph.py` and using the new `/vision/select` endpoint (recommended), or feed `visual_image_bytes` through the event stream?
- Q7: Add a server-side consent check to `circle-ask` image handling (narrow privacy fix; behaviour otherwise unchanged)?
- Q8: Where may genuine screenshots live — git (only test-account screens), git-LFS, or outside the repo?
- Q9: Approve the §8 budget defaults or give your own.
- Q10: Day boundary IST for vision caps?

## 13. Phase-by-phase plan (each phase stops for review; one commit per phase on `voice-upgrade`; untracked audit file and `logs/` not staged)

Phase 1 — foundation: `perception/` contracts, `ObservationId`, `FreshnessPolicy`, `CandidateValidator`, `AccessibilityCandidates`, coordinator skeleton returning today's a11y result; wire freshness into `TargetGeometryValidator.snapshotIsCurrent` at the draw seam. Accessibility-only behaviour identical (parity tests). Run Kotlin unit tests, Flutter tests, backend tests, guide-only gate. PROGRESS entry. Commit.
Phase 2 — local OCR + visual candidates: APK baseline; OCR spike (PP-OCRv5 vs ML Kit) on fixtures; integrate chosen engine behind `OcrEngine` (lazy load, background thread); `ScreenshotSource` (API 30+, API 26–29 skip); `HeuristicRegionProposer`; `EvidenceFuser`; `ConfidenceEvaluator`; abstain path. Device accuracy = DONE-UNVERIFIED until measured on the Redmi.
Phase 3 — cloud escalation: backend `vision/` package, endpoint, Groq `vision_select`, mock provider, budget table + migration, server consent; phone `ScreenshotRedactor`, `CloudVisionGate`, client; consent UI EN/TA/HI; PRIVACY.md; dead route repair.
Phase 4 — guidance integration: `EscalationLadder.VISION` real; `StepResolver` NOT_FOUND/AMBIGUOUS → coordinator; validated candidates into spotlight/arrow; OCR postcondition evidence; abstain/recovery; regression + guide-only.
Phase 5 — evaluation: genuine fixtures, OCR CER/WER, region precision/recall, grounding accuracy, false-highlight, abstention, stale rejection, per-stage latency, RAM, APK/installed size, battery, escalation %, cost per verified task — separated by automated / emulator / synthetic / genuine / physical device.
