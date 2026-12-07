"""Summarize Saarthi stage latencies (p50, p95, max) from logs/latency.jsonl."""
from __future__ import annotations

import argparse
import json
import math
import os
import sys
from collections import defaultdict
from pathlib import Path
from typing import Any


def _percentile(sorted_vals: list[float], pct: float) -> float:
    """Return linear-interpolated percentile (0..100) for non-empty sorted values."""
    if not sorted_vals:
        return 0.0
    if len(sorted_vals) == 1:
        return round(sorted_vals[0], 2)
    rank = (pct / 100.0) * (len(sorted_vals) - 1)
    lo = math.floor(rank)
    hi = math.ceil(rank)
    frac = rank - lo
    val = sorted_vals[lo] + (sorted_vals[hi] - sorted_vals[lo]) * frac
    return round(val, 2)


def summarize_latency_log(log_path: str | Path) -> dict[str, dict[str, float | int]]:
    """Aggregate per-stage count, min, mean, p50, p95, max latency in milliseconds."""
    path = Path(log_path)
    buckets: dict[str, list[float]] = defaultdict(list)
    if path.exists():
        for raw in path.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if not line:
                continue
            try:
                row: dict[str, Any] = json.loads(line)
            except json.JSONDecodeError:
                continue
            stage = row.get("stage")
            ms = row.get("ms")
            if isinstance(stage, str) and isinstance(ms, (int, float)):
                buckets[stage].append(float(ms))

    summary: dict[str, dict[str, float | int]] = {}
    for stage, vals in sorted(buckets.items()):
        ordered = sorted(vals)
        summary[stage] = {
            "count": len(ordered),
            "min_ms": round(ordered[0], 2),
            "mean_ms": round(sum(ordered) / len(ordered), 2),
            "p50_ms": _percentile(ordered, 50.0),
            "p95_ms": _percentile(ordered, 95.0),
            "max_ms": round(ordered[-1], 2),
        }
    return summary


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Report Saarthi per-stage p50/p95/max latencies.")
    parser.add_argument(
        "--log",
        default=os.environ.get("LATENCY_LOG", "backend/logs/latency.jsonl"),
        help="Path to text-free JSONL latency log.",
    )
    parser.add_argument("--json", action="store_true", help="Emit raw JSON summary.")
    args = parser.parse_args(argv)

    summary = summarize_latency_log(args.log)
    if args.json:
        print(json.dumps(summary, indent=2))
        return 0

    if not summary:
        print(f"No latency samples found in {args.log}")
        return 0

    print(f"Latency report ({args.log}):")
    print(f"{'stage':<18} {'count':>6} {'p50_ms':>9} {'p95_ms':>9} {'max_ms':>9}")
    for stage, stats in summary.items():
        print(
            f"{stage:<18} {stats['count']:>6} "
            f"{stats['p50_ms']:>9.2f} {stats['p95_ms']:>9.2f} {stats['max_ms']:>9.2f}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
