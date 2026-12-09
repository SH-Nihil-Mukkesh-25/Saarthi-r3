"""Phase 5e: offline OmniParser v3 pre-labelling of genuine screenshots (developer machine only).

Never shipped, never run in CI, never imported by the backend. It proposes extra control boxes so a
person labels faster; every proposal still needs human review before it counts.

Per screen in a private dataset folder (outside this repository):
    <name>.png + <name>.item.json  (draft from the Phase 5c debug capture tool)
    -> <name>.prelabel.json        (the draft plus detector proposals for controls it does not have)

Proposals are added as `kind: "OTHER"`, `a11y_node: false`, `prelabel: "omniparser-icon_detect_v3"`.
A proposal is dropped when it overlaps an existing control (IoU > 0.10, the UFO2 rule), so
accessibility controls are never duplicated. Any `review` block is removed: a pre-labelled item
must be reviewed again.

Licence and safety rules (enforced):
- Only the MIT-licensed `icon_detect_v3` detector is accepted; the AGPL `icon_detect` v1 is
  refused by path. Weights are a local TorchScript file you downloaded and checked yourself. This
  script never downloads anything and never uses `trust_remote_code`.
- The dataset folder must lie outside this repository.

Model I/O assumptions (Hugging Face model card; UNVERIFIED against the real weights): letterbox
to 1280, single-class YOLO output (cx, cy, w, h, score) per anchor, confidence 0.05, NMS IoU 0.45.
Run it on one image and inspect the boxes before trusting a batch.

Usage:
    pip install torch pillow numpy     # developer machine only; not a project dependency
    python eval/perception/prelabel_omniparser.py <private dataset folder>
        --weights <path to>/icon_detect_v3/model.pt
    (one command; split here for width)
"""

from __future__ import annotations

import argparse
import importlib
import json
import sys
from collections.abc import Callable, Sequence
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
PRELABEL_TAG = "omniparser-icon_detect_v3"
DEDUP_IOU = 0.10
CONF_THRESHOLD = 0.05
NMS_IOU = 0.45
INPUT_SIZE = 1280
PAD_GREY = 114

Box = tuple[float, float, float, float]
Detection = tuple[Box, float]
Detector = Callable[[Path], list[Detection]]


def is_inside(path: Path, root: Path) -> bool:
    try:
        path.resolve().relative_to(root.resolve())
    except ValueError:
        return False
    return True


def iou(a: Sequence[float], b: Sequence[float]) -> float:
    w = min(a[2], b[2]) - max(a[0], b[0])
    h = min(a[3], b[3]) - max(a[1], b[1])
    if w <= 0 or h <= 0:
        return 0.0
    inter = w * h
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def nms(dets: list[Detection], iou_threshold: float = NMS_IOU) -> list[Detection]:
    """Greedy non-maximum suppression, highest score first."""
    kept: list[Detection] = []
    for box, score in sorted(dets, key=lambda d: d[1], reverse=True):
        if all(iou(box, k[0]) <= iou_threshold for k in kept):
            kept.append((box, score))
    return kept


def check_weights(path: Path) -> None:
    parts = [p.lower() for p in path.resolve().parts]
    if "icon_detect_v3" not in parts:
        raise SystemExit(
            "refused: weights must be the MIT-licensed icon_detect_v3 "
            "(the AGPL icon_detect v1 is not allowed)"
        )
    if not path.is_file():
        raise SystemExit("refused: weights file not found")


def merge(item: dict[str, Any], dets: list[Detection]) -> dict[str, Any]:
    """Returns a copy of [item] with non-overlapping detections added as unreviewed controls."""
    out: dict[str, Any] = json.loads(json.dumps(item))
    out.pop("review", None)
    w, h = float(out["width"]), float(out["height"])
    controls: list[dict[str, Any]] = out.setdefault("controls", [])
    existing: list[Sequence[float]] = [c["box"] for c in controls]
    added = 0
    for box, score in nms(dets):
        clipped = (max(0.0, box[0]), max(0.0, box[1]), min(w, box[2]), min(h, box[3]))
        if clipped[2] <= clipped[0] or clipped[3] <= clipped[1]:
            continue
        if any(iou(clipped, e) > DEDUP_IOU for e in existing):
            continue
        added += 1
        controls.append(
            {
                "id": f"pre{added}",
                "box": [round(v, 1) for v in clipped],
                "kind": "OTHER",
                "a11y_node": False,
                "label": None,
                "prelabel": PRELABEL_TAG,
                "prelabel_score": round(score, 3),
            }
        )
        existing.append(clipped)
    out["draft"] = f"pre-labelled ({added} proposals); every control needs human review"
    return out


def torch_detector(weights: Path) -> Detector:  # pragma: no cover - needs torch and real weights
    """Loads the TorchScript detector. Imports are local, so tests and CI never need torch."""
    np: Any = importlib.import_module("numpy")
    torch: Any = importlib.import_module("torch")
    Image: Any = importlib.import_module("PIL.Image")

    model = torch.jit.load(str(weights), map_location="cpu").eval()

    def detect(image_path: Path) -> list[Detection]:
        img = Image.open(image_path).convert("RGB")
        w0, h0 = img.size
        scale = INPUT_SIZE / max(w0, h0)
        canvas = Image.new("RGB", (INPUT_SIZE, INPUT_SIZE), (PAD_GREY, PAD_GREY, PAD_GREY))
        canvas.paste(img.resize((round(w0 * scale), round(h0 * scale))), (0, 0))
        x = torch.from_numpy(np.asarray(canvas, dtype=np.float32) / 255.0).permute(2, 0, 1)[None]
        with torch.no_grad():
            pred = model(x)
        pred = pred[0] if isinstance(pred, (list, tuple)) else pred
        rows = pred[0].T if pred.shape[1] < pred.shape[2] else pred[0]  # -> (anchors, 5+)
        dets: list[Detection] = []
        for cx, cy, bw, bh, score in rows[:, :5].tolist():
            if score < CONF_THRESHOLD:
                continue
            box = (
                (cx - bw / 2) / scale,
                (cy - bh / 2) / scale,
                (cx + bw / 2) / scale,
                (cy + bh / 2) / scale,
            )
            dets.append((box, float(score)))
        return dets

    return detect


def run(dataset: Path, detect: Detector) -> list[Path]:
    if is_inside(dataset, REPO_ROOT):
        raise SystemExit("refused: the dataset folder must be outside the repository")
    written: list[Path] = []
    for item_file in sorted(dataset.glob("*.item.json")):
        item = json.loads(item_file.read_text(encoding="utf-8"))
        image = dataset / str(item.get("image", ""))
        if not image.is_file():
            print(f"skip {item_file.name}: image missing")
            continue
        out = merge(item, detect(image))
        target = item_file.with_name(item_file.name.replace(".item.json", ".prelabel.json"))
        target.write_text(json.dumps(out, indent=2, ensure_ascii=False), encoding="utf-8")
        written.append(target)
    print(f"pre-labelled {len(written)} item(s)")
    return written


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Offline OmniParser v3 pre-labelling (developer only)."
    )
    parser.add_argument("dataset", type=Path)
    parser.add_argument("--weights", type=Path, required=True)
    args = parser.parse_args(argv)
    check_weights(args.weights)
    run(args.dataset, torch_detector(args.weights))
    return 0


if __name__ == "__main__":
    sys.exit(main())
