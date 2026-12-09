# Perception evaluation (visual intelligence Phase 5)

Tooling to measure Saarthi's local perception (accessibility + visual regions + future OCR) on labelled screens.
It produces numbers only from data you supply. **Nothing in this folder is an accuracy claim.**

| Path | What |
|---|---|
| `manifest.schema.json` | Manifest format (documentation). |
| `validate_manifest.py` | Enforcing validator, stdlib only. Also checks the privacy path rules. |
| `synthetic/manifest.json` | Two SYNTHETIC items drawn in code. They prove the harness runs; they are not evidence. |
| `mobile/android/app/src/test/kotlin/ai/saarthi/perception/eval/` | `PerceptionMetrics` (pure metrics) and `PerceptionEvalTest` (the harness). |
| `mobile/android/app/src/debug/kotlin/ai/saarthi/debug/PerceptionCaptureRecorder.kt` | 5c: debug-only capture tool and stage timings (absent from release builds). |
| `prelabel_omniparser.py` | 5e: optional offline OmniParser v3 pre-labelling on a developer machine. Never shipped. |

## 1. Protocol for genuine screenshots

1. **Consent.** Capture only on a phone you own, signed in to **test accounts**. Anyone whose data could appear must have agreed.
2. **Exclusions.** Never capture: banking, UPI and payment screens, password, PIN and OTP screens, chats and contact lists with real people, ID documents, health records, account-recovery screens, anything showing a real phone number, address or email. Secure windows cannot be captured anyway.
3. **Storage outside Git.** Keep images and the manifest in a private folder **outside this repository**, for example `D:\saarthi-eval-private\perception\`. The validator refuses a GENUINE image path inside the repository, and refuses a manifest with GENUINE items stored inside it. `.gitignore` is not relied on.
4. **Format.** Lossless `.png`, full resolution, one file per screen. Do not crop or rescale before labelling.
5. **Labelling.** Write one manifest item per screen: every interactive control with its box, kind and whether the accessibility tree exposes a node for it; text lines with box and script (for OCR CER/WER later); the target a guidance step would ask for, or `control_id: null` when the right answer is to abstain.
6. **Review.** A second person (or the owner on a later day) checks every item, confirms no excluded content is visible, and fills `review` (`reviewer`, `date` as `YYYY-MM-DD`, `consent_note`, `excluded_content_checked: true`).
7. **Deletion.** Delete images that fail review. Delete the whole private folder when the evaluation is retired.

Coverage to aim for: Tamil, Hindi, English, mixed TA–EN and HI–EN, small text, icon-only, custom-drawn, dialogs, forms, dense settings, node-less controls.

## 2. Capture on the phone (debug build only, 5c)

Install a **debug** build, enable the Saarthi accessibility service, open the screen to capture, then:

```powershell
adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_CAPTURE --es name settings_home_01
adb logcat -s SaarthiPerceptionEval
```

The capture uses the production path: on Android 14+ the app window only; on Android 11–13 the overlay-free route (Saarthi overlays made transparent, verified, restored). It refuses sensitive screens (Redactor), secure windows and a busy capture, and logs the reason. Files land in app-private storage, `files/perception_eval/`:

| File | Content |
|---|---|
| `<name>.png` | Lossless screenshot. **Genuine pixels**: follow the protocol above. |
| `<name>.snapshot.json` | Accessibility snapshot, every text and description passed through `Redactor`; capture route and timings. |
| `<name>.item.json` | Draft manifest item: clickable accessibility nodes as `OTHER` controls. No languages, target or review, so the validator rejects it until labelled. On the Android 14+ window route boxes are window-relative; check them. |

Stage timings (numbers only) for every guidance VISION-rung run:

```powershell
adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_TIMINGS_ON
# ... run guidance ...
adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_TIMINGS_OFF
```

Each line of `files/perception_eval/timings.jsonl` holds `route`, `capture_ms`, `transparent_ms` (overlay-free route only), `pixel_copy_ms`, `ocr_ms`, `detector_ms`, `fusion_ms`, `resolve_ms`, `total_ms`, `reused_frame`, `sdk`. Release builds have no sink and record nothing.

Pull, then clear the phone (`cmd /c` keeps the bytes intact; PowerShell redirection can corrupt binary output):

```powershell
cmd /c "adb exec-out run-as ai.saarthi tar -c files/perception_eval > D:\saarthi-eval-private\perception\capture.tar"
adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_CLEAR
```

Extract outside the repository. Label each `.item.json` (kinds, node-less controls, text lines, languages, target, review) and collect the items into `manifest.json`.

## 3. Optional pre-labelling (5e, developer machine only)

`prelabel_omniparser.py` adds OmniParser v3 detector boxes for controls the draft does not have yet, so labelling is faster. It writes `<name>.prelabel.json` next to each draft. Rules it enforces: only the MIT-licensed `icon_detect_v3` weights (the AGPL v1 detector is refused), local weights only (no download, no `trust_remote_code`), dataset folder outside the repository, and any `review` block removed. Every proposal is unreviewed (`prelabel` field) until a person checks it.

```powershell
pip install torch pillow numpy   # developer machine only; not a project dependency
python eval/perception/prelabel_omniparser.py D:\saarthi-eval-private\perception --weights D:\models\OmniParser-v2.0\icon_detect_v3\model.pt
```

The model input/output handling follows the model card and is **not verified** against the real weights: run it on one image and inspect the boxes first.

## 4. Validate

```powershell
python eval/perception/validate_manifest.py D:\saarthi-eval-private\perception\manifest.json --check-files
```

Exit 0 = valid, 1 = invalid, 2 = cannot read. Output names item ids and rules only, never label text.

## 5. Run the harness

```powershell
$env:SAARTHI_PERCEPTION_EVAL_DIR = "D:\saarthi-eval-private\perception"
cd mobile/android; .\gradlew.bat :app:testDebugUnitTest --tests "ai.saarthi.perception.eval.PerceptionEvalTest"
```

The harness reads `manifest.json` from that folder, runs the detector on each image on the JVM, and writes `metrics.json` **into the same private folder**. It refuses a dataset folder inside the repository. Without the variable the genuine-data test is skipped; the synthetic test always runs.

What `metrics.json` holds now: region precision and recall at IoU ≥ 0.5 (overall, per kind, and split by accessibility node present or absent), per-item counts, JVM detector time, per-script OCR CER/WER (`text_lines`) + `ocr_ms_jvm` when an `OcrEngine` is supplied, and end-to-end `PerceptionCoordinator` grounding outcomes when an item references a redacted 5c `snapshot` (`.snapshot.json`). JVM time is **not** phone latency. Without an OCR engine or `.snapshot.json` files, those fields stay reported as `NOT MEASURED`.

For read-only on-device metrics (`meminfo`, `batterystats`, `gfxinfo`, and 5c `timings.jsonl`), run `tools/device/measure.ps1 -OutDir <private-dir-outside-repo>`.

## 6. Reporting rules

- Keep results separate by origin: automated, emulator, synthetic, genuine screenshots, physical device.
- Every figure carries its dataset size and limitations.
- No accuracy figure comes from synthetic items.
- Tamil and Hindi figures are reported only after genuine labelled data exists for them.
- Copy figures into `docs/evals/PERCEPTION_EVAL.md` by hand; `metrics.json` stays in the private folder.
