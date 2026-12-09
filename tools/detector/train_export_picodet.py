"""Developer-machine-only PP-PicoDet UI detector training/export script (never shipped).

Licence policy (verified in docs/ocr/LICENCE_REVIEW.md):
- Allowed architecture: PP-PicoDet (PaddleDetection, Apache-2.0) running on Tencent NCNN
  (BSD-3-Clause).
- Allowed datasets: AndroidControl / AitW (Apache-2.0), Rico (CC-BY-4.0 with attribution),
  and owner-labelled consented datasets.
- Forbidden: AGPL code or weights, including Ultralytics YOLO and OmniParser icon_detect v1/v2.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import urllib.parse
from dataclasses import dataclass
from pathlib import Path
from typing import Any

UI_CLASSES: tuple[str, ...] = (
    "BUTTON",
    "ICON_BUTTON",
    "TEXT_FIELD",
    "CHECKBOX",
    "TAB",
    "MENU",
    "OTHER",
)

FORBIDDEN_AGPL_TOKENS: tuple[str, ...] = (
    "ultralytics",
    "yolov5",
    "yolov8",
    "yolo11",
    "icon_detect_v1",
    "icon_detect_v2",
    "agpl",
)


@dataclass(frozen=True)
class PermissiveDatasetSpec:
    dataset_id: str
    licence: str
    commercial_use_allowed: bool
    source: str
    attribution_required: bool = False


PERMISSIVE_DATASETS: dict[str, PermissiveDatasetSpec] = {
    "android_control": PermissiveDatasetSpec(
        dataset_id="android_control",
        licence="Apache-2.0",
        commercial_use_allowed=True,
        source="https://github.com/google-research/google-research",
    ),
    "aitw": PermissiveDatasetSpec(
        dataset_id="aitw",
        licence="Apache-2.0",
        commercial_use_allowed=True,
        source="https://github.com/google-research/google-research",
    ),
    "rico": PermissiveDatasetSpec(
        dataset_id="rico",
        licence="CC-BY-4.0",
        commercial_use_allowed=True,
        source="UIUC / Adobe Rico dataset",
        attribution_required=True,
    ),
    "owner_private": PermissiveDatasetSpec(
        dataset_id="owner_private",
        licence="Owner-Consented-Internal",
        commercial_use_allowed=True,
        source="Owner consented held-out set (kept outside git)",
    ),
}

PADDLE_DETECTION_LICENCE = "Apache-2.0"
DEFAULT_VERSION = "picodet-ui-v1"
MODEL_PREFIX = "ui_picodet"


def validate_licence_compliance(
    architecture: str, datasets: list[str]
) -> list[PermissiveDatasetSpec]:
    """Fail closed if any requested architecture or dataset is AGPL or unverified."""
    arch_low = architecture.strip().lower()
    for bad in FORBIDDEN_AGPL_TOKENS:
        if bad in arch_low:
            raise ValueError(f"forbidden AGPL/restricted detector architecture token: {bad}")
    if "picodet" not in arch_low:
        raise ValueError(
            f"unverified architecture '{architecture}'; expected PP-PicoDet (Apache-2.0)"
        )

    specs: list[PermissiveDatasetSpec] = []
    for ds in datasets:
        ds_low = ds.strip().lower()
        for bad in FORBIDDEN_AGPL_TOKENS:
            if bad in ds_low:
                raise ValueError(f"forbidden dataset token: {bad}")
        if ds_low not in PERMISSIVE_DATASETS:
            raise ValueError(
                f"unverified dataset '{ds}'; allowed: {', '.join(sorted(PERMISSIVE_DATASETS))}"
            )
        spec = PERMISSIVE_DATASETS[ds_low]
        if not spec.commercial_use_allowed:
            raise ValueError(f"dataset '{ds}' does not permit commercial use")
        specs.append(spec)
    return specs


def picodet_export_commands(
    infer_dir: Path,
    onnx_out: Path,
    pnnx_dir: Path,
    input_size: int = 320,
    fp16: bool = True,
) -> list[list[str]]:
    """Build PaddleDetection -> ONNX -> PNNX NCNN conversion commands."""
    model_file = "model.json" if (infer_dir / "model.json").is_file() else "model.pdmodel"
    onnx_cmd = [
        "paddle2onnx",
        "--model_dir",
        str(infer_dir),
        "--model_filename",
        model_file,
        "--params_filename",
        "model.pdiparams",
        "--save_file",
        str(onnx_out),
        "--opset_version",
        "13",
        "--enable_onnx_checker",
        "True",
    ]
    param_out = pnnx_dir / f"{MODEL_PREFIX}.ncnn.param"
    bin_out = pnnx_dir / f"{MODEL_PREFIX}.ncnn.bin"
    pnnx_cmd = [
        "pnnx",
        str(onnx_out),
        f"inputshape=[1,3,{input_size},{input_size}]",
        f"ncnnparam={param_out}",
        f"ncnnbin={bin_out}",
        f"fp16={1 if fp16 else 0}",
    ]
    return [onnx_cmd, pnnx_cmd]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(16384), b""):
            h.update(chunk)
    return h.hexdigest()


def build_detector_manifest_entries(
    ncnn_dir: Path,
    *,
    model_base_url: str,
    version: str = DEFAULT_VERSION,
) -> list[dict[str, Any]]:
    """Create `ocr_models.manifest.json`-compatible detector entries (`kind='detector'`)."""
    clean_base = model_base_url.strip().rstrip("/")
    parsed = urllib.parse.urlparse(clean_base)
    if parsed.scheme != "https" or not parsed.netloc or parsed.query or parsed.fragment:
        raise ValueError("model_base_url must be clean HTTPS with no query or fragment")

    entries: list[dict[str, Any]] = []
    for ext in ("param", "bin"):
        file_name = f"{MODEL_PREFIX}.{ext}"
        path = ncnn_dir / file_name
        if not path.is_file():
            raise FileNotFoundError(f"missing exported detector file: {path}")
        entries.append(
            {
                "id": file_name,
                "script": "shared",
                "kind": "detector",
                "version": version,
                "url": f"{clean_base}/{version}/{file_name}",
                "sha256": sha256_file(path),
                "bytes": path.stat().st_size,
                "licence": PADDLE_DETECTION_LICENCE,
                "source": "PaddlePaddle/PaddleDetection (PP-PicoDet custom UI fine-tune)",
            }
        )
    return entries


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Train/export Apache-2.0 PP-PicoDet UI detector")
    parser.add_argument("--arch", default="pp_picodet_s_320")
    parser.add_argument("--datasets", nargs="+", default=["android_control", "owner_private"])
    parser.add_argument("--work-dir", type=Path, required=True)
    parser.add_argument("--infer-dir", type=Path, default=None)
    parser.add_argument("--model-base-url", default="")
    parser.add_argument("--version", default=DEFAULT_VERSION)
    parser.add_argument("--input-size", type=int, default=320)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    specs = validate_licence_compliance(args.arch, args.datasets)
    args.work_dir.mkdir(parents=True, exist_ok=True)
    infer_dir = args.infer_dir or (args.work_dir / "infer")
    onnx_out = args.work_dir / f"{MODEL_PREFIX}.onnx"
    ncnn_dir = args.work_dir / "ncnn_fp16"
    ncnn_dir.mkdir(parents=True, exist_ok=True)
    cmds = picodet_export_commands(infer_dir, onnx_out, ncnn_dir, args.input_size, fp16=True)

    summary = {
        "architecture": args.arch,
        "licence": PADDLE_DETECTION_LICENCE,
        "classes": list(UI_CLASSES),
        "datasets": [
            {
                "id": s.dataset_id,
                "licence": s.licence,
                "commercial_use": s.commercial_use_allowed,
                "attribution_required": s.attribution_required,
            }
            for s in specs
        ],
        "commands": cmds,
        "feature_flag_default": False,
    }
    (args.work_dir / "detector_plan.json").write_text(
        json.dumps(summary, indent=2) + "\n", encoding="utf-8"
    )

    if args.dry_run:
        return 0

    for cmd in cmds:
        subprocess.run(cmd, check=True)

    if args.model_base_url:
        entries = build_detector_manifest_entries(
            ncnn_dir, model_base_url=args.model_base_url, version=args.version
        )
        (args.work_dir / "detector_manifest_entries.json").write_text(
            json.dumps({"files": entries}, indent=2) + "\n", encoding="utf-8"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
