"""Phase 5a: perception manifest validator rules (no images, no network)."""

from __future__ import annotations

import copy
import json
import sys
from pathlib import Path
from typing import Any

import pytest

ROOT = Path(__file__).resolve().parents[3]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from eval.perception.validate_manifest import main, validate_manifest  # noqa: E402

SYNTHETIC_MANIFEST = ROOT / "eval" / "perception" / "synthetic" / "manifest.json"


def _genuine_item(image: str) -> dict[str, Any]:
    return {
        "id": "g-1",
        "source": "GENUINE",
        "image": image,
        "width": 1080,
        "height": 2400,
        "device": "test-device",
        "android_version": "12",
        "app_package": "com.example.app",
        "app_version": "1.0",
        "languages": ["ta-en"],
        "categories": ["icon_only"],
        "text_lines": [{"text": "Settings", "box": [10, 10, 200, 60], "script": "latin"}],
        "controls": [
            {
                "id": "c1",
                "box": [900, 2200, 1000, 2300],
                "kind": "ICON",
                "a11y_node": False,
                "label": None,
            }
        ],
        "target": {"label": "Settings", "control_id": "c1"},
        "review": {
            "reviewer": "reviewer-a",
            "date": "2026-12-09",
            "consent_note": "test account, consented",
            "excluded_content_checked": True,
        },
    }


def _manifest(*items: dict[str, Any]) -> dict[str, Any]:
    return {"schema_version": 1, "dataset_id": "t", "items": list(items)}


def test_committed_synthetic_manifest_is_valid() -> None:
    data = json.loads(SYNTHETIC_MANIFEST.read_text(encoding="utf-8"))
    assert validate_manifest(data, SYNTHETIC_MANIFEST) == []
    assert all(item["source"] == "SYNTHETIC" for item in data["items"])


def test_genuine_manifest_outside_repo_is_valid(tmp_path: Path) -> None:
    manifest = tmp_path / "manifest.json"
    assert validate_manifest(_manifest(_genuine_item("shots/a.png")), manifest) == []


def test_genuine_image_inside_repo_is_refused(tmp_path: Path) -> None:
    inside = str(ROOT / "eval" / "perception" / "a.png")
    errors = validate_manifest(_manifest(_genuine_item(inside)), tmp_path / "manifest.json")
    assert any("inside the repository" in e for e in errors)


def test_genuine_relative_image_escaping_into_repo_is_refused() -> None:
    manifest = ROOT / "eval" / "perception" / "private" / "manifest.json"
    errors = validate_manifest(_manifest(_genuine_item("a.png")), manifest)
    assert any("image lies inside the repository" in e for e in errors)
    assert any("must be stored outside the repository" in e for e in errors)


def test_genuine_manifest_inside_repo_is_refused_even_with_outside_image(tmp_path: Path) -> None:
    manifest = ROOT / "eval" / "perception" / "manifest.json"
    errors = validate_manifest(_manifest(_genuine_item(str(tmp_path / "a.png"))), manifest)
    assert errors == ["a manifest with GENUINE items must be stored outside the repository"]


def test_genuine_requires_png(tmp_path: Path) -> None:
    errors = validate_manifest(_manifest(_genuine_item("a.jpg")), tmp_path / "m.json")
    assert any(".png" in e for e in errors)


@pytest.mark.parametrize(
    ("field", "value", "fragment"),
    [
        ("excluded_content_checked", False, "excluded_content_checked"),
        ("date", "09-12-2026", "YYYY-MM-DD"),
        ("consent_note", "", "consent_note"),
    ],
)
def test_genuine_review_rules(tmp_path: Path, field: str, value: Any, fragment: str) -> None:
    item = _genuine_item("a.png")
    item["review"][field] = value
    errors = validate_manifest(_manifest(item), tmp_path / "m.json")
    assert any(fragment in e for e in errors)


def test_genuine_without_review_is_refused(tmp_path: Path) -> None:
    item = _genuine_item("a.png")
    del item["review"]
    errors = validate_manifest(_manifest(item), tmp_path / "m.json")
    assert any("review is required" in e for e in errors)


def test_synthetic_must_not_reference_image() -> None:
    data = json.loads(SYNTHETIC_MANIFEST.read_text(encoding="utf-8"))
    item = copy.deepcopy(data["items"][0])
    item["image"] = "x.png"
    errors = validate_manifest(_manifest(item), SYNTHETIC_MANIFEST)
    assert any("must not reference an image" in e for e in errors)


def test_box_rules(tmp_path: Path) -> None:
    item = _genuine_item("a.png")
    item["controls"][0]["box"] = [100, 100, 50, 200]
    item["text_lines"][0]["box"] = [0, 0, 2000, 10]
    errors = validate_manifest(_manifest(item), tmp_path / "m.json")
    assert any("positive area" in e for e in errors)
    assert any("outside the 1080x2400 image" in e for e in errors)


def test_target_must_name_a_control_and_ids_are_unique(tmp_path: Path) -> None:
    a = _genuine_item("a.png")
    a["target"]["control_id"] = "missing"
    b = copy.deepcopy(a)
    errors = validate_manifest(_manifest(a, b), tmp_path / "m.json")
    assert any("does not name a control" in e for e in errors)
    assert any("id is duplicated" in e for e in errors)


def test_unknown_language_and_category_refused(tmp_path: Path) -> None:
    item = _genuine_item("a.png")
    item["languages"] = ["fr"]
    item["categories"] = ["banking"]
    errors = validate_manifest(_manifest(item), tmp_path / "m.json")
    assert any("languages" in e for e in errors)
    assert any("categories" in e for e in errors)


def test_cli_check_files_and_exit_codes(tmp_path: Path, capsys: pytest.CaptureFixture[str]) -> None:
    manifest = tmp_path / "m.json"
    manifest.write_text(json.dumps(_manifest(_genuine_item("a.png"))), encoding="utf-8")
    assert main([str(manifest)]) == 0
    assert main([str(manifest), "--check-files"]) == 1
    (tmp_path / "a.png").write_bytes(b"\x89PNG")
    assert main([str(manifest), "--check-files"]) == 0
    assert main([str(tmp_path / "missing.json")]) == 2
    out = capsys.readouterr().out
    assert "Settings" not in out  # label text is never printed


def test_snapshot_field_validation(tmp_path: Path) -> None:
    item = _genuine_item("a.png")
    item["snapshot"] = "shots/a.snapshot.json"
    manifest = tmp_path / "m.json"
    assert validate_manifest(_manifest(item), manifest) == []
    assert any(
        "snapshot file not found" in e
        for e in validate_manifest(_manifest(item), manifest, check_files=True)
    )

    snap_file = tmp_path / "shots" / "a.snapshot.json"
    snap_file.parent.mkdir(parents=True, exist_ok=True)
    snap_file.write_text("{}", encoding="utf-8")
    (tmp_path / "a.png").write_bytes(b"\x89PNG")
    assert validate_manifest(_manifest(item), manifest, check_files=True) == []

    bad = _genuine_item("a.png")
    bad["snapshot"] = "../outside.snapshot.json"
    assert any("dataset directory" in e for e in validate_manifest(_manifest(bad), manifest))
