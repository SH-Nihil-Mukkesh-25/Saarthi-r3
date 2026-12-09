# Learned UI Detector Tooling (Developer Machine Only — Never Shipped)

- **Selected model family:** PP-PicoDet (`PaddlePaddle/PaddleDetection`, `Apache-2.0`).
- **Strictly excluded (AGPL):** Ultralytics YOLO (`yolov5`, `yolov8`, `yolo11`) and OmniParser `icon_detect` v1 / v2.
- **Canonical 7 classes (order matches `PicoDetPostProcessor.CLASSES`):**
  `BUTTON`, `ICON_BUTTON`, `TEXT_FIELD`, `CHECKBOX`, `TAB`, `MENU`, `OTHER`.
- **Training data:** `android_control` (Apache-2.0), `aitw` (Apache-2.0), `rico` (CC-BY-4.0 attribution required), and owner's consented private set (outside Git).
- **Default on-device state:** `PerceptionFeatureFlags.learnedDetectorEnabled = false`. Only enable when `PerceptionEval.compareProposers(...)` proves higher held-out recall and zero increase in false-highlight rate.
