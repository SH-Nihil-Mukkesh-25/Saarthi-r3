# Saarthi On-Device OCR & Visual Detector — Licence & Provenance Review

Date: 2026-12-09
Scope: PP-OCRv5 mobile OCR (Option C, NCNN CPU-only), AndroidX WorkManager, and feature-flagged PP-PicoDet learned UI detector.
Status: Every licence below was verified directly against the upstream repository licence file or release archive metadata before integration.

---

## 1. Inference Runtime (Bundled in APK)

### 1.1 Tencent NCNN (`20261020`, CPU-only Android static prebuilt)
- **Artifact:** `ncnn-20261020-android.zip` (CPU-only, Vulkan disabled; static libraries per ABI: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`)
- **Upstream URL:** `https://github.com/Tencent/ncnn/releases/download/20261020/ncnn-20261020-android.zip`
- **Archive Size / SHA-256:** `27,662,022` bytes / `62a9edb493ceb42a5c9cbf2d3a79b3f44bff06c625134ffb64d183dcc42c25fc`
- **Located Licence Text:** `https://raw.githubusercontent.com/Tencent/ncnn/20261020/LICENSE.txt` (`6,415` bytes)
- **Primary Licence:** **BSD-3-Clause** (Copyright (C) 2017 Tencent. All rights reserved.)
- **Embedded Third-Party Notices in `LICENSE.txt`:**
  1. `neon_mathfun.h` (Copyright (C) 2011 Julien Pommier), `sse_mathfun.h` (Copyright (C) 2007 Julien Pommier), `avx_mathfun.h` (Copyright (C) 2012 Giovanni Garberoglio) — **zlib License**.
  2. `squeezenet 1.1` (Copyright (c) 2016 Forrest N. Iandola et al.), `caffe.proto` (Copyright (c) 2014-2017 The Regents of the University of California / contributors) — **BSD-2-Clause**.
  3. `android.toolchain.cmake` (Copyright (c) 2010-2014 Ethan Rublee, Andrey Kamaev) — **BSD-3-Clause**.
- **Redistribution & Attribution Terms:**
  - Commercial use, modification, and static/dynamic binary redistribution permitted.
  - Must retain the BSD-3-Clause, BSD-2-Clause, and zlib copyright notices, conditions, and disclaimers in documentation/notices distributed with binary builds (e.g., About / Open Source Licences).
  - Do not use Tencent or contributor names to endorse derived products without written permission.

### 1.2 Transitive Native Libraries & NDK Runtime
- **C++ STL (`c++_static`):** Linked statically from Android NDK (`libc++` / `libc++abi`), **Apache-2.0 WITH LLVM-exception**.
- **OpenMP:** Configured with `-fopenmp -static-openmp` where supported by the NDK linker, or Android NDK `libomp.so` (**Apache-2.0 WITH LLVM-exception**). Exact `NEEDED` shared library list from `llvm-readobj --needed-libs` on the compiled `libsaarthi_ocr.so` is recorded below once P2 builds:
  - *Recorded in P2 after native build:* pending P2 native build.
- **Android System Stubs (`libandroid.so`, `liblog.so`, `libm.so`, `libc.so`, `libdl.so`):** OS-provided NDK stub interfaces; not bundled in the APK.

### 1.3 ONNX Runtime Mobile (Fallback Only — Not Bundled)
- **Upstream:** `https://github.com/microsoft/onnxruntime` (`LICENSE`, **MIT License**).
- **Status:** Not bundled because `libonnxruntime.so` (17.9 MB arm64) exceeds the +15 MB ceiling (`docs/SAARTHI_VISUAL_INTELLIGENCE_MASTER_ROADMAP.md` §2.4). Used only on developer machines via `tools/ocr/convert_ppocrv5.py` for ONNX/NCNN parity validation.

### 1.4 AndroidX WorkManager (`androidx.work:work-runtime-ktx:2.9.1`)
- **Upstream:** Android Open Source Project (`https://developer.android.com/jetpack/androidx/releases/work`)
- **Licence:** **Apache-2.0**
- **Redistribution Terms:** Commercial use and binary redistribution permitted with Apache-2.0 licence notice.

---

## 2. PP-OCRv5 Mobile Models & Dictionaries (Downloaded On Demand, Never Bundled)

Every model binary and dictionary is downloaded over HTTPS on demand after Smart Sight consent (`OcrModelStore`) and verified by SHA-256 before loading. None is shipped inside the APK.

### 2.1 Models
| Model ID | Role | Script | Canonical Upstream Inference Archive (`paddle3.0.0`) |
|---|---|---|---|
| `PP-OCRv5_mobile_det` | Text detection | Shared | `https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/PP-OCRv5_mobile_det_infer.tar` |
| `en_PP-OCRv5_mobile_rec` | Text recognition | Latin (`en`) | `https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/en_PP-OCRv5_mobile_rec_infer.tar` |
| `ta_PP-OCRv5_mobile_rec` | Text recognition | Tamil (`ta`) | `https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/ta_PP-OCRv5_mobile_rec_infer.tar` |
| `devanagari_PP-OCRv5_mobile_rec` | Text recognition | Devanagari (`hi`) | `https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/devanagari_PP-OCRv5_mobile_rec_infer.tar` |

### 2.2 Character Dictionaries
- Extracted from each model's official `inference.yml` (`PostProcess.character_dict`) inside its canonical `*_infer.tar` archive (and cross-checked against PaddleOCR's official dictionary directory):
  - `ppocrv5_en_dict.txt`: `https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/dict/ppocrv5_en_dict.txt`
  - `ppocrv5_ta_dict.txt`: `https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/dict/ppocrv5_ta_dict.txt`
  - `ppocrv5_devanagari_dict.txt`: `https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/dict/ppocrv5_devanagari_dict.txt`

### 2.3 Licence Verification for PP-OCRv5 Models & Dictionaries
- **Located Licence Texts:**
  - `PaddlePaddle/PaddleOCR`: `https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/LICENSE` (`11,376` bytes, **Apache License 2.0**).
  - `PaddlePaddle/PaddleX`: `https://raw.githubusercontent.com/PaddlePaddle/PaddleX/release/3.0/LICENSE` (`11,325` bytes, **Apache License 2.0**).
- **Note on Hugging Face Mirrors:** Earlier Phase 2 checks noted that Hugging Face mirror repos (`PaddlePaddle/*_PP-OCRv5_mobile_*`) carry `license: apache-2.0` card metadata without a standalone `LICENSE` file in the mirror repo. The canonical upstream source is PaddleOCR / PaddleX (`paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/`), whose repositories contain the full Apache-2.0 `LICENSE` text.
- **Redistribution & Attribution Terms:**
  - Commercial use, conversion (Paddle -> ONNX -> NCNN), and HTTPS redistribution permitted under Apache-2.0.
  - Redistribution package (the owner's release hosting directory alongside `ocr_models.manifest.json`) MUST include the Apache-2.0 `LICENSE` text and preserve upstream copyright/attribution notices (`PaddlePaddle/PaddleOCR`, `PaddlePaddle/PaddleX`).

---

## 3. Learned UI Detector & Training Data Policy (P5 — Feature-Flagged OFF)

### 3.1 Excluded AGPL Components (Forbidden)
- **Ultralytics YOLO (`yolov5` / `yolov8` / `yolo11`):** **AGPL-3.0** — strictly excluded from Saarthi code, weights, and training scripts.
- **OmniParser `icon_detect` v1 / v2:** **AGPL-3.0** / Ultralytics-derived — strictly excluded from Saarthi code, weights, and runtime. (`eval/perception/prelabel_omniparser.py` stays offline developer-only and restricted to `icon_detect_v3`.)

### 3.2 Candidate Permissive Detector & Datasets
- **Detector Architecture:** **PP-PicoDet** (`PaddlePaddle/PaddleDetection`)
  - **Located Licence Text:** `https://raw.githubusercontent.com/PaddlePaddle/PaddleDetection/release/2.8.1/LICENSE` (`11,357` bytes, **Apache License 2.0**).
  - **Redistribution Terms:** Commercial use, modification, NCNN export, and on-demand redistribution permitted under Apache-2.0 with copyright/licence notice preserved.
- **Public UI Training Datasets (if used for training):**
  1. **Android in the Wild (AitW) / AndroidControl** (`google-research/google-research`):
     - **Located Licence Text:** `https://raw.githubusercontent.com/google-research/google-research/master/LICENSE` (`11,358` bytes, **Apache License 2.0**).
     - **Commercial Use:** Permitted under Apache-2.0.
  2. **Rico / Enrico UI Dataset** (UIUC / Adobe):
     - **Licence:** **CC BY 4.0** (Creative Commons Attribution 4.0 International).
     - **Commercial Use:** Permitted with required attribution to Liu et al. (UIUC / Adobe) and link to CC BY 4.0. Note: raw app screenshots in third-party academic datasets remain subject to standard trademark/privacy hygiene; prefer owner's consented genuine dataset + Apache-2.0 AndroidControl/AitW first.

---

## 4. Developer Conversion Tools (Never Shipped in APK)
- `paddlepaddle==3.0.0`, `paddleocr==3.0.0`, `paddlex` — Apache-2.0.
- `paddle2onnx` — Apache-2.0.
- `pnnx` (bundled with `ncnn`) — BSD-3-Clause.
- These tools run exclusively on the developer workstation and are never packaged into Android or backend builds.
