"""U3 font coverage gate: every Tamil / Devanagari / Latin character used in app strings must exist
in the bundled Noto font for its script (else users see tofu boxes).

Scans mobile/lib/**/*.dart and the Kotlin overlay sources. Requires fontTools (`pip install fonttools`).
Usage: python scripts/check_font_coverage.py   (exit 1 on missing glyphs)
"""
from __future__ import annotations

import pathlib
import sys

from fontTools.ttLib import TTFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
FONTS = ROOT / "mobile" / "assets" / "fonts"
SOURCES = [ROOT / "mobile" / "lib", ROOT / "mobile" / "android" / "app" / "src" / "main" / "kotlin"]

SCRIPTS = {
    "Tamil": ((0x0B80, 0x0BFF), ["NotoSansTamil-Regular.ttf", "NotoSansTamil-Bold.ttf"]),
    "Devanagari": ((0x0900, 0x097F), ["NotoSansDevanagari-Regular.ttf", "NotoSansDevanagari-Bold.ttf"]),
    "Latin": ((0x0020, 0x024F), ["NotoSans-Regular.ttf", "NotoSans-Bold.ttf"]),
}


def main() -> int:
    used: dict[str, set[str]] = {k: set() for k in SCRIPTS}
    for base in SOURCES:
        for path in list(base.rglob("*.dart")) + list(base.rglob("*.kt")):
            for ch in path.read_text(encoding="utf-8"):
                cp = ord(ch)
                for name, ((lo, hi), _) in SCRIPTS.items():
                    if lo <= cp <= hi:
                        used[name].add(ch)
    failures = 0
    for name, (_, files) in SCRIPTS.items():
        for f in files:
            cmap = TTFont(FONTS / f).getBestCmap()
            missing = sorted(c for c in used[name] if ord(c) not in cmap)
            status = "OK " if not missing else "MISSING"
            print(f"{status} {f}: {len(used[name])} chars used" + (f", missing {missing}" if missing else ""))
            failures += bool(missing)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
