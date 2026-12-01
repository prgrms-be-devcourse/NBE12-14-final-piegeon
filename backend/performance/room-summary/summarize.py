#!/usr/bin/env python3
"""Print per-round room summary latency, throughput, and check failure rate."""

import json
import statistics
from pathlib import Path

RESULTS = Path(__file__).parent / "results"


def main() -> None:
    print("changes | run | p95_ms | req_per_second | failed_requests | check_failure_rate")
    for size in (100, 1_000, 10_000, 50_000):
        rows = []
        for run in (1, 2, 3):
            metrics = json.loads(
                (RESULTS / f"summary-{size}-run{run}.json").read_text()
            )["metrics"]
            requests = metrics["summary_requests"]["count"]
            failures = metrics.get("summary_failures", {}).get("count", 0)
            checks = metrics["checks"]
            check_failure_rate = checks["fails"] / (checks["passes"] + checks["fails"])
            p95 = metrics["http_req_duration"]["p(95)"]
            throughput = requests / 120
            rows.append((p95, throughput, failures / requests if requests else 1))
            print(
                f"{size} | {run} | {p95:.2f} | {throughput:.2f} | "
                f"{failures}/{requests} | {check_failure_rate:.2%}"
            )
        medians = tuple(statistics.median(row[i] for row in rows) for i in range(3))
        print(
            f"{size} | median | {medians[0]:.2f} | {medians[1]:.2f} | "
            f"0/— | {medians[2]:.2%}"
        )


if __name__ == "__main__":
    main()
