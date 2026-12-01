#!/usr/bin/env python3
"""Report GC and summary HTTP counter deltas between measurement snapshots."""

import re
import sys
from pathlib import Path

before_path, after_path, size, round_number = sys.argv[1:5]


def read_snapshot(path: str) -> dict[str, float]:
    metrics: dict[str, float] = {}
    for line in Path(path).read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        # The summary URI label itself contains braces: {roomId}.
        match = re.match(r'^([a-zA-Z_:][a-zA-Z0-9_:]*)\{(.*)\}\s+([-+0-9.eE]+)$', line)
        if not match:
            continue
        name, labels, raw_value = match.groups()
        is_gc = name.startswith("jvm_gc_pause_seconds_")
        is_summary_http = (
            name == "http_server_requests_seconds_count"
            and 'uri="/api/rooms/{roomId}/summary"' in labels
        )
        if is_gc or is_summary_http:
            metrics[f"{name}{{{labels}}}"] = float(raw_value)
    return metrics


before = read_snapshot(before_path)
after = read_snapshot(after_path)
print(f"size={size} round={round_number}")
print("Counter deltas cover only the interval between the two snapshots.")
for key in sorted(set(before) | set(after)):
    delta = after.get(key, 0.0) - before.get(key, 0.0)
    print(f"{key}\t{delta:.6f}")
