# Perception evaluation (visual intelligence Phase 5)

Tooling to measure Saarthi's local perception (accessibility + visual regions + future OCR) on labelled screens.
It produces numbers only from data you supply. **Nothing in this folder is an accuracy claim.**

| Path | What |
|---|---|
| `manifest.schema.json` | Manifest format (documentation). |
| `validate_manifest.py` | Enforcing validator, stdlib only. Also checks the privacy path rules. |
| `synthetic/manifest.json` | Two SYNTHETIC items drawn in code. They prove the harness runs; they are not evidence. |
| `mobile/android/app/src/test/kotlin/ai/saarthi/perception/eval/` | `PerceptionMetrics` (pure metrics) and `PerceptionEvalTest` (the harness). |

## 1. Protocol for genuine screenshots

1. **Consent.** Capture only on a phone you own, signed in to **test accounts**. Anyone whose data could appear must have agreed.
2. **Exclusions.** Never capture: banking, UPI and payment screens, password, PIN and OTP screens, chats and contact lists with real people, ID documents, health records, account-recovery screens, anything showing a real phone number, address or email. Secure windows cannot be captured anyway.
3. **Storage outside Git.** Keep images and the manifest in a private folder **outside this repository**, for example `D:\saarthi-eval-private\perception\`. The validator refuses a GENUINE image path inside the repository, and refuses a manifest with GENUINE items stored inside it. `.gitignore` is not relied on.
4. **Format.** Lossless `.png`, full resolution, one file per screen. Do not crop or rescale before labelling.
5. **Labelling.** Write one manifest item per screen: every interactive control with its box, kind and whether the accessibility tree exposes a node for it; text lines with box and script (for OCR CER/WER later); the target a guidance step would ask for, or `control_id: null` when the right answer is to abstain.
6. **Review.** A second person (or the owner on a later day) checks every item, confirms no excluded content is visible, and fills `review` (`reviewer`, `date` as `YYYY-MM-DD`, `consent_note`, `excluded_content_checked: true`).
7. **Deletion.** Delete images that fail review. Delete the whole private folder when the evaluation is retired.

Coverage to aim for: Tamil, Hindi, English, mixed TA–EN and HI–EN, small text, icon-only, custom-drawn, dialogs, forms, dense settings, node-less controls.

## 2. Validate

```powershell
python eval/perception/validate_manifest.py D:\saarthi-eval-private\perception\manifest.json --check-files
```

Exit 0 = valid, 1 = invalid, 2 = cannot read. Output names item ids and rules only, never label text.

## 3. Run the harness

```powershell
$env:SAARTHI_PERCEPTION_EVAL_DIR = "D:\saarthi-eval-private\perception"
cd mobile/android; .\gradlew.bat :app:testDebugUnitTest --tests "ai.saarthi.perception.eval.PerceptionEvalTest"
```

The harness reads `manifest.json` from that folder, runs the detector on each image on the JVM, and writes `metrics.json` **into the same private folder**. It refuses a dataset folder inside the repository. Without the variable the genuine-data test is skipped; the synthetic test always runs.

What `metrics.json` holds now: region precision and recall at IoU ≥ 0.5 (overall, per kind, and split by accessibility node present or absent), per-item counts, and JVM detector time. JVM time is **not** phone latency. OCR CER/WER and grounding figures need an OCR engine and accessibility snapshots; they are reported as `NOT MEASURED` until then.

## 4. Reporting rules

- Keep results separate by origin: automated, emulator, synthetic, genuine screenshots, physical device.
- Every figure carries its dataset size and limitations.
- No accuracy figure comes from synthetic items.
- Tamil and Hindi figures are reported only after genuine labelled data exists for them.
- Copy figures into `docs/evals/PERCEPTION_EVAL.md` by hand; `metrics.json` stays in the private folder.
