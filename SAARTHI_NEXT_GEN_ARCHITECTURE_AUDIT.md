# SAARTHI — Next-Generation Architecture, Hybrid Visual Intelligence & Feature Audit

Audit date: 2026-12-09. Repo: `Saarthi-r3`, branch `voice-upgrade`, HEAD `97e4fa9`. MAGA folder: `../maga` (read-only, not a git repo here).
Audit only. No application code, config, README, deck, MAGA or dependency was changed. No branch or commit was made.

**Evidence tags.** `[CODE]` seen in repo (path given). `[PAPER]` from a cited URL (found by web search this session; search snippets only, full papers not read, so treat numbers as *as reported by search results*). `[OPINION]` my own view. `[NOT MEASURED]` no telemetry exists.

**Not run:** the Flutter/Kotlin/pytest suites, and no device was available. Anything "works on device" is therefore `UNVERIFIED-ON-DEVICE` unless a repo doc says otherwise. `bash scripts/check_guide_only.sh` was run: **`OK: no performAction / dispatchGesture / performGlobalAction in production code.`** [CODE] `scripts/check_guide_only.sh`

---

## 1. Executive Summary

1. **Saarthi's perception is accessibility-only in practice.** There is no OCR, no on-device ML runtime (no ML Kit, TFLite, ONNX) and no icon detector. [CODE] grep of `mobile/android/app/build.gradle*`, `mobile/android/app/src/main`, `mobile/pubspec.yaml` found none.
2. **The existing "vision fallback" is largely dead in the guided flow.** The backend graph routes to `vision_fallback` only when `state.visual_image_bytes` is set, and nothing ever sets it. [CODE] `backend/app/agent/graph.py:22-27`; `visual_image_bytes` appears only in `graph.py`, `state.py`, `nodes/vision_fallback.py`. On the phone, `captureVisionFallbackIfSparse` builds the blurred JPEG and **discards it**; it only uses the screenshot call to detect secure windows. [CODE] `SaarthiAccessibilityService.kt:3391-3430`. The only live image path is user-initiated Circle-to-Ask (`/v1/sessions/{id}/circle-ask`). [CODE] `backend/app/api/v1/sessions.py:1249-1323`.
3. **Even if wired, vision could not find what accessibility misses.** Numbered marks are drawn only over existing accessibility elements (`assignNumberedMarks` iterates `RedactedElement`s), and the model may only answer with a mark that maps to an existing `element_id`. [CODE] `VisionFallbackHelper.kt:29-38`, `vision_fallback.py:103-110`. An icon with no node can never be chosen. This is the central gap the hybrid layer must fill.
4. **The guidance experience is already strong.** Spotlight scrim with cut-out, off-screen edge arrows, success tick, card placement, controls window, escalation ladder, postconditions, blocker detection, settle detection all exist. [CODE] `OverlayManager.kt`, `CardPlacement.kt`, `EscalationLadder.kt`, `PostconditionEvaluator.kt`, `BlockerDetector.kt`, `SettleDetector.kt`. Part 3 is mostly "wire the new perception into what exists", not "build overlays".
5. **Recommended architecture (one):** *Accessibility-first, evidence-fused, escalate-on-miss* — Stage 0 a11y (always), Stage 1 on-device OCR (only when the target is unresolved), Stage 2 on-device UI-element proposals (only when still unresolved), Stage 3 cloud VLM with consent (only when still unresolved), all feeding one `PerceptionCandidate` fusion layer whose output is **re-validated against a fresh a11y/OCR observation** before the overlay draws. A model never authorises a target. See §10.
6. **Voice: provider swap has no recorded approval.** Primary STT moved Groq Whisper → Sarvam, and ElevenLabs (explicitly excluded in two earlier docs) was added, in commits `537250a`/`fbaed00` by author `Dakshin10`. `APPROVAL NOT RECORDED`. See §14.
7. **Voice cost is not measurable today** (`NOT MEASURED — INSUFFICIENT TELEMETRY`) and the daily STT cap **under-counts real provider spend**, because the "streaming" STT re-submits all audio heard so far every ~1.2 s to a batch endpoint. [CODE] `backend/app/integrations/voice/listen.py:3-5,71-79`, `backend/app/api/v1/voice.py:247-249`. See §15.
8. **Docs are stale in several user-visible places:** README still says STT is Groq Whisper (`README.md:96,246,263`), `docs/decisions.md` D6 still says "zero paid ElevenLabs", and `saarthi-docs/*` still describe Wispr as primary. See §14.4.
9. **MAGA is a different product** (an elder's voice companion that *acts* on the phone). Most of it is not for Saarthi; the best transferable pieces are measured-pointing methodology, per-stage latency discipline, the confirmation-gate pattern, the context-engine idea (conceptually), and a few voice utilities already ported. See §12–13.

Top P0s: (a) record a provider-approval decision and fix the cap accounting; (b) build the perception evidence model + validation gate; (c) on-device OCR; (d) screenshot-redaction fix before any cloud upload (clickable-label text is not blurred today); (e) real-device benchmark set for perception.

---

## 2. Current Saarthi Architecture Audit

### 2.1 Layout and size [CODE]
- Flutter UI: `mobile/lib/` (~6.7k lines Dart; `core/backend_api.dart` 1581, `features/conversation/chat_screen.dart` 885).
- Android native: `mobile/android/app/src/main/kotlin/ai/saarthi/` (~29k lines Kotlin incl. tests; `SaarthiAccessibilityService.kt` 3446, `OverlayManager.kt` 1624, `StepCardView.kt` 954).
- Backend: `backend/app/` FastAPI + LangGraph (~23k lines Python).
- History: 148 commits; authors Nihil 63, Dakshin10 78, Dakshin Raj 7. [CODE] `git log`.

### 2.2 Component verification (names the task asked about)

| Component | Exists? | Actual responsibility / integration | Status |
|---|---|---|---|
| `SaarthiAccessibilityService` | yes `accessibility/SaarthiAccessibilityService.kt` (3446 lines) | Event intake, snapshot capture, guidance loop, overlay driving, safety halts, Circle-to-Ask, screenshot capture. God-class. | Implemented; unverified on a real device for most paths [CODE] `docs/DEVICE_CHECKS.md` lists D-01..D-38 as a pending checklist |
| `ScreenNormalizer` | yes `screen/ScreenNormalizer.kt` | Walks the node tree, merges clickable-container child text, caps `MAX_ELEMENTS=60`, `MAX_TEXT_LEN=80`, filters window/IME chrome | Implemented (MAGA-derived P-1/P-2) |
| `StepResolver` | yes `resolve/StepResolver.kt` (530) | On-device ranked match of the step target against the snapshot; shortlist for live agent; header cites "ScreenSaathi TargetResolver" hardening | Implemented |
| `OverlayManager` | yes `overlay/OverlayManager.kt` (1624) | Bubble, 45% scrim with target cut-out, ring, step card, controls window, cursor flight, off-screen arrows, success tick, Circle selection. Uses `TYPE_ACCESSIBILITY_OVERLAY` when hosted by the service. | Implemented |
| `CardPlacement` | yes `overlay/CardPlacement.kt` | Safe-bounds math, card placed away from target | Implemented, unit-tested |
| `PostconditionEvaluator` | yes `resolve/PostconditionEvaluator.kt` | 4 variants (`AnyOfLabels`, `ElementState`, `RowSubtitle`, `PackageOnly`); mirrors `backend/app/agent/nodes/verify.py` | Implemented |
| `PathVerifier` | yes `resolve/PathVerifier.kt` | Verifies the user is on the expected path | Implemented |
| `EscalationLadder` | yes `resolve/EscalationLadder.kt` | `RESETTLE → SCROLL_HINT → OVERFLOW_MENU → REPLAN → VISION → HONEST_FAILURE`. The `VISION` rung exists but has no working implementation behind it (see 2.4) | Partially implemented |
| `SessionCoordinator` | yes `session/SessionCoordinator.kt` | Target-found/missing timers, idle policy | Implemented |
| `VoiceController` | **no** (deleted in `2ac9007`) | Was the Wispr stack | Removed |
| `VoiceTurnRouter` | **not found** in `mobile/lib`, `mobile/android/app/src`, `backend/app`, `docs` | Name in the brief does not exist; nearest equivalents: `voice/ControlGrammar.kt`, `ai/ModelRouter.kt` | Documented-in-prompt only |
| `BackendClient` | yes `net/BackendClient.kt` (363) | REST client: events, voice, `circleAsk(...)`, `sendSensitiveHalt` | Implemented |

### 2.3 Feature classification

| Feature | Class | Evidence |
|---|---|---|
| a11y snapshot + redaction + normalization | Fully implemented | `ScreenNormalizer.kt`, `Redactor.kt`, `SnapshotBuilder.kt` |
| Spotlight/scrim, ring, arrows, card, tick | Fully implemented, unverified on device | `OverlayManager.kt`, `docs/DEVICE_CHECKS.md` |
| Escalation ladder `VISION` rung | Configured but unused | `EscalationLadder.kt`; no producer of image bytes |
| Guided-flow vision fallback (backend node) | Broken/incomplete (unreachable) | `graph.py:22-27`; `visual_image_bytes` never set |
| `captureVisionFallbackIfSparse` | Broken/incomplete (output discarded) | `SaarthiAccessibilityService.kt:3391-3430` |
| Circle-to-Ask (lasso/tap → resolve → optional blurred image → `/circle-ask`) | Implemented but unverified on a real device | `circle/*`, `ai/PerceptionStrategy.kt` |
| `PerceptionStrategy` 3-tier (A11Y_ONLY / HYBRID / VISION_ONLY) | Fully implemented as a decision function; used only by Circle | `ai/PerceptionStrategy.kt` |
| `ModelRouter` | Implemented; advisory only | `ai/ModelRouter.kt` |
| OCR | Not implemented | no ML Kit/Tesseract/Paddle in build files |
| Icon / interactive-region detection | Not implemented | same |
| Screen-transition detection | Implemented via a11y signature | `screen/ScreenSignature.kt`, `SignatureScorer.kt`, `SettleDetector.kt` |
| Scroll awareness | Implemented (P-6) | `resolve/LiveBoundsTracker`, `P5P6BlockerAndScrollTest.kt` |
| Neural TTS, streaming STT, caps | Implemented (backend); phone side unverified | §14–16 |
| Wispr | Removed | `2ac9007` |
| On-device offline recipes / nav graph | Implemented | `resolve/LocalNavGraph.kt`, `RecipeAdapter.kt`, `memory/MemoryPackStore.kt` |

### 2.4 ScreenSaathi-derived visual selection work [CODE]
"ScreenSaathi" is named once in the tree, as the origin of hardening in `StepResolver.kt:10`. The ScreenSaathi-style artifacts are the `circle/` package (`CircleSelectionView`, `SelectionResolver`, `ScreenSelection`, `CircleSession`) and `ai/{PerceptionStrategy,ModelRouter}`.
- Inherited/adapted: lasso/tap selection → resolve against `RedactedSnapshot` first (`MIN_COVERAGE 0.30`, `MIN_SCORE 35`, `AMBIGUITY_MARGIN 12`) → decide tier → optional blurred crop upload. `SelectionResolver.kt:14-20`.
- Missing: the resolver's output (`SelectedTarget` with `confidence`, `alternatives`, `ambiguous`) is the closest thing Saarthi has to an evidence record, but it is Circle-only and not shared with the guidance loop. The tier decision returns `VISION_ONLY` when the lasso has no a11y semantics — but the "vision" it calls only *explains* (caption), it does not *localise*.
- `CircleSession` guards async screenshot races with a generation counter and recycles bitmaps — good pattern to reuse. `CircleSession.kt:8-12`.

### 2.5 Backend/AI [CODE]
FastAPI + LangGraph routes events: UTTERANCE → `intent`; SCREEN_CHANGED → `live_agent`/`vision_fallback`/`verify`; CONTROL/USER_IDLE → `resolve`; SENSITIVE → `safety` (`agent/graph.py:30-43`). LLM: Groq `openai/gpt-oss-20b|120b`, vision `qwen/qwen3.8-27b` (`core/config.py:54-59`), with token buckets and 429 honesty (`llm/groq.py`, decision D6). Navigation KB: `backend/app/nav/` (crawled graph, pgvector/SQLite, app map), offline recipes `backend/app/recipes/`, mock mode `llm/stub.py`.

### 2.6 UI/voice upgrade quality
See §3.

---

## 3. Existing UI and Voice Upgrade Assessment

### 3.1 UI upgrade (`ui-rebuild`, 42 commits U0–U21d) [CODE] `docs/UI_REBUILD_FINAL_AUDIT.md`
- Delivered: Home, Listening screen with waveform, Confirm screen (only when unsure/risky), History from on-device outcomes, Settings that persist, Smart-sight consent separate from trace consent, bundled Noto fonts, dark mode, TalkBack labels. 
- Integration quality: good where measured (widget/golden/TalkBack-guideline tests per `u18a..u20a`), but **every behavioural item is `DONE-UNVERIFIED` on a phone** (`docs/DEVICE_CHECKS.md` D-01..D-38, none ticked). [CODE]
- Claim to correct: the final audit says "Smart sight screenshots are still blurred on the phone before upload". True only for Circle-to-Ask; the guided path uploads nothing (§1.2). And the blur is incomplete (§4.6). [CODE] `VisionFallbackHelper.kt:92-102`
- Invariant "no model-generated coordinates" holds: ring/scrim come from node bounds via `TargetGeometryValidator` at `showStep`. [CODE] `UI_REBUILD_FINAL_AUDIT.md` invariants table. This invariant is the right base for the hybrid layer (§10): fused candidates must still resolve to *observed* bounds (a11y node bounds, OCR word boxes, or detector boxes validated on a fresh frame), never raw VLM numbers.

### 3.2 Voice upgrade (`voice-upgrade`, 6 commits 2026-12-09) [CODE]
| Piece | State |
|---|---|
| Neural TTS (Sarvam `bulbul:v4-flash` → ElevenLabs `eleven_flash_v2_5`), disk cache, per-clause failover | Implemented, mocked-transport tests (`backend/tests/voice/`); phone playback via `NeuralVoicePlayer.kt` falls back to Android TTS |
| Batch STT chain Sarvam → ElevenLabs Scribe with 3-fail/60 s breaker | Implemented (`integrations/voice/stt.py`) |
| "Streaming" STT + live captions | Implemented, but **not true streaming**: re-transcribes the whole buffer every 1.2 s (`listen.py`). `docs/VOICE_UPGRADE_PLAN.md` Phase 4 promised Sarvam realtime WS with VAD, filler hold, warm socket; none of that shipped. |
| Daily caps | Implemented (§15), accounting flawed |
| Wispr removal | Done in `2ac9007` |
| Plan-vs-code drift | Plan says ElevenLabs v3 + scribe_v2, `STT_SILENCE_MS`, `keyterms`, filler hold; code/config use flash_v2.5 + scribe_v1 and none of the Maga voice extras. Fine, but `VOICE_UPGRADE_PLAN.md` still says "implemented (phases 0-5)". |

---

## 4. Hybrid Visual Intelligence Research

### 4.1 What accessibility gives and where it fails [CODE]+[OPINION]
Saarthi's service declares `canRetrieveWindowContent` and `canTakeScreenshot` (`res/xml/*accessibility*`). It extracts text, content description, role, bounds, clickable/scrollable/visible, `clickableAncestorId`, package, activity hint (`RedactedElement`). Failure modes: Flutter/Compose-canvas and games (no nodes), WebViews with partial trees, image-only buttons without `contentDescription`, custom-drawn bottom bars, `FLAG_SECURE` windows (no screenshot either), stale nodes mid-animation. `[OPINION]` Indian "super apps" (ride, payments, shopping) use many icon-only controls and WebView/React-Native surfaces, so this is the common case, not a corner case — but the repo has **no measured rate** of a11y-miss. Baseline measurement is a P0 (§20).

### 4.2 Local OCR options on Android
| Option | Offline | Scripts | Notes | Source |
|---|---|---|---|---|
| ML Kit Text Recognition v2 | yes (bundled ~4 MB/script/arch, or Play-services unbundled) | Latin, Devanagari, Chinese, Japanese, Korean. **Tamil not listed.** | Returns text blocks/lines/elements with bounding boxes; easiest integration | [PAPER] https://developers.google.com/ml-kit/vision/text-recognition/v2 (search snippet; Tamil absence = not found in results, verify on the language table) |
| PaddleOCR / PP-OCR mobile (Lite) via ONNX/NCNN | yes | multilingual models incl. Tamil exist in the PaddleOCR project | More integration work; native libs | UNVERIFIED — not searched this session |
| Tesseract (tess-two) | yes | `tam`, `hin`, `eng` traineddata | slow, poor on UI text | UNVERIFIED |
| Cloud OCR / VLM | no | all | privacy + cost | — |

`[OPINION]` Saarthi's three languages are EN/TA/HI. ML Kit covers EN and HI on-device; Tamil needs either a second engine or a VLM escalation. Important nuance: **the guidance target is usually the *app's* label, which is mostly Latin or the app's UI language**, while the user's instruction language is separate. Do not assume Tamil OCR is needed until app-label languages are sampled. Latency/battery: **NOT MEASURED** (no search result and no device).

### 4.3 Visual element detection / icon recognition / grounding
Research map (all `[PAPER]` unless stated; see §5–9 for the four mandated projects):
- Interactable-region detection + icon captioning: OmniParser (§5).
- Referring/grounding with high-res handling: Ferret-UI 1/2 (§7).
- Benchmarks: ScreenSpot-Pro — 1,581 instructions, targets average 0.07% of screen area, best baseline 18.9% at release; training-free visual search (ScreenSeekeR) reached 48.1%. https://arxiv.org/abs/2504.07981 . Moral: small targets on large screens are hard for whole-image VLMs; **crop-and-zoom around a candidate region beats global prompts**.
- Open-weight GUI grounders: Qwen2.5-VL-3B 80.9 and -7B 88.8 on ScreenSpot-v2, UI-TARS-7B 91.6, OS-Atlas-7B ~84–85, Qwen3-VL-8B 91.7–92.1 (numbers vary by who ran them; one re-run gave Qwen3-VL-2B 57.4). ScreenSpot-Pro: Qwen2.5-VL-3B 25.9, -7B 29.0, -72B 43.6. Via search aggregation: https://arxiv.org/pdf/2511.00810 , https://arxiv.org/pdf/2506.03143 (GUI-Actor), https://arxiv.org/pdf/2507.05791 (GTA1), https://arxiv.org/pdf/2512.22047 (MAI-UI), https://arxiv.org/pdf/2605.02630 (AutoFocus, uncertainty-aware visual search), https://arxiv.org/pdf/2608.03270 (GUI-Lens, coarse-to-fine cropping). I did **not** open these PDFs; treat the numbers as indicative.
- Adaptive model routing for GUI agents: https://arxiv.org/pdf/2603.12823 (title only).
- Android benchmarks (Android in the Wild, AndroidWorld, AndroidControl): `UNVERIFIED` — the search returned nothing for them; do not cite numbers.

`[OPINION]` Takeaways that matter for Saarthi: (1) grounders output coordinates; Saarthi's invariant forbids trusting coordinates — so use VLMs for **"which of these candidate boxes"** (set-of-marks style, as `VisionFallbackHelper` already does) rather than free coordinates; (2) crop around candidates and re-ask beats one big prompt; (3) uncertainty-aware escalation (AutoFocus-style) matches the confidence-ladder needed here.

### 4.4 VLM escalation — when is it *necessary*?
`[OPINION]` Only when, after a11y + OCR (+ proposals), the step's target has no candidate above threshold **and** the screen is not sensitive **and** the user has consented. Repo reality: `EscalationLadder` already puts `VISION` after `REPLAN` and before `HONEST_FAILURE`; `PerceptionStrategy` already puts pixels only on low confidence. Keep both semantics.
Models: today Groq-hosted `qwen/qwen3.8-27b` (`core/config.py:59`) [CODE]. Alternatives: Qwen2.5/3-VL small on a self-hosted GPU for data residency [PAPER, see above]; Claude/others via API. MAGA measured Claude-family pointing on 2 launcher/settings screens (§12) [CODE `maga/bench/phone/pointing/results.json`] — tiny sample, not evidence for hard screens.

### 4.5 Evidence fusion — design inputs
Fusion needs: spatial matching (IoU/containment between OCR word boxes, a11y bounds, detector boxes), duplicate suppression (NMS by IoU + label similarity), conflict rules (a11y label wins on semantics; detector wins when no node; OCR text wins when a11y text empty), calibration (per-source scores are not comparable — map each to an empirical hit-rate bucket measured on a Saarthi benchmark; do not average raw scores). `[OPINION]` Existing seed: `SelectionResolver` (score, coverage, ambiguity margin) and `StepResolver` ranking. Reuse their scoring shape.

### 4.6 Screenshot privacy findings in the *existing* upload path [CODE] `VisionFallbackHelper.kt:80-125`
1. Only `!clickable && role in {text,input}` elements are pixelated (16 px blocks). **Clickable rows are not blurred** — e.g. a chat-list row or contact tile is a clickable container, so names/phone numbers render in the JPEG.
2. Blur is driven by a11y elements. **Text in WebViews/canvas/images (exactly the cases that trigger vision) is not blurred at all**, because there is no element to blur.
3. Downscale to 1024 px long edge, JPEG q75 — which preserves legibility of body text.
4. The server drops the bytes after the call (`vision_fallback.py` `finally`), and `PRIVACY.md` says the JPEG is deleted — a policy promise, not a technical guarantee; the provider (Groq) still receives it.
5. `PRIVACY.md` says the vision model is **Gemini** ("Deleted immediately after Gemini call"); code uses Groq/Qwen. Doc mismatch. [CODE] `docs/PRIVACY.md` row "Opt-in Vision Fallback".
Consequence: **the current redaction is not sufficient to justify enabling cloud vision on arbitrary screens.** Required design in §10.7.

---

## 5. Microsoft OmniParser Analysis

Sources: https://github.com/microsoft/OmniParser , https://huggingface.co/microsoft/OmniParser-v2.0 , https://www.microsoft.com/en-us/research/articles/omniparser-v2-turning-any-llm-into-a-computer-use-agent/ . Read this session via page fetch; the repo's code was not cloned or run.

**What it is.** [PAPER] A screenshot parser with two learned components: an interactable-region detector and an icon captioner. It converts a pixel screenshot into a list of boxes (+ captions), so any LLM can pick an element.
- Detector `icon_detect`: fine-tuned YOLOv8, **AGPL-3.0**. `icon_detect_v3/model.pt`: fine-tuned YOLOv9-E, **MIT**, TorchScript, needs only `torch`; weights currently on HF `refs/pr/37`. Captioner `icon_caption`: fine-tuned Florence-2 base, **MIT**. All-MIT combination = `icon_detect_v3` + `icon_caption`. The README news item and the license table disagree about the AGPL detector; per-folder LICENSE files must be checked before shipping.
- Detector inference (HF card): letterbox to 1280, strides 8/16/32, `CONF_THRESHOLD=0.05`, `IOU_THRESHOLD=0.45`, torchvision NMS; output `boxes` (N,4 xyxy, original-image px) + `scores`, single class. Card warns raising confidence much above 0.1 drops real small elements.
- Latency (HF card): 0.6 s/frame on A100, 0.8 s on a 4090, "60% improvement" vs V1. Model sizes: **not stated**. A third-party summary of the UFO2 paper gives Florence-2 caption model as 0.23B. ScreenSpot-Pro: 39.6 (HF card) vs 39.5 (README) — with GPT-4o as the planner, per one third-party guide; other benchmark numbers not stated.
- Output schema/IDs: not stated on the pages read.
- Risk notes: HF card lists `trust_remote_code=True` for loading via Transformers (remote code execution surface); install depends on an unmerged HF PR. A CVE is mentioned in a third-party install guide title (CVE-2025-55322) — not verified.

**Transferable to Saarthi** [OPINION]
1. *Concept:* a single-class "is this an interactable region" detector. Useful to fill the exact hole in §1.3: a candidate region with no a11y node.
2. *Caption only the unresolved regions.* Do not caption everything. Caption (or OCR) only the few detector boxes that survive dedup against a11y bounds and are near the expected target area.
3. *Dedup rule from UFO2:* discard detector boxes with IoU > 10% against any a11y control (§6).
4. *Do not adopt as-is:* YOLOv9-E + Florence-2 are server-class GPU workloads. 0.6–0.8 s on A100/4090 says nothing about a phone CPU/NPU, **NOT MEASURED**. On-device path would need a distilled/INT8 detector (YOLO-nano class) trained on Android screenshots — that training data (Saarthi's own crawl screens, `tools/app_crawler`, `docs/ui_audit/`) is the real asset. Server-side use means uploading screenshots, which brings §4.6 privacy cost.
5. Licensing: choose v3 detector + Florence-2 caption (MIT). Never ship the AGPL `icon_detect`.

---

## 6. Microsoft UFO / UFO² Analysis

Sources: https://github.com/microsoft/UFO (MIT), https://arxiv.org/abs/2504.14603 (UFO2: The Desktop AgentOS). The v1 paper (arXiv 2402.07939) was **not read**: UFO v1 details are `UNVERIFIED`. Items marked (s) are from a model-extracted tail of the HTML and need checking against the PDF before quoting.

**UFO2 (v2.0.0, Apr 2025)** [PAPER]
- HostAgent decomposes tasks and dispatches to per-app AppAgents (ReAct-style loop); hybrid GUI+API action layer; HostAgent/AppAgent finite-state machines with a PENDING state that asks the user to confirm risky actions; Task Evaluator (LLM judge).
- **Hybrid control detection (§3.4):** query Windows UI Automation first, filter by visible/enabled; add OmniParser-v2 visual-only detections; **discard visual detections whose IoU with any UIA control exceeds 10% (s)**; wrap survivors as pseudo-UIA objects so downstream code treats them uniformly; Set-of-Mark annotates the screenshot. The paper reports 27.9% and 56.7% of detections discarded as UIA overlaps (s), not clearly tied to a benchmark.
- **Knowledge substrate:** help documents and past successful runs are stored as retrievable records (34 help docs in eval, ≤1 retrieved per task, ≤3 past logs); no fine-tuning (s).
- **State & traces:** shared append-only blackboard plus private per-agent state; per-session Markdown execution log with prompts, outputs, control metadata, UI snapshots, errors; claims deterministic replay (s).
- **Speculative multi-action:** one LLM call predicts k actions, each re-validated against UIA before execution; stop and replan on first failure. Average steps e.g. OSWorld-W GPT-4o 13.30→7.40 (s); README "51% fewer LLM calls".
- Per-action precondition checks; 30-step cap in eval. Windows-specific: UIA, Win32/COM, PiP desktop over RDP loopback, named pipes — **none transferable**.

**What transfers to Saarthi** [OPINION]
| UFO2 idea | Saarthi mapping | Verdict |
|---|---|---|
| Accessibility-first, vision-additive, IoU-dedup | the fusion rule in §10.4 | adopt (concept) |
| Pseudo-UIA wrapper for visual-only controls | `PerceptionCandidate` implementing the same interface as `RedactedElement` so `StepResolver`, `TargetGeometryValidator` need no special-casing | adopt (concept) |
| Per-action precondition validation | `PostconditionEvaluator` + a new *pre*condition "target still at these bounds on a fresh frame" before drawing | adopt (extends existing) |
| Execution log with UI snapshots enabling replay | Saarthi has `SnapshotRecorder` (debug) + `EdgeCaseReplayTest`/`ReplayHarness`; add a redacted perception trace | adopt (concept) |
| Knowledge substrate (docs + past runs) | Saarthi's Nav KB + `promote_traces.py` + offline recipes already are this | already exists |
| Speculative multi-action | Conflicts with guide-first: user performs each step. `PlanAheadExecutor` already pre-fetches next-step guidance without acting | do not adopt as action batching |
| HostAgent/AppAgent hierarchy | overkill; LangGraph graph already routes | not recommended |
| PENDING confirmation state | already analogous to Confirm screen and `HOLD` | exists |

---

## 7. Apple Ferret-UI / Ferret-UI 2 Analysis

Sources: https://github.com/apple-aiml-research/ml-ferret (and `ferretui/` subfolder), https://machinelearning.apple.com/research/ferret-ui-2 , https://arxiv.org/abs/2404.05719 (Ferret-UI), https://arxiv.org/abs/2410.18967 (Ferret-UI 2). Second halves of both HTML papers were model-summarised.

**Ferret-UI v1** [PAPER]: mobile-specific MLLM. "Any-resolution": pick a grid by aspect ratio (1×2 or 2×1), encode each sub-image separately plus the full image. Tasks: referring (OCR, icon recognition, widget classification) and grounding (find text/icon/widget, IoU>0.5), plus advanced reasoning. Data: 250K samples; iPhone (AMP) and Android (RICO). Anyres added ~20 points on iPhone advanced tasks over base. Limitations noted: UI detector is a bottleneck, small icons and text near other text, advanced data mostly taps.
**Ferret-UI 2** [PAPER]: adaptive N-gridding — base cell 336×336, choose (Nw,Nh) minimising aspect-ratio change × relative pixel change with Nw+Nh ≤ N (N=8, ≤16 cells), CLIP ViT-L/14. Five platforms (iPhone 112k, Android 61k, iPad, Web, AppleTV). Averaged over 5 platforms: Ferret-UI 2 Llama3-8B Refer 80.28 / Ground 82.79; GPT-4o Refer 56.47 / Ground 12.14; **GPT-4o + set-of-mark Refer 87.91** (beats Ferret-UI 2 on elementary referring, per the paper's own table).
**Availability/licence:** only Ferret-UI **v1** checkpoints (FerretUI-Gemma2b, FerretUI-Llama8B) are released in `ml-ferret/ferretui`; **no Ferret-UI 2 code or weights found**. Licence: custom Apple research-use-only; dataset CC BY-NC 4.0; Llama/Gemma terms apply. **Not usable in a shipped product** without legal review. [PAPER]

**Transferable** [OPINION]
- *Concept:* resolution matters because phone screenshots downscaled to ~1024 px lose icon detail (Saarthi downsizes to 1024 px, `VisionFallbackHelper.computeDownscaledDimensions`). Cheap analogue: **crop-and-zoom around a candidate region** (e.g. the bottom nav strip, or the quadrant containing OCR hint words) and send that crop, not a global downscale. This is a training-free relative of N-gridding, consistent with ScreenSpot-Pro's finding that visual search lifts grounding from 18.9→48.1% (https://arxiv.org/abs/2504.07981).
- Do not adopt the model. Reuse the **evaluation task taxonomy** (icon recognition, find icon/text/widget, IoU>0.5) to design Saarthi's own benchmark (§20 P0).
- GPT-4o+SoM > specialised grounder on referring is exactly Saarthi's "VLM picks among numbered boxes" design.

---

## 8. Mobilerun Analysis

Sources: https://github.com/droidrun/mobilerun (MIT, ~10.2k stars, 1,537 commits), https://raw.githubusercontent.com/droidrun/mobilerun/HEAD/SKILL.md , https://github.com/droidrun/mobilerun-portal (**AGPL-3.0**), https://docs.mobilerun.ai/framework/features/vision.md . Tracing/architecture docs pages were **not fetched**.

[PAPER/docs] Observation: accessibility tree + screenshot per step when vision is on; tree elements carry overlay indices and bounds in the *same coordinate space as the screenshot*; Portal filters elements under 1% visibility by default; index-based `click` always uses tree bounds; coordinate tools (`click_at`, `click_area`, `long_press_at`) are disabled by default; `--vision-only` drops the tree (for apps without a11y info), optional [0–1000] normalised coordinates. Models: OpenAI, Anthropic, Gemini, xAI, Ollama, DeepSeek, OpenRouter, OpenAI-compatible. Tracing: Arize Phoenix / Langfuse, saved trajectories (file format not stated). Benchmark badge "91.4%" (benchmark unnamed in README). Portal: Android AccessibilityService with a window-manager overlay highlighting clickable/checkable/editable/scrollable/focusable elements; local HTTP :8080, WebSocket :8081, ContentProvider; actions include text input, key events, APK install — i.e. an executor.

[OPINION] Transferable: (1) **index-based references with bounds in screenshot space** — the same convention Saarthi's numbered marks use; (2) **action tools with coordinates disabled by default** — mirrors Saarthi's "no model coordinates" rule; (3) **trajectory + trace export** for debugging — Saarthi has `core/tracing.py` (OTel, PII-allowlisted) and `latency.jsonl` but no *perception* trace; (4) a visible element-overlay debug mode (Portal's overlay) is a good **developer-only** tool for the crawler. Not adopted: manager/executor loop, `click`/`swipe`/`open_app`, APK install, local HTTP/WS control server (all conflict with `check_guide_only.sh` and expand attack surface). **Licence trap:** Portal is AGPL-3.0; MAGA's own research doc already notes this and says to write own code. [CODE] `maga/docs/research/phone-agents.md` §2.4. Saarthi's overlay is independently written (`OverlayManager.kt` uses `TYPE_ACCESSIBILITY_OVERLAY`, which is public Android API).

---

## 9. Additional External Research

All `[PAPER]`; numbers as reported in search snippets, not re-verified.

| Topic | Reference | Use for Saarthi |
|---|---|---|
| GUI grounding benchmark, tiny targets | ScreenSpot-Pro https://arxiv.org/abs/2504.07981 (1,581 items, avg target 0.07% of screen, best 18.9% at release, ScreenSeekeR 48.1%) | motivates crop-then-ask |
| Coordinate-free grounding | GUI-Actor https://arxiv.org/pdf/2506.03143 | supports "choose among candidates" over coordinates |
| Test-time scaling for grounding | GTA1 https://arxiv.org/pdf/2507.05791 | optional (P3) |
| Uncertainty-aware visual search | AutoFocus https://arxiv.org/pdf/2605.02630 | escalation trigger design |
| Coarse-to-fine cropping for off-the-shelf VLMs | GUI-Lens https://arxiv.org/pdf/2608.03270 | same |
| Attention-based grounding | GUI-AIMA https://arxiv.org/pdf/2511.00810 | P3 |
| Mobile foundation GUI agent | MAI-UI https://arxiv.org/pdf/2512.22047 | reference only |
| Adaptive VLM routing | https://arxiv.org/pdf/2603.12823 | routing small→large model on uncertainty |
| Open-weight grounders | Qwen2.5-VL (3B 80.9 / 7B 88.8 ScreenSpot-v2), UI-TARS-7B 91.6, Qwen3-VL-8B ~92 (third-party tables) | if a self-hosted VLM replaces Groq/Qwen for data residency |
| UFO2 desktop hybrid | https://arxiv.org/abs/2504.14603 | §6 |
| Android-specific benchmarks (AitW, AndroidWorld, AndroidControl, Rico, ScreenQA) | `UNVERIFIED` — not retrieved this session | do not quote |
| On-device screen-change detection | not searched; Saarthi already has `ScreenSignature`/`SignatureScorer` | `UNVERIFIED` research gap |
| Confidence calibration for fusion | not searched; standard approach = isotonic/Platt per source on a held-out Saarthi set | `[OPINION]` |

---

## 10. Recommended Single Hybrid Visual Architecture

**Name:** Accessibility-first, evidence-fused, escalate-on-miss perception (AFEF).
`[OPINION]` throughout; inputs are the code facts in §1–4 and the research in §5–9.

### 10.1 Alternatives compared (internally) and why AFEF wins
| Option | Verdict |
|---|---|
| A. Always screenshot + VLM every step | Rejected: cost, latency, privacy (screenshots of banking/chat), contradicts "avoid continuous inference". |
| B. Cloud OmniParser-style parse every screen | Rejected: GPU server, uploads every screen, AGPL trap on the v1 detector. |
| C. On-device VLM only | Rejected for now: no phone-class VLM validated for Tamil/Hindi UI; unmeasured. |
| D. a11y only + better LLM prompts (today) | Rejected as the end state: cannot see node-less targets (§1.3). Keep as Stage 0. |
| E. **AFEF: a11y → OCR → on-device proposals → consented VLM, all fused and re-validated** | **Chosen.** Cheapest stage first, each later stage only on a measured miss; privacy-default is "nothing leaves the phone". |

### 10.2 Stages and activation
| Stage | Runs where | Activates when | Produces |
|---|---|---|---|
| S0 Accessibility observation | phone (`ScreenNormalizer`, `SnapshotBuilder`, `Redactor`) | every screen change (already) | nodes with bounds, text, role, flags, `screenSignature`, `windowId` |
| S1 On-device OCR | phone, new `perception/OcrEngine` (ML Kit Latin+Devanagari bundled; Tamil engine = open question) | step target unresolved by `StepResolver` **or** tree sparse (`isTreeSparse`) **or** blocker suspected; needs a screenshot (API 30+, `takeScreenshot`) | word/line boxes + text |
| S2 On-device region proposals | phone, new `perception/RegionProposer` (small INT8 detector trained on Android screens — **unbuilt, needs data/benchmark**) | still unresolved after S1 and goal expects an icon-like target | candidate boxes (`source=detector`) |
| S3 VLM re-rank | cloud (existing Groq/Qwen path or self-hosted Qwen-VL), **Smart-sight consent only** | still unresolved or ambiguous after S0–S2, screen not sensitive, network up | choice among **numbered candidate boxes** + optional short description |
| S4 Fusion + validation | phone, `perception/EvidenceFuser` | after each stage | ranked `PerceptionCandidate`s + `Resolution` |
| S5 Freshness gate | phone | right before every draw and again on `TYPE_WINDOW_STATE/CONTENT_CHANGED` | pass / re-perceive |
| S6 Render | phone `OverlayManager` | gate pass | spotlight, card, arrow |
| S7 Post-action verify | phone `PostconditionEvaluator` + S0 | after user tap/scroll/back | next step or recovery |

### 10.3 Unified perception record
```
PerceptionCandidate {
  id, screenSignature, frameId, capturedAtMs        // version + freshness
  boundsPx (screen px), boundsNorm
  description                                       // label in app language, never raw PII
  evidence: [ {source: A11Y|OCR|DETECTOR|VLM, nodeId?, text?, score, rawBox} ]
  confidence (calibrated 0..1), ambiguity (margin to runner-up), 
  tappableAncestorId?, redactionClass (PUBLIC|MASKED|SENSITIVE)
  status: RESOLVED | AMBIGUOUS | UNRESOLVED | STALE | REJECTED_SENSITIVE
}
```
Fits existing code: `SelectionResolver.SelectedTarget` (confidence, alternatives, ambiguous) and `RedactedElement` are its ancestors; `TargetGeometryValidator` already guards `showStep`.

### 10.4 Fusion rules
1. Candidates from a11y are seeded first. OCR words are grouped to lines, then matched to a11y nodes by containment/IoU; a match adds `OCR` evidence to the node and can supply text when the node has none.
2. Detector boxes with IoU > 0.10 against any a11y clickable are dropped (UFO2 rule, §6); the rest become `source=detector` candidates, optionally enriched with the nearest OCR text inside/adjacent to the box.
3. Conflict: semantic label from a11y > OCR > detector; geometry from the tappable ancestor's bounds when one exists, else the detector box.
4. NMS across duplicates by IoU and normalised label match.
5. **Calibration:** per-source scores are mapped to hit-rates with a table fitted on a Saarthi benchmark (isotonic/Platt). Until that benchmark exists, thresholds are placeholders and the system must default to "ambiguous → ask/step back". `[OPINION]` Do not invent thresholds; measure.
6. Resolution: RESOLVED if top confidence ≥ τ and margin ≥ δ; AMBIGUOUS otherwise; UNRESOLVED if none.
7. **VLM output never becomes a candidate by itself**: it may only select among candidates already carrying S0–S2 geometry (set-of-marks, as `vision_fallback.py` does now) or request a crop for re-run. A VLM answer with no matching candidate is discarded. Free-form VLM coordinates are rejected. This is the "visual model must not authorise an action" rule, enforced structurally.

### 10.5 Uncertainty handling
AMBIGUOUS → the card shows the 2 nearest options by name ("the one in the bottom bar, labelled ..."), voice asks which; never highlight a guess. UNRESOLVED after S3 or without consent → existing `EscalationLadder` → `HONEST_FAILURE`, plus landmark help ("look at the bottom row of your screen"). SENSITIVE screen → halt per `SensitiveScreenDetector` (no screenshot is taken, §10.7).

### 10.6 Latency and cost control
- S0 always; S1–S3 only on miss. Per-session budget: at most N screenshots/min and K VLM calls/task (config), reusing the Groq token buckets (`llm/groq.py`).
- Cache by `(package, screenSignature, targetKey)` like `LiveAgentCache` (`live_agent.py`) so revisiting a screen costs zero.
- Capture only after `SettleDetector` reports settle. No continuous capture, no frame polling.
- Budgets (targets, **not measured**): S1 < 400 ms on mid-range phone; S2 < 300 ms; S3 round-trip < 3 s. Must be validated on devices; none exist today.

### 10.7 Screenshot privacy design (for anything sent to a cloud vision model)
Consent defaults OFF: `visual_fallback`/`smartSight` is already default `false` and separate from trace consent. [CODE] `docs/PRIVACY.md`, `consent_screen.dart`.
Where redaction runs: **on the phone, before any bytes leave**, in a new `perception/ScreenshotRedactor` replacing the current `blurAndAnnotateForUpload` logic.
What is removed/blurred (new, because §4.6 shows today's blur is insufficient):
1. Do not capture at all on a sensitive screen (`SensitiveScreenDetector`, `FLAG_SECURE` → `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW`) or in payment/bank/remote-access/password packages (`SafetyConfigCache`).
2. **Default-deny blur:** pixelate the *whole frame* except (a) the target-neighbourhood crop and (b) regions of non-text chrome (icons/bars). Use OCR word boxes to pixelate every detected text box not belonging to a short allowlist of UI labels. This closes the WebView/canvas hole (no a11y elements ⇒ OCR still finds text).
3. Blur clickable rows' text too when the row is not the candidate.
4. Send a crop (≤ ~512 px around the candidate region) plus numbered marks and **only redacted** a11y labels, never the full-resolution frame.
5. Strip EXIF/metadata, JPEG only in memory, never written to disk (CircleSession currently writes under `cacheDir`: `CircleSession.kt` imports `File/FileOutputStream` — audit that path), upload over TLS, server discards in `finally`.
6. Show the user an on-screen indicator while a screenshot is processed; log a text-free event (count, bytes) for the History screen.
7. Provider terms: PRIVACY.md should name the actual vision processor (Groq/Qwen now; it says Gemini) and the region. Cross-border flag already listed under DPDP items. [CODE] `docs/PRIVACY.md`.
`[OPINION]` Until (2) is implemented and tested on real WebView screens, keep cloud vision limited to Circle-to-Ask with explicit user action.

### 10.8 Integration with existing components
| Existing | Change |
|---|---|
| `ScreenNormalizer`, `SnapshotBuilder`, `Redactor` | Preserve. Emit `windowId`/`frameId`; stop being the sole evidence source. |
| `StepResolver` | Extend: on `null`, ask the perception coordinator for S1→S3 instead of returning null; consume `PerceptionCandidate`. |
| `EscalationLadder.VISION` rung | Make real: it calls S1–S3 (today it is a placeholder). |
| `PerceptionStrategy` (Circle) | Generalise into the escalation policy shared by guidance and Circle. |
| `SelectionResolver` scoring | Reuse as the a11y-side scorer. |
| `VisionFallbackHelper` | Replace blur/marks logic by `ScreenshotRedactor` + marks over **fused candidates** (including detector boxes). |
| `vision_fallback_node` / `graph.py` | Either delete the dead route or make the phone send `candidates + redacted crop` through a defined event field; validate server answer against candidate ids only. |
| `TargetGeometryValidator` | Keep as the last gate; add freshness check. |
| `PostconditionEvaluator`, `PathVerifier` | Preserve; add OCR-text postconditions for node-less screens (e.g. "text 'Confirm ride' visible"). |
| Guide-only gate | None of S0–S7 uses `performAction`, `dispatchGesture` or `performGlobalAction`; `takeScreenshot` is not in the banned set. Re-run `scripts/check_guide_only.sh` after any change. |

### 10.9 Final diagram
```
               user speaks / types ("Help me book a cab")
                              │
                  Voice (Flutter+Kotlin) ──► Backend intent+plan (LangGraph, Nav KB, recipes)
                              │                        │ step: target label/role/expected postcondition
                              ▼                        ▼
 ┌───────────────────────── Phone (Kotlin, local-first) ─────────────────────────┐
 │ S0 A11y observe ─► Redactor ─► StepResolver ──resolved?──► S5 Freshness ─► S6 Render
 │        │                         │no                          ▲               (scrim, ring,
 │        │ sparse/miss             ▼                            │ revalidate     card, arrow,
 │        └──────────────► Perception Coordinator ──────────────┘                voice)
 │                          S1 OCR ─► S2 region proposals ─► S4 EvidenceFuser (IoU dedup,
 │                                                           calibrate, conflict rules)
 │                          unresolved + Smart-sight ON + not sensitive
 │                                      │ redacted crop + marks over fused candidates
 └──────────────────────────────────────┼─────────────────────────────────────────┘
                                         ▼
                         Cloud VLM (choose among candidate ids)  ──► answer ∈ candidates? else discard
                                         
 user taps ─► S7 re-observe (S0) ─► PostconditionEvaluator ─► next step / Recovery (EscalationLadder)
```
Data flow, in order: intent → plan step → S0 → resolve → (miss) S1/S2 → fuse → (still miss) S3 → fuse → freshness gate → render → user acts → S0 → verify.

---

## 11. Visual Guidance Experience Design

### 11.1 What already exists (do not rebuild) [CODE]
Scrim 45% with clear cut-out (`u8a`), rounded ring, non-touchable callout + small controls window (`u8c`), card placement away from target (`CardPlacement`), off-screen edge arrow and swipe hint (`OverlayManager.drawOffScreenEdgeArrow`, `drawSwipeBackHint`), cursor flight, success tick, controls (Pause/Repeat/Slower/Help/Stop), idle offer at 15 s, repeat cap with landmark wording, dark variant, TalkBack position cues (`u19c`). Window type `TYPE_ACCESSIBILITY_OVERLAY` (touch passes through). Geometry validated at `showStep`.

### 11.2 "Help me book a cab" walk-through mapped to modules
| # | Step | Module | Gap |
|---|---|---|---|
| 1–2 | Understand intent, observe | Flutter voice → `/v1/voice/*` → `intent_node`; `AndroidSnapshotSource` | none |
| 3 | Dim + spotlight | `OverlayManager` | none |
| 4 | Card + synced voice | `StepCardView`, `TtsSpeaker`/`NeuralVoicePlayer` | voice/visual sync not specified; see 11.4 |
| 5 | Arrow if scroll | `ScrollHint` rung, `LiveBoundsTracker` | exists |
| 6 | Wait for user | `SessionCoordinator`, idle policy | exists |
| 7–8 | Reobserve + verify | `SettleDetector`, `PostconditionEvaluator` | node-less screens cannot be verified (needs OCR postcondition) |
| 9 | Next target | `StepResolver` | needs S1–S3 on miss |
| 10 | Complete | success tick only when verified | exists |

### 11.3 Dynamic guidance gaps
- Loading states: `SettleDetector` waits for quiet; for canvas apps (no events) settle must also use a cheap frame-diff on a downscaled capture, taken **only while guidance is active and a step is waiting** (`[OPINION]`).
- Dialogs/popups: `BlockerDetector` (rating, update, PiP, heads-up, permission) exists, a11y-only.
- Unexpected user action: `PathVerifier` + back/escalation exist.
- Re-identification after layout change: `LiveBoundsTracker` for nodes; for detector/OCR candidates, re-find by (text, relative position) with the same fusion on the next frame.

### 11.4 Voice synchronisation [OPINION]
Speak after the ring is drawn (not before), so audio never describes an absent target; if target bounds change during speech, keep speaking but move the ring; if `ScreenSignature` changes mid-utterance, stop TTS (`TtsSpeaker.stop`) and re-guide; `ListeningState` already stops speech while recording [CODE] `2ac9007`. Repeat uses cached clip (zero cost). Language: card/voice language is the user's, OCR/target language is the app's — keep the two separate in `PerceptionCandidate.description`.

### 11.5 Responsibility split
| Layer | Owns |
|---|---|
| Flutter | screens, consent toggles, voice UI, settings, history; **never** pixels or node trees |
| Kotlin AccessibilityService | observation, S0–S2, fusion, freshness, overlays, safety halts, redaction |
| Backend | intent, planning, KB, VLM calls with candidate-id validation, caps, no storage of pixels |
| Perception services | none new server-side beyond the VLM call; avoid a GPU parser service |

User remains in control: no stage performs a tap, scroll or global action.

---

## 12. Complete MAGA Feature Inventory

Scope: `../maga` (496 files). Read at file-header/docstring level plus targeted code reads of `android/.../MagaA11yService.kt`, `server/brain/screen.py`, `server/brain/brain.py` (instruct mode), `server/voice/*`, `docs/architecture.md`, `docs/research/phone-agents.md`, `bench/phone/*`. Large files (`brain.py` 3,952 lines, `context/engine.py` 1,970, `experts/actions.py` 1,106, `web/` Next.js app, media sources, 69+38 audio clips) were **not read line by line**; their rows rest on docstrings and `docs/`. Everything is `[CODE]` under `maga/` unless tagged. MAGA is MIT (copyright Siddartha Aralakuppe Yogesha). `docs/MAGA_INTEGRATION_REPORT.md` and `docs/MAGA_PORT_PLAN.md` (Saarthi) already record the first port (B0–B9); "already ported" below refers to those.

**Class key:** A directly adopt · B adapt and integrate · C conceptually adopt · D already exists · E not recommended.

| # | MAGA feature (path) | What / how | Saarthi equivalent | Better? | Class | Adaptation, complexity, benefit, downside |
|---|---|---|---|---|---|---|
| 1 | **Sarvam realtime STT WebSocket** with server VAD, partials, filler hold (`server/voice/sarvam.py`) | `/speech-to-text-realtime/ws`, saaras:v4, `STT_SILENCE_MS`, `STT_FILLER_HOLD_MS` merge, warm socket | `backend/.../voice/listen.py` re-transcribes the whole buffer every 1.2 s (batch) | **MAGA clearly better** | **B** | Port as `/v1/voice/listen` backend (keep Saarthi mode=codemix, explicit language, drop translate pivot). Medium. Fixes O(n²) provider spend and gives real partials. Risk: provider WS limits (1800 s cap per plan doc). |
| 2 | Filler hold + pre-roll + replay on failover (`sarvam.py`, `common.ends_with_filler`) | elders pause mid-sentence | `StreamingTranscriber.kt` has pre-roll only | MAGA better | B | Add en/hi/ta fillers; small. Benefit: fewer cut-off turns for slow speakers. |
| 3 | `ClauseTTS` clause splitter + per-clause failover + disk cache (`common.py`) | first cut at 6 chars, cache key | `voice/service.py`, `cache.py` already port this (`537250a`) | equal | D | — |
| 4 | `normalize_for_tts` (Hindi numbers, digit-by-digit OTP) (`common.py`) | text normalisation | `voice/text.py` + `IndianLanguageScript.kt` (EN/TA/HI) | Saarthi better (Tamil) | D | — |
| 5 | ElevenLabs provider with v3 tone tags (`eleven.py`) | `tone_for` | `providers.py` `ElevenTts` | equal | D (and see approval issue §14) | — |
| 6 | OpenAI STT fallback (`openai_stt.py`) | local VAD-split, translate | none | n/a | **E** | Violates cost/vendor stance (OpenAI/AWS excluded in `MAGA_PORT_PLAN.md:19`). |
| 7 | AWS Polly last-resort TTS (`aws.py`) | | none | n/a | E | same |
| 8 | Voice lab / bench / lab_score (`voice/lab.py`, `bench.py`, `lab_score.py`) | side-by-side listening + TTFB | `eval/voice_lab/probe.py` (single run per cell) | MAGA more complete | C | Add p50/p95 over ≥20 runs and cost columns; small; benefit: evidence for provider decisions. |
| 9 | Latency log + stage marks (`core/latency.py`, `bench/results/latency_stages.py`) | one JSON line per stage | `core/latency.py`, `scripts/latency_report.py` (ported B3) | equal | D | — |
| 10 | 800 ms cached acknowledgement (`ACK_AFTER_MS`) | | `/v1/voice/ack`, WS ack (B3) | equal | D | — |
| 11 | **Instruct mode "[POINT:n:hint]" (`brain.py` ~3769, `screen.py`)** | model returns a node id; app draws a ring; user taps; a11y events trigger next observation | whole guidance engine | Saarthi better (KB, verify, recover, guide-only) | D | — |
| 12 | **Pointing benchmark on real screens** (`bench/phone/point_test.py`, `pointing/results.json`, `bench/demo/pixel-r*.md`) | 6 prompt formats × 3 models × 19 targets on 2 emulator screens (home, settings); ground truth = nearest clickable ancestor bounds from `uiautomator dump` | none (Saarthi has fixture replays, no pointing accuracy bench) | MAGA method good, **sample tiny** | **B** | Adopt methodology: build a Saarthi grounding benchmark (EN/TA/HI apps, node-less targets). Medium. Findings from MAGA's JSON (computed this audit): numbers across Claude Haiku/Sonnet/Opus with id-lists 18–19/19; **Sonnet `norm` 0/19** (format failure) — pixel/format choice matters; evidence is 2 screens only. |
| 13 | Thin-tree screenshot attach (`MagaA11yService.sendScreen`) | if < 5 labelled clickables on API 34+, attach 1280-px JPEG; secure windows detected by screenshot error | `captureVisionFallbackIfSparse` (discards output), `CircleSession` | MAGA's *wiring* is more complete | **C** | Same trigger idea (thin tree ⇒ image), but Saarthi must route through §10 redaction + consent; MAGA sends unredacted pixels. |
| 14 | Clickable-container merging, windows list, compact node serialisation (`MagaA11yService.dump`) | | `ScreenNormalizer` P-1/P-2/P-3 (ported) | equal | D | — |
| 15 | `PointerView` with arrow, hint text, `moveTo` live tracking (`MagaA11yService.kt:914-1030`) | | `OverlayManager` + `LiveBoundsTracker` | Saarthi better | D | — |
| 16 | `ui_action` tap/type/scroll executor (`act`, `gestureTap`, `performAction`) | drives the phone | banned | n/a | **E** | Violates `scripts/check_guide_only.sh`; Play Accessibility policy (`docs/PLAY_POLICY.md`). |
| 17 | Confirmation gate (`screen.gate`: handover/confirm lists, PAYMENT_PKGS, PIN/OTP regex) | fixed code the model cannot override | `SensitiveScreenDetector`, `safety/policy.py` | partial overlap; MAGA's `CRITICAL` verb regex ("book/pay/delete/uninstall/install…") is a *useful hint source* | **C** | Reuse the idea: when the next target text matches a critical-verb list, speak an explicit "you decide — this will charge/send" warning. Small. Benefit: safer cab/payment guidance. |
| 18 | Ad skipper / YouTube / Uber helpers / PiP dismissal (`Tools.kt`, a11y `skipAds`, `dismissPip`) | app-specific automation | none | n/a | E | app-specific + acting. (PiP detection idea ⇒ already in `BlockerDetector`.) |
| 19 | Guard: fixed rules then fast LLM for borderline (`brain/guard.py`) | scam/emergency on speech/notifications | `ScamGuard.kt`, `prompts/scam_guard.py`, `nodes/safety.py` (B5) | equal for visible text; MAGA also reads notifications | D (notification/SMS listener = E) | — |
| 20 | Guardian notification/SMS listener (`Services.kt`) | | rejected (Play policy) | n/a | E | — |
| 21 | Wake word, always-on mic (`assets/kws/*.onnx`, sherpa-onnx) | | none | n/a | E (for now) | battery, privacy, Play policy (`VOICE_UPGRADE_PLAN.md` already "Leave"). |
| 22 | Context engine: BM25+aliases+e5-small+PPR, local, ~7 ms (`server/context/`) | personal memory | Saarthi has Nav KB (different problem), `MemoryPackStore` | n/a | C | Only the *idea* of an on-device ONNX embedder: Saarthi `integrations/embedder.py` exists. Full engine = E (scope creep, personal memory not needed for guiding). |
| 23 | Experts (health, rides, media) (`server/experts/`) | cards, KB, guardrails | Saarthi declines medical Q&A by design | n/a | E | conflicts with Saarthi's identity (`MAGA_PORT_PLAN.md` OUT). |
| 24 | Family web app, tasks, proactive medicine reminders, Telegram (`web/`, `server/api/{family,tasks,proactive}.py`) | | `/family`, `med_reminders.dart` (B8) | MAGA broader; task *remote approval* of an action is E | D / E | live screen view of the elder's phone and family-approved taps are E. |
| 25 | AgentEye tracing (`core/agenteye.py`, `tools/agenteye_import.py`) | external SaaS NDJSON | `core/tracing.py` OTel, PII-allowlist | n/a | E | external SaaS tracing was excluded by Saarthi plan. Its *event vocabulary* (tool_use, model_call, guard verdict) is a good model for a local perception trace (C). |
| 26 | Keyless mock mode (`api/stubs.py`) | | `llm/stub.py`, `SAARTHI_MOCK=1` (B3) | equal | D | — |
| 27 | `tools/check-keys` (tests every key, shows remaining ElevenLabs characters) | key health + quota | `/v1/health` checks STT chain | MAGA has **quota visibility** | **B** | Add a dev-only script that reports Sarvam/ElevenLabs/Groq remaining quota (where APIs allow) — directly addresses §15 telemetry gap. Small. |
| 28 | `tools/talk.py` terminal chat, `tools/backend`, `setup-android` | dev tooling | `scripts/dev_phone.ps1`, `doctor.*` | equal | D | — |
| 29 | Circuit breaker, warm socket pool, keyterm biasing (`sarvam.py`) | | breaker ported in `stt.py`; keyterms/warm socket not | MAGA better | B (with #1) | keyterms from app labels improves "WhatsApp/PhonePe" recognition; small. |
| 30 | Multi-key rotation ElevenLabs | quota dodge | not ported | n/a | **E** | may breach provider terms (noted in `VOICE_UPGRADE_PLAN.md`). |
| 31 | `bench/` suites (context, experts, e2e, demo/pixel, phone) with committed results | honest, rerunnable | `eval/` suites (multi_app, adversarial, REPORT.md) | MAGA habit of committing raw `*.jsonl` is good | C | Commit raw perception-bench outputs. |
| 32 | Media sources (`media/`, Remotion-like HTML+Node, fonts, vox) | marketing videos | none | n/a | E | not product functionality. |
| 33 | Placeholder photos, persona text ("maa"), Hindi/Kannada strings | | | n/a | E | branding/persona excluded (`THIRD_PARTY_NOTICES.md`). |
| 34 | Docs: `docs/research/*` (phone-agents, voice-lab, brain, clicky) | prior research | partially cited by Saarthi plans | useful | C | `phone-agents.md` §2.4 and §2.3 are the best technical references; cite, don't copy. `clicky.md` is the pointing-format source ("Clicky-style" px). |
| 35 | Unit tests (`server/*/tests`, `voice/test_voice.py` 524 lines) | | `backend/tests/voice/*` | equal | D | — |

**Highest-value MAGA×Saarthi combination.** (1) MAGA's real Sarvam realtime STT + filler hold replacing Saarthi's cumulative re-transcription (fixes cost, latency, cut-offs). (2) MAGA's measured-pointing methodology applied to Saarthi's much harder, multilingual, node-less cases. (3) MAGA's critical-verb confirmation idea as a spoken warning (not a gate that acts). (4) MAGA's quota-visibility tool. Nothing else is needed; do not import the executor, experts, context engine or family-approval loop.

---

## 13. Saarthi vs MAGA Comparison

| Dimension | Saarthi | MAGA | Winner / note |
|---|---|---|---|
| Product | Teaches; user taps (`check_guide_only.sh`) | Companion that acts (tap/type/scroll) on the elder's phone, family approves critical tap | Different. Saarthi's guide-only stance is a deliberate policy advantage. |
| Screen understanding | a11y + normaliser + KB + live agent + escalation ladder + postconditions | a11y dump + optional thin-tree JPEG + instruct loop | Saarthi (verification, recovery, offline) |
| Visual fallback | dead in guidance flow; Circle-to-Ask works | working thin-tree JPEG attach, **unredacted**, strong-model pointing | MAGA is wired; Saarthi is safer in intent but not delivering |
| Overlay UX | scrim, cut-out, arrows, card, controls, TalkBack | pointer ring + arrow + caption + orb | Saarthi |
| STT | Sarvam batch, cumulative pseudo-stream | Sarvam realtime WS, VAD, filler hold | **MAGA** |
| TTS | Sarvam + ElevenLabs, cache, Android fallback | Sarvam/ElevenLabs/Polly, clause failover, 220 ms TTFA (ElevenLabs) | equal (Saarthi ported most) |
| Languages | EN/TA/HI | HI/KN/EN | Saarthi for Tamil |
| Privacy | on-device PII redaction, sensitive-screen halt, consent default OFF | raw text/pixels to LLM; guardian SMS/notification access | Saarthi |
| Cost telemetry | none for voice | `tools/check-keys`, latency log, `bench/results` | MAGA |
| Evaluation honesty | offline fixtures (100% on mocked sets); live probes with caveats | rerunnable raw benches, admits losses (e.g. LoCoMo vs Mem0) | MAGA's habits; both small samples |
| Memory | Nav KB (apps), no personal memory | personal context engine | different problem |
| Observability | OTel (PII-safe), `latency.jsonl` | AgentEye SaaS + latency log | tie; Saarthi avoids external SaaS |

---

## 14. Voice Provider Architecture and Approval Audit

### 14.1 Stack map — what is actually in the code
| Role | Provider | Source file / class | Runtime status | Evidence |
|---|---|---|---|---|
| STT primary | Sarvam `saaras:v4`, `mode=codemix`, explicit language | `backend/app/integrations/voice/stt.py` `SarvamStt` | Active when `SARVAM_API_KEY` set | `core/config.py:44-47` [CODE] |
| STT fallback | ElevenLabs Scribe `scribe_v1` | `stt.py` `ElevenStt` | Active when key set; 3 failures → skipped 60 s | `config.py:48`, `docs/CONFIG.md:22-24` |
| STT chain | `SttChain`, order `sarvam,elevenlabs` | `stt.py:208-243` | Active | [CODE] |
| Live captions | same STT, cumulative re-transcription | `voice/listen.py`, `api/v1/voice.py:204` | Active; not real streaming (§3.2) | [CODE] |
| Groq Whisper STT | — | `groq_stt.py` deleted in `fbaed00` | **Removed** (Groq remains for LLM + vision) | `git show --stat fbaed00` |
| TTS primary | Sarvam `bulbul:v4-flash` | `voice/providers.py` `SarvamTts` | Active | `config.py:25,32-35` |
| TTS fallback | ElevenLabs `eleven_flash_v2_5` (voice `Xb7hH8MSUJpSbSDYk0k2` for all 3 languages) | `providers.py` `ElevenTts` | Active as per-line failover | `config.py:36-42` |
| TTS last resort | Android `TextToSpeech` | `voice/TtsSpeaker.kt`; `NeuralVoicePlayer` falls back if no first audio within 1,200 ms or on error/429 | Active on phone; unverified on device | `NeuralVoicePlayer.kt:24,280` |
| Wispr Flow | — | `VoiceController`, `WisprStreamer`, `/voice/token`, settings removed in `2ac9007`; leftovers: `net/TokenStore.kt` (KDoc "Wispr token cache"), `docs/schemas/VoiceToken.json` default `"wispr"`, `.env` has empty `WISPR_ORG_KEY`, `eval/speech/run_wispr_eval.py` | **Not integrated** | grep |
| Groq as "primary low-cost STT candidate" (brief §5.1) | — | **No longer true in code.** Groq is LLM/vision only | **Brief and code disagree** | `fbaed00` |
| Supported languages | `en`, `ta`, `hi` only (`_short_language` returns None otherwise) | `stt.py:52-62` | | [CODE] |
| Fallback order | STT: Sarvam → ElevenLabs. TTS: Sarvam → ElevenLabs (per line, only before first audio) → Android TTS | `config.py`, `CONFIG.md:16` | | [CODE] |
| Quota exhaustion | App cap → HTTP 429 `rate_limited` (§15.3). Provider quota exhaustion → provider error → next provider; both fail → `SttUnavailableError`/503 | `voice.py` | | [CODE] |
| Latency (measured) | TTS first byte Sarvam ~170–196 ms; ElevenLabs flash 246–451 ms; STT Sarvam 601–708 ms; ElevenLabs scribe_v1 1.5–1.8 s. **n=1 per cell, developer machine** | `docs/evals/VOICE_LAB.md` | indicative only | [CODE] |
| Streaming support | TTS yes (PCM stream). STT: pseudo-streaming only | | | [CODE] |

### 14.2 Who introduced Sarvam and ElevenLabs? [CODE] `git log`
| Change | Commit | Author | Date | Co-author trailer |
|---|---|---|---|---|
| Plan doc `VOICE_UPGRADE_PLAN.md` ("Sarvam + ElevenLabs only; Groq Whisper and Google TTS are removed") | `537250a` | Dakshin10 | 2026-12-09 | none in message of 537250a read; `2ac9007` has `Co-Authored-By: Claude Opus 5.5` |
| Neural TTS Sarvam→ElevenLabs | `537250a` | Dakshin10 | 2026-12-09 | — |
| STT Sarvam→ElevenLabs, Groq STT deleted | `fbaed00` | Dakshin10 | 2026-12-09 | — |
| Wispr removal, caps, PRIVACY update | `2ac9007` | Dakshin10 | 2026-12-09 | Claude Opus 5.5 |
Earlier, Groq STT was introduced in `7220c35` (Dakshin10, 2026-11-30). "Was ElevenLabs reintroduced?" — Saarthi's own earlier plan listed it as rejected; it appears in code for the first time in `537250a`. (MAGA has had it from the start.)

### 14.3 Was either change approved? Are approvals recorded?
**`APPROVAL NOT RECORDED`** for: (a) replacing Groq Whisper with Sarvam as primary STT, (b) adding ElevenLabs as TTS and STT fallback.
Evidence searched: `git log` messages for `537250a`, `fbaed00`, `8e44dcc`, `2ac9007`; `docs/PROGRESS.md` (1,085 lines; no entry for Sarvam, ElevenLabs or "voice upgrade" — grep returned none); `docs/decisions.md` (D1–D11, last is B8; no voice-provider decision; D6 line 82 says "Keep the low-cost Groq stack … with zero paid OpenAI, ElevenLabs, or AWS adoption"); `docs/VOICE_UPGRADE_PLAN.md` (states the choice as given — "v2 change: cloud providers limited to Sarvam and ElevenLabs"; no approver, no date of approval, no quote of an approval). Conflicting standing rules: `docs/MAGA_PORT_PLAN.md:19` ("STT provider swap without approval" is OUT), `:124` ("STT stays untouched pending separate approval"), `docs/MAGA_INTEGRATION_REPORT.md:40` ("Unapproved STT Provider Swap: Rejected"). The brief itself (§5.1) lists Sarvam and ElevenLabs as "intended roles", which suggests the owner knows of them, but **that is not a recorded approval of the primary-STT change**; I do not infer who approved.
The plan doc did not run the A2 STT comparison promised in `MAGA_PORT_PLAN.md:124` against Groq (VOICE_LAB compares only Sarvam vs ElevenLabs; Groq Whisper is absent from the table). [CODE] `docs/evals/VOICE_LAB.md`.

### 14.4 Can an agent silently replace the provider? Does the process honour the rule?
Yes. [CODE] Provider choice is `STT_PROVIDER_ORDER` in settings plus `SttChain` built from env, no CI check; `.github/workflows/*` contains no provider/approval guard; `scripts/check_guide_only.sh` checks only banned Android APIs. The approval rule exists only as prose in `MAGA_PORT_PLAN.md`, a plan that targeted a different branch (`integrate/maga`). The voice commits were made on `voice-upgrade` without a decision-log entry. `[OPINION]` Process did **not** honour it.
Suggested mechanism (P0, not implemented): a `docs/PROVIDER_APPROVALS.md` ledger + a test/CI script that fails when `stt_provider_order` default or the provider set differs from the ledger; commit trailer `Approved-by:` required for changes under `integrations/voice/`.

### 14.5 ElevenLabs audit
- Active? Yes, as **fallback** TTS and STT, only if `ELEVENLABS_API_KEY` is set and the Sarvam call fails before first audio/transcript. [CODE] `providers.py`, `stt.py`.
- Responsibilities: TTS failover (flash v2.5, one voice for all three languages, so voice identity changes on failover); STT failover (scribe_v1).
- Usage frequency / actual cost: **`NOT MEASURED — INSUFFICIENT TELEMETRY`**. The only telemetry in the repo (`logs/latency.jsonl`, 36 lines from 2026-12-07) contains one Groq STT record and 35 turn totals, none from Sarvam/ElevenLabs; the one local DB (`backend/test.db`) has an old schema without `stt_seconds`/`tts_chars`. `UsageVoice` has a `fallbacks` column (`db/models.py`), but I did not verify what increments it; no per-provider counter was found.
- Could Sarvam or native TTS replace it? `[OPINION]` TTS: yes functionally — Sarvam is primary and Android TTS is already the last resort, so ElevenLabs adds only a second neural voice for the rare Sarvam-outage case. STT: ElevenLabs is the only non-Sarvam STT now; removing it leaves no cloud STT fallback (Android `SpeechRecognizer` was deleted). Whether the added vendor, key, DPA and cross-border processor are worth that insurance is the owner's decision; it should be taken with measured fallback rates, which do not exist yet.
- Against the stated low-cost goal: published ElevenLabs Flash price is higher per character than Sarvam's published rates (§15.1), but it is only billed on failover.

### 14.6 Wispr claims vs code (every claim found)
| Where | Claim | Reality in code | Mismatch? |
|---|---|---|---|
| `README.md:9` | "Scaler × Wispr Flow: Build for Bharat" | hackathon name | no |
| `README.md:96,103,246,263,271` | STT is Groq Whisper; speech "goes to Groq Whisper"; `GROQ_STT_MODEL` tip | STT is Sarvam→ElevenLabs; Groq STT code deleted | **YES (stale; also a privacy-disclosure error)** |
| `saarthi-docs/01-architecture.md:34-64,97-99,228,278,288,295` | Wispr is primary STT; audio goes phone → Wispr directly; backend mints Wispr JWT; files `WisprStreamer.kt`, `wispr.py` exist | none of it exists | **YES** |
| `saarthi-docs/02-voice-pipeline-wispr-flow.md` | whole doc: Wispr pipeline | not implemented | **YES** (`VOICE_UPGRADE_PLAN.md:125` planned to update it; not done) |
| `docs/AUDIT.md:13,43,57,60,94,101` | Wispr stack exists but disconnected; token minting 60/day | historical; Wispr code now deleted | stale |
| `docs/schemas/VoiceToken.json:9` | `"provider": "wispr"` default | endpoint removed | stale schema |
| `docs/UI_REBUILD_BASELINE.md:65-86` | "Groq Whisper, not Wispr"; Wispr in KDoc/dead code and `ModelRouter.Route.WisprFlow` | route removed; KDoc remains in `TokenStore.kt` | partly stale |
| `docs/IMPROVEMENT_PLAN.md`, `eval/REPORT.md:115`, `eval/p1_checklist.md:12,13,46`, `eval/report.py:25,451` | Wispr health check / checklist items "Implemented" (`FallbackRecognizer`, `TokenStore` 401 refresh) | removed in `2ac9007` | stale/incorrect "Implemented" |
| `backend/app/web/index.html:120` | footer "ScalerX Wispr hackathon build" | text only | no |
| `mobile/test/listening_view_test.dart:35` | asserts UI shows no "Wispr" | passes by absence | no |
| `docs/PRIVACY.md` | no Wispr statement; Sarvam/ElevenLabs named | matches code | no |
| Hackathon deck | **not found** in repo (`*.pptx`/`*deck*`/`*.pdf` search) | `UNVERIFIED` | cannot compare |
`ElevenLabs/Wispr "planned fallback"`: no code, flag or stub for Wispr remains except the leftovers above. Future integration opportunity (not recommended now by this report): Wispr could slot in as a third `SttProvider` implementing `transcribe(wav, language)` in `stt.py`; it would need a recorded approval first (§14.4).

---

## 15. Voice Cost and Daily Cap Analysis

### 15.1 Published pricing (not actual spend) [PAPER]
| Item | Published | Source |
|---|---|---|
| Sarvam STT | ₹30 per hour of audio (per second billed) | https://docs.sarvam.ai/api/getting-started/pricing |
| Sarvam Bulbul v4-flash TTS | **conflicting**: ₹20 per 10K chars (TTS page) vs ₹1.00 per 1K chars = ₹10 per 10K (newer docs page); v3 ₹30/10K, v2 ₹15/10K | https://sarvam.ai/apis/text-to-speech , https://docs.sarvam.ai/api/getting-started/pricing |
| ElevenLabs Flash/Turbo v2.5 | $0.04 per 1K chars (English page), $0.05 (zh page) | https://elevenlabs.io/pricing/api |
| ElevenLabs Scribe | v3 $0.20/h; v2 Realtime $0.22/h. **`scribe_v1` (the model Saarthi uses) price not found** | https://elevenlabs.io/pricing/api |
| Groq Whisper (previous STT) | `UNVERIFIED` — not searched | — |
Treat these as indicative; vendors change prices and the pages above disagree with each other. Confirm on the live pages before budgeting.

### 15.2 Actual economics requested
| Metric | Value |
|---|---|
| STT cost per hour (actual) | `NOT MEASURED — INSUFFICIENT TELEMETRY` (published: ₹30/h Sarvam) |
| TTS cost per hour (actual) | `NOT MEASURED — INSUFFICIENT TELEMETRY` (TTS is billed per char, not hour; no char telemetry per provider) |
| Cost per voice turn | `NOT MEASURED — INSUFFICIENT TELEMETRY` |
| Cost per completed guidance session | `NOT MEASURED — INSUFFICIENT TELEMETRY` |
| Cost for 100 / 1,000 turns | `NOT MEASURED — INSUFFICIENT TELEMETRY` |
What exists: `UsageVoice.stt_seconds`, `tts_chars` per install per day (`db/models.py:234-235`) — duration/characters **requested**, not provider-billed and not split by provider or cache; `latency.jsonl` stage times without provider billing units.

### 15.3 Daily caps [CODE]
| Cap | Value | Where | Behaviour |
|---|---|---|---|
| App STT per install per day | 1,200 s (20 min) | `config.py:22`, `voice/usage.py:ensure_stt_allowed` | HTTP 429 on `/voice/transcribe`; `/voice/listen` sends `{"type":"error","code":"rate_limited"}` then closes |
| App TTS per install per day | 20,000 characters, cached clips free | `config.py:23`, `usage.py:charge_tts` | 429 → phone falls back to Android TTS |
| STT max upload | 4,000,000 bytes (≈125 s of 16 kHz PCM16) | `config.py:51` | 413 |
| Listen turn max | 30 s | `listen.py:DEFAULT_MAX_SECONDS` | audio dropped after 30 s |
| Provider quotas / rate limits (Sarvam, ElevenLabs) | **unknown**; account tier not in repo; ElevenLabs key is *restricted* (no `models_read`/`voices_read`), per `VOICE_LAB.md` | — | provider 429 treated as provider failure (fallback) |
| User notification | no voice-cap-specific message found in `listening_view.dart` or `chat_screen.dart` (grep for "limit"/"rate_limited" in those voice UIs returned only LLM-status handling) | — | `[OPINION]` user may see a silent failure; `UNVERIFIED-ON-DEVICE` |
Can a guidance session finish at a cap? **Yes for TTS** (Android voice) and for typed input; **STT has no local fallback** since `SpeechRecognizer` was removed, so a user relying on voice is blocked for the rest of the UTC day (day key is UTC, `usage.py:_today_row`). Guidance itself (a11y, overlay) needs no voice.

### 15.4 Cap accounting defect (confirmed from code) [CODE]+[OPINION]
`voice_listen` charges `session.duration_s` once at the end (`voice.py:247-249`). Each partial in `ListenSession._partial` re-sends *all audio so far* as a WAV to the provider (`listen.py:71-79`), one request at a time, every 1.2 s of new audio. So provider-billed audio for a turn of D seconds ≈ 1.2·(1+2+…+⌊D/1.2⌋) s plus a final request when the last partial did not cover everything. By that arithmetic: D=3 s → ~3.6 s billed; D=5 s → ~12 s; D=10 s → ~43 s (≈4×). A fallback to ElevenLabs repeats this per partial. The app cap (20 min) therefore bounds *recorded* seconds, not *billed* seconds, and the real daily ceiling per install may be several times higher than 20 min. `[OPINION]` P0: (a) real streaming STT (MAGA's Sarvam realtime WS, §12 #1) or (b) bill the cap by seconds actually sent to the provider, and (c) log billed-seconds per provider.

---

## 16. Audio Privacy Audit

Pipeline (mic → provider → response) [CODE]: `RECORD_AUDIO` permission (`AndroidManifest.xml:6`) → `VoiceClipRecorder.kt` (16 kHz PCM16, energy endpointing) → `StreamingTranscriber.kt` (OkHttp WS to Saarthi) or WAV POST `/v1/voice/transcribe` → backend `transcribe_wav` → Sarvam, else ElevenLabs → transcript → LangGraph intent (Groq LLM) → response.
| Aspect | Finding | Evidence |
|---|---|---|
| Permission | Requested during onboarding; text: "Listen to your voice (only when you tap the mic)" | `onboarding_screen.dart:127,181-185` |
| Disclosure/consent | In-app wording: "never records audio on our servers" / "processed securely and never stored on our servers". **No in-app text names Sarvam or ElevenLabs or says audio is sent to third-party AI vendors.** Only `docs/PRIVACY.md` names them. No separate audio consent toggle exists. | `onboarding_screen.dart:128,185`; `consent_screen.dart` (no voice text matched) |
| Audio transmission | TLS/WSS to Saarthi, then forwarded to Sarvam (primary) / ElevenLabs (fallback) | `PRIVACY.md` row "Voice audio" |
| Audio retention (Saarthi) | held in memory for the turn; not written (code comments, no `open()` on audio) | `listen.py` docstring, `voice.py` |
| Audio retention (providers) | **unknown**; `VOICE_UPGRADE_PLAN.md` notes ElevenLabs zero-retention is enterprise-only; Sarvam retention terms not checked (`UNVERIFIED`) | `VOICE_UPGRADE_PLAN.md` Phase 5 |
| Transcript transmission | transcript goes to the Groq LLM in intent/plan prompts. **No redaction of the spoken transcript** found (no `Redactor`/`detect_pii` call in `intent.py`, `sessions.py` utterance path; `detect_pii_reason` is used only for divergence reports `sessions.py:629`). Screen redaction (`Redactor.kt`) therefore does **not** protect speech; a user who says a phone number, UPI ID or "my OTP is …" sends it to Groq verbatim. | grep |
| Sensitive spoken info | `ScamGuard` and safety nodes look at visible/shared text and call state; no spoken-OTP filter | `ScamGuard.kt`, `nodes/safety.py` |
| Logs/analytics | structured logs record `chars`, `seconds`, `install_id`, no transcript (`logging.py` docstring; `voice.py` log lines); tracing attribute allowlist excludes `transcript` (`tracing.py:38`). Opt-in trace logs store redacted steps. Install id is logged with voice events. | [CODE] |
| Cloud provider policies | residency: PRIVACY.md claims backend in Mumbai; Sarvam/ElevenLabs/Groq residency not verified; PRIVACY.md itself flags a cross-border/DPDP review as pending | `PRIVACY.md` §3 |
| Consent withdrawal | revoke the OS mic permission, or `DELETE /v1/devices/me[/data]` (deletes install rows and traces). No in-app "stop sending audio to cloud" switch; "Natural voice" off affects **TTS only** (text goes to Sarvam/ElevenLabs when on, nothing when off). Voice input has no on-device alternative (STT removed). | `PRIVACY.md` §2; `ModelRouter.kt` |
| Code vs docs | `PRIVACY.md` is accurate about Sarvam/ElevenLabs; **README (Groq Whisper) and onboarding copy are not**; PRIVACY.md vision row says Gemini, code uses Groq/Qwen | §14.6, §4.6 |
`[OPINION]` Fixes (P0/P1): update README/onboarding text to name voice processors and make the mic consent screen explicit; add a transcript redaction pass (reuse `Redactor` patterns server-side or, better, on device before send of text) for phone/UPI/card/OTP-like tokens; add an in-app switch for "typed input only"; verify Sarvam and ElevenLabs retention/training terms in writing.

---

## 17. Architecture Gap Analysis

| Area | Saarthi today | MAGA contribution | External research | Recommended direction |
|---|---|---|---|---|
| Accessibility | Strong: normaliser, redaction, windows filtering, signatures [CODE] | clickable-merge idea (already ported) | UFO2: UIA first | Preserve; add `frameId`/`windowId` for freshness |
| OCR | none | none (sends raw JPEG to a strong model) | ML Kit v2 (Latin, Devanagari; Tamil not listed) | Add on-device OCR on miss only (§10) |
| Visual detection | none | none | OmniParser v2 (MIT v3 detector + Florence-2), Ferret-UI | Small on-device region proposer trained on Saarthi screens; OmniParser is a design reference, not a dependency |
| UI grounding | numbered marks over existing nodes only | pixel/ID pointing bench (2 screens) | ScreenSpot-Pro, GUI-Actor, AutoFocus | VLM chooses among fused candidate ids; crop-then-ask |
| Evidence fusion | none; `SelectionResolver` scores one selection | none | UFO2 IoU>10% dedup + pseudo-UIA | `EvidenceFuser` + `PerceptionCandidate` (§10.3-10.4) |
| Confidence handling | integer score (`TRUSTED_CONFIDENCE=55`), Circle only; LLM `confidence` field in live agent | none | uncertainty-aware search | calibrated per-source on a Saarthi benchmark; ambiguity → ask |
| Screen understanding | a11y signature/diff, blockers, scroll | PiP/ads heuristics | Mobilerun 1% visibility filter | keep; add frame-diff settle for canvas apps |
| Visual overlays | rich (scrim, ring, arrows, tick) | simple pointer | Portal overlay (AGPL, debug idea) | preserve; add ambiguity UI (two options) |
| Voice | Sarvam/ElevenLabs/Android; pseudo-streaming STT; caps | real realtime STT, filler hold | — | port MAGA realtime STT; fix cap accounting |
| Navigation | Nav KB, recipes, offline pack | none | UFO2 knowledge substrate | preserve (already ahead) |
| Verification | postconditions, `PathVerifier`, settle | — | UFO2 pre-action validation | extend with OCR postconditions + target-still-there precondition |
| Recovery | `EscalationLadder`, blockers, honest failure; `VISION` rung hollow | — | — | implement `VISION` rung via §10 |
| Offline execution | local nav graph, recipes, Android TTS | — | — | preserve; OCR/detector are also offline (S1/S2) |
| Privacy | screen PII redaction; sensitive halt; consent OFF | weaker | — | fix screenshot blur (§4.6), transcript redaction (§16), disclosure text |
| Performance | no device benchmarks for perception or voice | stage latency log | OmniParser 0.6–0.8 s on A100/4090 (server GPU) | build a device benchmark first; budgets in §10.6 |
| Observability | OTel (PII-safe), `latency.jsonl` | AgentEye vocabulary | Mobilerun/UFO2 traces | local redacted perception trace + per-provider billed-unit counters |

**Missing capabilities:** OCR; region proposer; evidence record; fusion; freshness gate; perception benchmark; billed-voice telemetry; provider-approval ledger; transcript redaction.
**Duplicated functionality:** two vision paths (`vision_fallback_node` dead route and `circle-ask`); two "blur+marks" users (`captureVisionFallbackIfSparse` and Circle) of one helper; plan docs and `PROGRESS.md` replicate decisions that `decisions.md` lacks.
**Architectural conflicts:** `decisions.md` D6 ("zero paid ElevenLabs") vs code; `MAGA_PORT_PLAN.md` OUT list vs voice commits; `PRIVACY.md` Gemini vs Groq; `ModelRouter` docstring/route names vs deleted Wispr.
**Unnecessary dependencies (candidate):** the dead guided vision route; `TokenStore.kt`; `VoiceToken.json`; `.env` `WISPR_ORG_KEY`. (Do not delete in this audit.)
**Bottlenecks:** cumulative re-transcription; 3,446-line `SaarthiAccessibilityService`; no on-device inference runtime. **Missing abstractions:** `PerceptionCandidate`, `PerceptionCoordinator`, `ProviderLedger`, `BilledUsage`. **Unreliable integrations:** guided vision (unreachable), Circle-to-Ask on real devices (unverified).

---

## 18. Next-Generation Saarthi Architecture Diagrams

### 18.1 High-level system
```
 Flutter UI (screens, consent, voice UI)
    │ Pigeon bridge (SaarthiHostApi / SaarthiBridge)
 Kotlin AccessibilityService ──── Perception (S0..S5) ──── Overlay (S6) ──── Safety (halts)
    │ REST/WS (BackendClient, SessionStreamClient, Neural/Streaming voice)
 FastAPI + LangGraph ── intent · plan · Nav KB · live agent · verify · recover
    │            └─ LLM gateway (Groq: gpt-oss, Qwen vision)   └─ Voice service (Sarvam→ElevenLabs)
 Postgres/SQLite (installs, usage, KB)   Redis session (30 min TTL)
```
### 18.2 Perception — see §10.9.
### 18.3 Voice
```
 mic ─► VoiceClipRecorder(AEC/NS) ─► [WS realtime STT: Sarvam, VAD, fillers, partials]
                    │ fallback (WS fail) ─► WAV POST /transcribe ─► Sarvam ─► ElevenLabs
 transcript ─► (redact PII tokens) ─► intent ─► plan ─► step text
 step text ─► TTS cache hit? ─► PCM stream (Sarvam; per-line ElevenLabs failover) ─► AudioTrack
                    └─ cap/timeout/offline ─► Android TTS
 counters: billed_stt_seconds{provider}, tts_chars{provider,cached}, fallback_count  (per install/day, UTC→IST)
```
### 18.4 Flutter / Kotlin / backend communication
Flutter ⇄ Kotlin: Pigeon host API only for commands/settings/events (no pixels, no node trees). Kotlin ⇄ backend: REST for events, WS `/v1/sessions/{id}/stream` (snapshot/diff, directive), `/v1/voice/*`; image bytes only inside a consented `circle-ask`/`perception` call as a redacted crop. Backend never calls back into the phone except via directives.
### 18.5 Perception → guidance flow: §10.9. 18.6 Confidence/uncertainty: §10.4–10.5.
### 18.7 Screen transition and re-perception
Trigger: `TYPE_WINDOW_STATE_CHANGED` or `ScreenSignature` change (`SignatureScorer`) → debounce (`EventDebouncer`) → `SettleDetector` → S0. Re-run S1/S2 **only** for the current unresolved step; never on every event. Candidate cache keyed `(package, signature, targetKey)`. Scroll events: `LiveBoundsTracker` updates node bounds; OCR/detector candidates are dropped and re-found after scroll settles.
### 18.8 Verification and recovery
User acts → S0 → `PostconditionEvaluator` (a11y labels/state **or** OCR text) → success tick / next step; mismatch → `PathVerifier` → back-cue or `EscalationLadder` (RESETTLE → SCROLL_HINT → OVERFLOW_MENU → REPLAN → VISION(S1–S3) → HONEST_FAILURE).
### 18.9 Local vs cloud
| Local | Cloud |
|---|---|
| a11y, redaction, resolve, fusion, freshness, OCR, region proposer, overlays, safety halts, offline recipes, Android TTS, history | intent/plan LLM, VLM re-rank (consent), STT/TTS providers, KB sync |
### 18.10 Privacy and security boundaries
Boundary 1 (phone → backend): only redacted snapshot/diff, redacted crops (consented), transcript (to be redacted). Boundary 2 (backend → providers): audio (STT), guidance text (TTS), prompt+redacted UI (Groq). Sensitive screens: zero content crosses. Keys only on the backend; APK holds none (`docs/CONFIG.md`). New code must keep `check_secrets.sh` and `check_guide_only.sh` green.

### 18.11 Component table
| Component | Existing | Proposed responsibility | Integration point | Action | Why |
|---|---|---|---|---|---|
| `SaarthiAccessibilityService` | 3,446-line orchestrator | delegate perception to `PerceptionCoordinator` | `StepResolver` null path, `EscalationLadder.VISION` | extend, and extract (no rewrite) | testability; avoids growing the god-class |
| `ScreenNormalizer`/`Redactor` | S0 | unchanged | | preserve | proven, tested |
| `StepResolver` | a11y match | consume `PerceptionCandidate` | | extend | one resolver for all evidence |
| `PerceptionCoordinator`, `OcrEngine`, `RegionProposer`, `EvidenceFuser`, `ScreenshotRedactor` | — | new | `ai/` or `perception/` | add | §10 |
| `VisionFallbackHelper` | blur+marks | replaced by `ScreenshotRedactor` | | redesign | current blur unsafe (§4.6) |
| `vision_fallback_node` | dead route | validate VLM output ∈ candidate ids | `graph.py` | redesign or delete | one vision path |
| `PerceptionStrategy` | Circle tier decision | shared policy | | extend | reuse |
| `OverlayManager` | rich | add ambiguity two-option mode | | extend | UX for uncertainty |
| `PostconditionEvaluator` | a11y only | add OCR-text postcondition | | extend | verify node-less screens |
| `ListenSession` | cumulative re-transcribe | replaced by realtime STT client | `/v1/voice/listen` | redesign | cost/latency |
| `usage.py` | requested-seconds cap | billed-unit counters per provider | | extend | accurate caps/cost |
| `BackendClient`/Pigeon | | new field for candidate-crop call | | extend | |

---

## 19. Security, Privacy, Performance and Reliability Assessment

**Security.** Guide-only gate green [CODE]. Positives: keys backend-only, secret scan covers Sarvam/ElevenLabs keys (`2ac9007`), WS auth, PII-safe tracing. Risks: (1) any new ML runtime (ONNX/TFLite) adds native supply chain — pin and hash models; (2) OmniParser HF card advertises `trust_remote_code=True` — never load that way in production; (3) screenshots are a new exfil channel — redaction + consent + indicator; (4) VLM prompt injection from on-screen text: reuse `wrap_untrusted_ui_block`/`UNTRUSTED_DATA_RULE` (`prompts/sanitization.py`) and keep the "answer must be a candidate id" rule; (5) AGPL components (Portal, OmniParser `icon_detect` v1, Ultralytics) must not enter the APK or backend.
**Privacy.** See §4.6, §16. Defaults are right (consent OFF); disclosure and redaction are not yet adequate for cloud vision or spoken PII.
**Performance.** No on-device benchmark for current or proposed work. Known: STT/TTS latencies from `VOICE_LAB.md` (n=1). Memory/battery of OCR and detector: **NOT MEASURED**. `takeScreenshot` requires API 30+; app `minSdk=26`, so S1–S3 are unavailable on API 26–29 devices (graceful fallback to ladder). [CODE] `build.gradle`, `canTakeScreenshot` in service config.
**Reliability.** All behavioural UI items DONE-UNVERIFIED (D-01..D-38). Ladder tolerant of missing vision. Add: per-stage timeouts, circuit breakers for VLM (reuse Groq buckets), screenshot race guards (reuse `CircleSession.generation`).

---

## 20. P0–P3 Implementation Roadmap

Sequence is numbered per tier. "Origin": G = Saarthi gap, M = MAGA, R = external research. Complexity S/M/L.

### P0 — Critical
| # | Feature | Origin | User benefit | Cx | Depends | Modules | Risks | Acceptance criteria |
|---|---|---|---|---|---|---|---|---|
| 1 | Provider-approval ledger + CI guard | G | owner control over STT/TTS vendors | S | none | `docs/PROVIDER_APPROVALS.md`, `scripts/` | process friction | CI fails if default provider order/set differs from ledger; ledger contains explicit owner decision for Sarvam/ElevenLabs (or reversal) |
| 2 | Billed-unit voice telemetry + fix STT cap accounting | G+M(#27) | real cost visibility; cap works | M | 1 | `voice/usage.py`, `listen.py`, `stt.py`, `db/models.py`+migration | schema migration | per-provider `billed_stt_seconds`, `tts_chars`, `fallback_count` logged; cap counts billed seconds; a 10 s test turn shows measured provider seconds |
| 3 | Real streaming STT (Sarvam realtime WS, VAD, filler hold) | M | live captions, lower cost, fewer cut-offs | M | 1,2 | `voice/listen.py`→new `sarvam_realtime.py`, `StreamingTranscriber.kt` | provider WS limits | billed seconds ≈ audio seconds (±10%); first partial < 1 s on lab network; fallback to batch works |
| 4 | Perception benchmark on real devices (node-less targets, EN/TA/HI, 10+ apps) | R+M(#12) | evidence for every later choice | M | devices | `eval/perception/`, `tools/app_crawler` | labelling effort | ≥ 300 labelled targets; report a11y-miss rate, per-source hit-rate, latency per stage; raw JSONL committed |
| 5 | `PerceptionCandidate` + `EvidenceFuser` + freshness gate (no ML yet) | R(UFO2) | safe base for all stages | M | 4 | `perception/`, `StepResolver`, `TargetGeometryValidator` | refactor of resolver | unit tests: dedup, conflict, ambiguity, stale; no regression in existing replay suite |
| 6 | Screenshot redactor (default-deny, OCR-driven) + consent surface + indicator | G | safe cloud vision | M | 5, OCR | new `ScreenshotRedactor`, `VisionFallbackHelper` | OCR misses text | pen-test set of WebView/chat screens: 0 legible phone/name/UPI strings in the uploaded crop; consent default OFF |
| 7 | Correct user-facing privacy text (README, onboarding, PRIVACY.md Gemini row) + transcript PII redaction | G | honest consent | S | 1 | docs, `onboarding_screen.dart`, backend `intent` | copy review | text names Sarvam/ElevenLabs/Groq; test: spoken "my OTP is 123456" reaches LLM masked |
| 8 | On-device OCR (S1) behind `OcrEngine` | R | resolves text-labelled, a11y-empty targets | M | 4,5 | `perception/OcrEngine` (ML Kit Latin+Devanagari) | Tamil gap; APK size ~4 MB/script | on benchmark: resolves ≥ X% of a11y-miss text targets (X set after #4); p95 latency budget from §10.6 met on target phone |

### P1 — High value
| # | Feature | Origin | Benefit | Cx | Depends | Modules | Risks | Acceptance |
|---|---|---|---|---|---|---|---|---|
| 1 | Make `EscalationLadder.VISION` real (S1→S3) and delete/redirect the dead backend route | G | uses existing UX path | M | P0-5,6,8 | `EscalationLadder`, `graph.py`, `vision_fallback.py` | two vision paths drift | only one vision route remains; answers outside candidate ids are discarded (test) |
| 2 | VLM re-rank over fused candidates + crop-then-ask | R | handles icon-only targets with consent | M | P1-1 | `ModelRouter`, backend `circle_ask`/new endpoint | cost | on benchmark, VLM stage improves resolved-rate; ≤ K calls/task |
| 3 | OCR postconditions + target-still-there precondition | R | verification on node-less apps | S | P0-8 | `PostconditionEvaluator` | | benchmark replay shows verified transitions on canvas apps |
| 4 | Ambiguity UI (two named options) + spoken disambiguation | G | trust | S | P0-5 | `OverlayManager`, `GuidedStrings` | | ambiguous fixtures show two options, never a guess |
| 5 | Critical-verb spoken warning ("you decide: this will charge") | M(#17) | safe cab/payment steps | S | none | `StepResolver`/`GuidedStrings` | false positives | fixtures: book/pay/delete steps carry warning in EN/TA/HI |
| 6 | Quota-check dev script | M(#27) | budget awareness | S | P0-2 | `scripts/` | API limits | prints remaining Sarvam/ElevenLabs quota where APIs allow |
| 7 | Perception trace (redacted, local) + debug overlay | R(UFO2, Mobilerun) | debugging | M | P0-5 | `debug/SnapshotRecorder` | PII | trace passes `assert_trace_pii_free` |
| 8 | Extract perception out of `SaarthiAccessibilityService` | G | maintainability | M | P0-5 | | regressions | service shrinks; replay tests green |

### P2 — Enhancements
1. Tamil OCR (second engine) if benchmark shows need. R. M.
2. On-device region proposer (S2): small INT8 detector trained on Saarthi crawl screens; OmniParser v3 detector used only as teacher/reference (MIT) — only if benchmark shows icon-only misses after OCR. R. L.
3. Frame-diff settle for canvas apps. G. S.
4. Voice keyterm biasing from app labels. M(#29). S.
5. Voice lab with ≥20 runs and cost columns. M(#8). S.
6. Per-language ElevenLabs voices / single consistent failover voice decision (after #P0-1). G. S.
7. UTC→IST day boundary for caps. G. S.

### P3 — Experimental
Self-hosted Qwen-VL for data residency; test-time zoom/search (ScreenSeekeR/AutoFocus ideas); on-device small VLM when validated for Indic UI; Wispr as third STT *after* a recorded approval; learned calibration per app.

### Explicitly NOT to implement
Any `performAction`/`dispatchGesture`/`performGlobalAction` use (fails the gate); MAGA `ui_action` executor; Mobilerun manager/executor loop, local HTTP/WS control server, APK install; UFO2 speculative multi-action *execution*; always-on or continuous screenshot/VLM; Ferret-UI weights (research-only licence); OmniParser AGPL `icon_detect`; Portal/Ultralytics (AGPL) code; MAGA experts, context engine, family-approved remote taps, notification/SMS listener, wake word (for now), OpenAI/AWS fallbacks, multi-key rotation; restoring Wispr this iteration; free-form VLM coordinates.

---

## 21. Features Not Recommended — see end of §20 and §12 (class E rows).

---

## 22. Final Engineering Recommendations

1. **Decide and record voice providers first** (P0-1), then fix measurement (P0-2) before any cost claim or budget. Today there is no number to defend.
2. **Adopt AFEF (§10) as the single perception direction**, building bottom-up: benchmark → evidence record/fusion/freshness → OCR → consented VLM over candidates → optional on-device proposer only if data demand it.
3. **Do not ship cloud vision on arbitrary screens** until the default-deny redactor passes a pen-test; keep it limited to explicit Circle-to-Ask meanwhile.
4. **Keep the guide-first contract as the design principle:** every stage proposes; only fresh, validated, user-visible evidence is ever drawn; the user acts.
5. **Reuse, do not rewrite:** the overlay, ladder, postconditions, KB, safety layers are ahead of MAGA and of most of the research systems surveyed (which are executors).
6. **Fix documents that mislead users or reviewers** (README STT, onboarding wording, saarthi-docs Wispr, decisions D6 vs reality, PRIVACY vision row) in the same change as P0-7.
7. **Open questions for the owner:** (a) is Groq→Sarvam primary-STT change approved, and by whom, on what date? (b) is ElevenLabs wanted as fallback given cost/DPA? (c) which devices/Android versions are the target (API 30+ screenshot constraint)? (d) is Tamil OCR required? (e) acceptable cloud region/processors for screenshots?

Limits of this audit: no devices, no test suites run, no provider accounts or billing, no clone or execution of external repos; external numbers come from search snippets and page fetches, several via model-summarised page tails; MAGA's biggest files were not read line by line; Android benchmark papers and Groq pricing were not retrieved; the hackathon deck was not found.

---

## 23. Research References and Repository Links

- OmniParser: https://github.com/microsoft/OmniParser · https://huggingface.co/microsoft/OmniParser-v2.0 · https://www.microsoft.com/en-us/research/articles/omniparser-v2-turning-any-llm-into-a-computer-use-agent/
- UFO / UFO2: https://github.com/microsoft/UFO · https://arxiv.org/abs/2504.14603 (v1 paper 2402.07939 not read)
- Ferret-UI: https://github.com/apple-aiml-research/ml-ferret · https://arxiv.org/abs/2404.05719 · Ferret-UI 2: https://arxiv.org/abs/2410.18967 · https://machinelearning.apple.com/research/ferret-ui-2
- Mobilerun: https://github.com/droidrun/mobilerun · https://github.com/droidrun/mobilerun-portal (AGPL-3.0) · https://docs.mobilerun.ai/framework/features/vision.md
- ScreenSpot-Pro: https://arxiv.org/abs/2504.07981 · GUI-Actor https://arxiv.org/pdf/2506.03143 · GTA1 https://arxiv.org/pdf/2507.05791 · GUI-AIMA https://arxiv.org/pdf/2511.00810 · MAI-UI https://arxiv.org/pdf/2512.22047 · AutoFocus https://arxiv.org/pdf/2605.02630 · GUI-Lens https://arxiv.org/pdf/2608.03270 · Adaptive VLM routing https://arxiv.org/pdf/2603.12823
- ML Kit text recognition v2: https://developers.google.com/ml-kit/vision/text-recognition/v2
- Pricing: https://docs.sarvam.ai/api/getting-started/pricing · https://sarvam.ai/apis/text-to-speech · https://elevenlabs.io/pricing/api
- Maga (MIT): https://github.com/SiddarthAA/maga (local copy `../maga`)
- Internal evidence: `scripts/check_guide_only.sh`, `docs/MAGA_PORT_PLAN.md`, `docs/MAGA_INTEGRATION_REPORT.md`, `docs/VOICE_UPGRADE_PLAN.md`, `docs/evals/VOICE_LAB.md`, `docs/PRIVACY.md`, `docs/decisions.md`, `docs/DEVICE_CHECKS.md`, commits `537250a`, `fbaed00`, `8e44dcc`, `2ac9007`, `7220c35`.
