"""Tests for tools/ocr/convert_ppocrv5.py (P1)."""

from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[3]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.ocr.convert_ppocrv5 import (  # noqa: E402
    OFFICIAL_MODELS,
    build_manifest,
    check_onnx_ncnn_parity,
    collect_variant_artifacts,
    extract_dictionary_from_inference_yml,
    main,
    paddle_to_onnx_command,
    pnnx_command,
    select_shipped_variant,
    validate_base_url,
)


def test_official_models_cover_det_and_all_three_scripts() -> None:
    ids = {m.model_id for m in OFFICIAL_MODELS}
    assert ids == {
        "PP-OCRv5_mobile_det",
        "en_PP-OCRv5_mobile_rec",
        "ta_PP-OCRv5_mobile_rec",
        "devanagari_PP-OCRv5_mobile_rec",
    }
    for m in OFFICIAL_MODELS:
        assert m.tar_url.startswith("https://")
        assert m.licence == "Apache-2.0"


def test_extract_dictionary_from_inference_yml_handles_scripts(tmp_path: Path) -> None:
    yml = tmp_path / "inference.yml"
    yml.write_text(
        "Global:\n"
        "  model_name: ta_PP-OCRv5_mobile_rec\n"
        "PostProcess:\n"
        "  name: CTCLabelDecode\n"
        "  character_dict:\n"
        "    - 'அ'\n"
        "    - 'ம'\n"
        "    - 'स'\n"
        "    - 'A'\n"
        "    - ' '\n",
        encoding="utf-8",
    )
    out = tmp_path / "ta.dict.txt"
    extract_dictionary_from_inference_yml(yml, out)
    lines = out.read_text(encoding="utf-8").splitlines()
    assert lines == ["அ", "ம", "स", "A", " "]


def test_validate_base_url_enforces_https_and_rejects_queries() -> None:
    assert validate_base_url("") == ""
    assert (
        validate_base_url("https://github.com/org/repo/releases/download/v1/")
        == "https://github.com/org/repo/releases/download/v1"
    )
    assert (
        validate_base_url("http://127.0.0.1:8080/ocr", allow_localhost_http=True)
        == "http://127.0.0.1:8080/ocr"
    )
    with pytest.raises(ValueError):
        validate_base_url("http://cdn.example.com/ocr")
    with pytest.raises(ValueError):
        validate_base_url("https://cdn.example.com/ocr?token=abc")


def test_build_manifest_records_sha256_bytes_and_schema(tmp_path: Path) -> None:
    fp16 = tmp_path / "ncnn_fp16"
    dicts = tmp_path / "dicts"
    fp16.mkdir()
    dicts.mkdir()
    det_param = fp16 / "PP-OCRv5_mobile_det.ncnn.param"
    det_bin = fp16 / "PP-OCRv5_mobile_det.ncnn.bin"
    en_dict = dicts / "en_PP-OCRv5_mobile_rec.dict.txt"
    det_param.write_bytes(b"7767517\n1 1\n")
    det_bin.write_bytes(b"\x01\x02\x03\x04")
    en_dict.write_text("a\nb\n", encoding="utf-8")

    artifacts = collect_variant_artifacts(OFFICIAL_MODELS, fp16, dicts, variant_tag="fp16")
    manifest = build_manifest(
        artifacts,
        base_url="https://github.com/owner/saarthi-models/releases/download/ocr-v5",
    )
    assert manifest["schema_version"] == 1
    assert manifest["runtime"] == "ncnn"
    assert len(manifest["files"]) == 3
    by_id = {f["id"]: f for f in manifest["files"]}
    det_entry = by_id["PP-OCRv5_mobile_det.bin"]
    assert det_entry["script"] == "shared"
    assert det_entry["kind"] == "det"
    assert det_entry["bytes"] == 4
    assert det_entry["sha256"] == hashlib.sha256(b"\x01\x02\x03\x04").hexdigest()
    assert det_entry["url"] == (
        "https://github.com/owner/saarthi-models/releases/download/ocr-v5/"
        "fp16/PP-OCRv5_mobile_det.ncnn.bin"
    )
    assert by_id["en_PP-OCRv5_mobile_rec.dict"]["kind"] == "dict"


def test_parity_gate_flags_delta_over_1pp() -> None:
    ok, o_cer, n_cer, delta = check_onnx_ncnn_parity(
        ["Settings", "Display"], ["Settings", "Display"], ["Settings", "Display"]
    )
    assert ok and o_cer == 0.0 and n_cer == 0.0 and delta == 0.0

    bad, _, _, bad_delta = check_onnx_ncnn_parity(
        ["Settings"], ["Settings"], ["Xxxxxxxx"], max_cer_delta=0.01
    )
    assert not bad and bad_delta > 0.01


def test_dry_run_and_command_builders_do_not_overwrite_originals(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    cmd_onnx = paddle_to_onnx_command(tmp_path / "raw", tmp_path / "onnx" / "det.onnx")
    assert cmd_onnx[0] == "paddle2onnx"
    cmd_pnnx = pnnx_command(
        tmp_path / "onnx" / "det.onnx",
        "det",
        tmp_path / "ncnn_fp16" / "det.param",
        tmp_path / "ncnn_fp16" / "det.bin",
        fp16=True,
    )
    assert "fp16=1" in cmd_pnnx and "inputshape=[1,3,320,320]" in cmd_pnnx

    rc = main(["--work-dir", str(tmp_path), "--variants", "fp32", "fp16", "--dry-run"])
    assert rc == 0
    out = capsys.readouterr().out
    assert "ncnn_fp32" in out and "ncnn_fp16" in out
    manifest = json.loads((tmp_path / "ocr_models.manifest.json").read_text(encoding="utf-8"))
    assert manifest["files"] == []


def test_variant_selection_ships_fp16_without_evidence_and_never_int8() -> None:
    sizes = {"fp32": 400, "fp16": 200, "int8": 100}
    variant, reason = select_shipped_variant(sizes, None)
    assert variant == "fp16"
    assert "INT8 not adopted: no accuracy evidence" in reason


def test_variant_selection_picks_smallest_within_one_point_of_fp32() -> None:
    sizes = {"fp32": 400, "fp16": 200, "int8": 100}
    assert select_shipped_variant(sizes, {"fp32": 0.050, "fp16": 0.052, "int8": 0.059})[0] == "int8"
    assert select_shipped_variant(sizes, {"fp32": 0.050, "fp16": 0.052, "int8": 0.071})[0] == "fp16"
    assert select_shipped_variant(sizes, {"fp32": 0.050, "fp16": 0.090})[0] == "fp32"


def test_variant_selection_requires_a_converted_variant() -> None:
    with pytest.raises(ValueError):
        select_shipped_variant({}, None)
