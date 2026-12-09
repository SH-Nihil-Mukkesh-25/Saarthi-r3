"""Phase 5e: OmniParser pre-labelling with a fake detector (no torch, weights or network)."""

from __future__ import annotations

import json
import sys
from pathlib import Path
from typing import Any

import pytest

ROOT = Path(__file__).resolve().parents[3]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from eval.perception.prelabel_omniparser import (  # noqa: E402
    PRELABEL_TAG,
    Detection,
    check_weights,
    iou,
    merge,
    nms,
    run,
)


def _item() -> dict[str, Any]:
    return {
        "id": "s1",
        "source": "GENUINE",
        "image": "s1.png",
        "width": 1000,
        "height": 2000,
        "controls": [
            {
                "id": "a",
                "box": [100, 100, 300, 200],
                "kind": "BUTTON",
                "a11y_node": True,
                "label": "OK",
            }
        ],
        "review": {
            "reviewer": "r",
            "date": "2026-12-09",
            "consent_note": "x",
            "excluded_content_checked": True,
        },
    }


def test_iou_and_nms() -> None:
    assert iou([0, 0, 10, 10], [0, 0, 10, 10]) == 1.0
    assert iou([0, 0, 10, 10], [20, 20, 30, 30]) == 0.0
    dets: list[Detection] = [((0, 0, 10, 10), 0.9), ((1, 1, 11, 11), 0.5), ((50, 50, 60, 60), 0.3)]
    kept = nms(dets)
    assert [s for _, s in kept] == [0.9, 0.3]


def test_merge_adds_only_new_controls_and_drops_review() -> None:
    dets: list[Detection] = [
        ((105, 105, 295, 195), 0.8),  # duplicate of the accessibility control
        ((800, 1800, 900, 1900), 0.6),  # node-less icon
        ((950, 1950, 1100, 2100), 0.4),  # runs off the image: clipped
        ((10, 10, 10, 50), 0.9),  # zero width
    ]
    original = _item()
    out = merge(original, dets)
    assert "review" not in out, "a pre-labelled item must be reviewed again"
    added = [c for c in out["controls"] if c.get("prelabel") == PRELABEL_TAG]
    assert [c["box"] for c in added] == [[800, 1800, 900, 1900], [950, 1950, 1000, 2000]]
    assert all(c["a11y_node"] is False and c["kind"] == "OTHER" for c in added)
    assert out["controls"][0]["id"] == "a"
    assert "review" in original, "input is not mutated"


def test_weights_must_be_v3(tmp_path: Path) -> None:
    v1 = tmp_path / "icon_detect" / "model.pt"
    v1.parent.mkdir()
    v1.write_bytes(b"x")
    with pytest.raises(SystemExit, match="icon_detect_v3"):
        check_weights(v1)
    v3 = tmp_path / "icon_detect_v3" / "model.pt"
    v3.parent.mkdir()
    with pytest.raises(SystemExit, match="not found"):
        check_weights(v3)
    v3.write_bytes(b"x")
    check_weights(v3)


def test_run_writes_prelabel_files_outside_repo(tmp_path: Path) -> None:
    (tmp_path / "s1.item.json").write_text(json.dumps(_item()), encoding="utf-8")
    (tmp_path / "s1.png").write_bytes(b"\x89PNG")
    missing = {**_item(), "image": "missing.png"}
    (tmp_path / "s2.item.json").write_text(json.dumps(missing), encoding="utf-8")
    written = run(tmp_path, lambda _p: [((800, 1800, 900, 1900), 0.6)])
    assert [p.name for p in written] == ["s1.prelabel.json"]
    out = json.loads(written[0].read_text(encoding="utf-8"))
    assert len(out["controls"]) == 2


def test_run_refuses_repo_folder() -> None:
    with pytest.raises(SystemExit, match="outside the repository"):
        run(ROOT / "eval" / "perception", lambda _p: [])
