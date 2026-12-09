from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[3]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.detector.train_export_picodet import (  # noqa: E402
    UI_CLASSES,
    build_detector_manifest_entries,
    main,
    picodet_export_commands,
    validate_licence_compliance,
)


@pytest.mark.parametrize(
    "bad_arch",
    [
        "yolov8n",
        "ultralytics_yolo11",
        "omniparser_icon_detect_v1",
        "omniparser_icon_detect_v2",
        "custom_agpl_net",
    ],
)
def test_agpl_architectures_rejected(bad_arch: str) -> None:
    with pytest.raises(ValueError, match="forbidden"):
        validate_licence_compliance(bad_arch, ["android_control"])


def test_permissive_architecture_and_datasets_accepted() -> None:
    specs = validate_licence_compliance("pp_picodet_s_320", ["android_control", "rico"])
    assert [s.licence for s in specs] == ["Apache-2.0", "CC-BY-4.0"]
    assert specs[1].attribution_required is True
    assert UI_CLASSES == (
        "BUTTON",
        "ICON_BUTTON",
        "TEXT_FIELD",
        "CHECKBOX",
        "TAB",
        "MENU",
        "OTHER",
    )


def test_dry_run_writes_plan_and_export_commands(tmp_path: Path) -> None:
    rc = main(["--work-dir", str(tmp_path), "--dry-run"])
    assert rc == 0
    plan = json.loads((tmp_path / "detector_plan.json").read_text(encoding="utf-8"))
    assert plan["licence"] == "Apache-2.0"
    assert plan["feature_flag_default"] is False
    assert plan["classes"] == list(UI_CLASSES)

    cmds = picodet_export_commands(tmp_path / "infer", tmp_path / "ui.onnx", tmp_path / "ncnn")
    assert cmds[0][0] == "paddle2onnx"
    assert cmds[1][0] == "pnnx"
    assert "fp16=1" in cmds[1]


def test_build_detector_manifest_entries_requires_https_and_hashes(tmp_path: Path) -> None:
    (tmp_path / "ui_picodet.param").write_bytes(b"param-bytes")
    (tmp_path / "ui_picodet.bin").write_bytes(b"bin-bytes")
    entries = build_detector_manifest_entries(
        tmp_path,
        model_base_url="https://example.org/models/",
        version="picodet-ui-v1",
    )
    assert len(entries) == 2
    assert {e["kind"] for e in entries} == {"detector"}
    assert {e["script"] for e in entries} == {"shared"}
    assert entries[0]["sha256"] == hashlib.sha256(b"param-bytes").hexdigest()
    with pytest.raises(ValueError):
        build_detector_manifest_entries(tmp_path, model_base_url="http://example.org/models")
