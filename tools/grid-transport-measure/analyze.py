#!/usr/bin/env python3
"""Summarize Grid transport measurement CSV logs.

Usage: python analyze.py phone.csv [pc.csv ...]
CSV columns: transport,bytes,ms,mbps,status,error
Prints median ms and Mbps per (transport, bytes), ok rows only,
plus failure counts. Medians, not means: one stalled run must not
move the threshold decision.
"""
import csv
import statistics
import sys
from collections import defaultdict

groups = defaultdict(list)
failures = defaultdict(int)
for path in sys.argv[1:]:
    with open(path, newline="") as f:
        for row in csv.DictReader(f):
            key = (row["transport"], int(row["bytes"]))
            if row["status"] == "ok":
                groups[key].append((float(row["ms"]), float(row["mbps"])))
            else:
                failures[key] += 1

print(f"{'transport':<10} {'bytes':>9} {'runs':>5} {'median ms':>10} {'median Mbps':>12} {'fail':>5}")
for (transport, nbytes) in sorted(groups):
    runs = groups[(transport, nbytes)]
    print(
        f"{transport:<10} {nbytes:>9} {len(runs):>5} "
        f"{statistics.median(r[0] for r in runs):>10.1f} "
        f"{statistics.median(r[1] for r in runs):>12.3f} "
        f"{failures[(transport, nbytes)]:>5}"
    )
