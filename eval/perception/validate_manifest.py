"""Phase 5a: validate a perception evaluation manifest (stdlib only).

A manifest describes labelled screens for the perception evaluation harness
(`PerceptionEvalTest` on the phone side). The format is documented in
`eval/perception/README.md` and `eval/perception/manifest.schema.json`.

Privacy rules enforced here (not only documented):
- A GENUINE item must reference an image file that lies OUTSIDE this repository.
- A manifest that contains any GENUINE item must itself lie outside this repository.
- A GENUINE item must carry a review block whose exclusion check is true.
- A SYNTHETIC item never references an image file; it names a code generator instead.

Usage (from repo root):
    python eval/perception/validate_manifest.py <path/to/manifest.json> [--check-files]
Exit code 0 when valid, 1 when invalid, 2 on usage or read errors.
Only item ids and rule messages are printed, never label text.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any, TypeGuard

REPO_ROOT = Path(__file__).resolve().parents[2]
SCHEMA_VERSION = 1
SOURCES = {"GENUINE", "SYNTHETIC"}
LANGUAGES = {"en", "ta", "hi", "ta-en", "hi-en"}
SCRIPTS = {"latin", "tamil", "devanagari"}
CONTROL_KINDS = {"ICON", "BUTTON", "TEXT", "OTHER"}
CATEGORIES = {
    "small_text",
    "icon_only",
    "custom_drawn",
    "dialog",
    "form",
    "dense_settings",
    "node_less",
    "webview",
    "mixed_script",
}
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
MAX_SIDE_PX = 10_000


def is_inside(path: Path, root: Path) -> bool:
    """True when [path] resolves to [root] or somewhere below it."""
    try:
        path.resolve().relative_to(root.resolve())
    except ValueError:
        return False
    return True


def _is_int(v: Any) -> TypeGuard[int]:
    return isinstance(v, int) and not isinstance(v, bool)


def _is_num(v: Any) -> bool:
    return isinstance(v, (int, float)) and not isinstance(v, bool)


def _nonempty_str(v: Any) -> TypeGuard[str]:
    return isinstance(v, str) and v.strip() != ""


def _check_box(box: Any, w: int, h: int, where: str, errors: list[str]) -> None:
    if not (isinstance(box, list) and len(box) == 4 and all(_is_num(x) for x in box)):
        errors.append(f"{where}: box must be [left, top, right, bottom] numbers")
        return
    left, top, right, bottom = box
    if not (right > left and bottom > top):
        errors.append(f"{where}: box must have positive area")
    if left < 0 or top < 0 or right > w or bottom > h:
        errors.append(f"{where}: box lies outside the {w}x{h} image")


def _check_review(item_id: str, review: Any, errors: list[str]) -> None:
    where = f"item {item_id}: review"
    if not isinstance(review, dict):
        errors.append(f"{where} is required for GENUINE items")
        return
    if not _nonempty_str(review.get("reviewer")):
        errors.append(f"{where}.reviewer is required")
    if not (isinstance(review.get("date"), str) and DATE_RE.match(review["date"])):
        errors.append(f"{where}.date must be YYYY-MM-DD")
    if not _nonempty_str(review.get("consent_note")):
        errors.append(f"{where}.consent_note is required")
    if review.get("excluded_content_checked") is not True:
        errors.append(f"{where}.excluded_content_checked must be true")


def _check_image(
    item_id: str, item: dict[str, Any], base_dir: Path, check_files: bool, errors: list[str]
) -> None:
    source = item.get("source")
    image = item.get("image")
    if source == "SYNTHETIC":
        if image is not None:
            errors.append(f"item {item_id}: SYNTHETIC items must not reference an image file")
        if not _nonempty_str(item.get("generator")):
            errors.append(f"item {item_id}: SYNTHETIC items need a generator name")
        return
    if not _nonempty_str(image):
        errors.append(f"item {item_id}: GENUINE items need an image path")
        return
    path = Path(image)
    if not path.is_absolute():
        path = base_dir / path
    if is_inside(path, REPO_ROOT):
        errors.append(
            f"item {item_id}: image lies inside the repository; "
            "keep genuine screenshots outside Git"
        )
    if path.suffix.lower() != ".png":
        errors.append(f"item {item_id}: image must be a lossless .png")
    if check_files and not path.is_file():
        errors.append(f"item {item_id}: image file not found")


def _check_snapshot(
    item_id: str,
    item: dict[str, Any],
    *,
    source: Any,
    base_dir: Path,
    check_files: bool,
    errors: list[str],
) -> None:
    snap = item.get("snapshot")
    if snap is None:
        return
    if not _nonempty_str(snap):
        errors.append(f"item {item_id}: snapshot must be a non-empty path or null")
        return
    raw_path = Path(snap)
    resolved = raw_path if raw_path.is_absolute() else (base_dir / raw_path)
    if source == "GENUINE" and is_inside(resolved, REPO_ROOT):
        errors.append(
            f"item {item_id}: snapshot lies inside the repository; "
            "keep genuine snapshots outside Git"
        )
    if not is_inside(resolved, base_dir):
        errors.append(f"item {item_id}: snapshot path must stay inside the dataset directory")
    if resolved.suffix.lower() != ".json":
        errors.append(f"item {item_id}: snapshot must be a .json file")
    if check_files and not resolved.is_file():
        errors.append(f"item {item_id}: snapshot file not found")


def _check_controls(
    item_id: str, item: dict[str, Any], w: int, h: int, errors: list[str]
) -> set[str]:
    controls = item.get("controls")
    ids: set[str] = set()
    if not isinstance(controls, list):
        errors.append(f"item {item_id}: controls must be a list")
        return ids
    for i, c in enumerate(controls):
        where = f"item {item_id}: controls[{i}]"
        if not isinstance(c, dict):
            errors.append(f"{where} must be an object")
            continue
        cid = c.get("id")
        if not _nonempty_str(cid):
            errors.append(f"{where}.id is required")
        elif cid in ids:
            errors.append(f"{where}.id is duplicated")
        else:
            ids.add(cid)
        _check_box(c.get("box"), w, h, where, errors)
        if c.get("kind") not in CONTROL_KINDS:
            errors.append(f"{where}.kind must be one of {sorted(CONTROL_KINDS)}")
        if not isinstance(c.get("a11y_node"), bool):
            errors.append(f"{where}.a11y_node must be true or false")
        label = c.get("label")
        if label is not None and not isinstance(label, str):
            errors.append(f"{where}.label must be a string or null")
    return ids


def _check_text_lines(
    item_id: str, item: dict[str, Any], w: int, h: int, errors: list[str]
) -> None:
    lines = item.get("text_lines", [])
    if not isinstance(lines, list):
        errors.append(f"item {item_id}: text_lines must be a list")
        return
    for i, line in enumerate(lines):
        where = f"item {item_id}: text_lines[{i}]"
        if not isinstance(line, dict):
            errors.append(f"{where} must be an object")
            continue
        if not _nonempty_str(line.get("text")):
            errors.append(f"{where}.text is required")
        if line.get("script") not in SCRIPTS:
            errors.append(f"{where}.script must be one of {sorted(SCRIPTS)}")
        _check_box(line.get("box"), w, h, where, errors)


def _check_target(item_id: str, target: Any, control_ids: set[str], errors: list[str]) -> None:
    where = f"item {item_id}: target"
    if target is None:
        return
    if not isinstance(target, dict):
        errors.append(f"{where} must be an object or null")
        return
    if not _nonempty_str(target.get("label")):
        errors.append(f"{where}.label is required")
    cid = target.get("control_id")
    if cid is not None and cid not in control_ids:
        errors.append(f"{where}.control_id does not name a control of this item")


def validate_item(item: Any, index: int, base_dir: Path, check_files: bool) -> list[str]:
    errors: list[str] = []
    if not isinstance(item, dict):
        return [f"items[{index}] must be an object"]
    raw_id = item.get("id")
    item_id = raw_id if _nonempty_str(raw_id) else f"#{index}"
    if item.get("source") not in SOURCES:
        errors.append(f"item {item_id}: source must be GENUINE or SYNTHETIC")
    w, h = item.get("width"), item.get("height")
    if not (_is_int(w) and _is_int(h) and 0 < w <= MAX_SIDE_PX and 0 < h <= MAX_SIDE_PX):
        errors.append(f"item {item_id}: width and height must be positive integers")
        return errors
    langs = item.get("languages")
    if not (isinstance(langs, list) and langs and all(x in LANGUAGES for x in langs)):
        errors.append(
            f"item {item_id}: languages must be a non-empty subset of {sorted(LANGUAGES)}"
        )
    cats = item.get("categories", [])
    if not (isinstance(cats, list) and all(x in CATEGORIES for x in cats)):
        errors.append(f"item {item_id}: categories must be a subset of {sorted(CATEGORIES)}")
    if item.get("source") == "GENUINE":
        for key in ("device", "android_version", "app_package", "app_version"):
            if not _nonempty_str(str(item.get(key) or "")):
                errors.append(f"item {item_id}: {key} is required for GENUINE items")
        _check_review(item_id, item.get("review"), errors)
    _check_image(item_id, item, base_dir, check_files, errors)
    _check_snapshot(
        item_id,
        item,
        source=item.get("source"),
        base_dir=base_dir,
        check_files=check_files,
        errors=errors,
    )
    _check_text_lines(item_id, item, w, h, errors)
    control_ids = _check_controls(item_id, item, w, h, errors)
    _check_target(item_id, item.get("target"), control_ids, errors)
    return errors


def validate_manifest(data: Any, manifest_path: Path, check_files: bool = False) -> list[str]:
    """Returns every rule violation; an empty list means the manifest is valid."""
    if not isinstance(data, dict):
        return ["manifest must be a JSON object"]
    errors: list[str] = []
    if data.get("schema_version") != SCHEMA_VERSION:
        errors.append(f"schema_version must be {SCHEMA_VERSION}")
    if not _nonempty_str(data.get("dataset_id")):
        errors.append("dataset_id is required")
    items = data.get("items")
    if not isinstance(items, list) or not items:
        errors.append("items must be a non-empty list")
        return errors
    seen: set[str] = set()
    for i, item in enumerate(items):
        iid = item.get("id") if isinstance(item, dict) else None
        if _nonempty_str(iid):
            if iid in seen:
                errors.append(f"item {iid}: id is duplicated")
            seen.add(iid)
        errors.extend(validate_item(item, i, manifest_path.parent, check_files))
    has_genuine = any(isinstance(it, dict) and it.get("source") == "GENUINE" for it in items)
    if has_genuine and is_inside(manifest_path, REPO_ROOT):
        errors.append("a manifest with GENUINE items must be stored outside the repository")
    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate a perception evaluation manifest.")
    parser.add_argument("manifest", type=Path)
    parser.add_argument(
        "--check-files", action="store_true", help="also require GENUINE image files to exist"
    )
    args = parser.parse_args(argv)
    try:
        data = json.loads(args.manifest.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        print(f"cannot read manifest: {type(exc).__name__}", file=sys.stderr)
        return 2
    errors = validate_manifest(data, args.manifest, check_files=args.check_files)
    for e in errors:
        print(e)
    print("OK" if not errors else f"INVALID: {len(errors)} problem(s)")
    return 0 if not errors else 1


if __name__ == "__main__":
    sys.exit(main())
