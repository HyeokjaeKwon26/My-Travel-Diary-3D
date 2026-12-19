"""Recompute the paired timing summary. Run with Python 3.10 or newer."""
import csv
from pathlib import Path
from random import Random
from statistics import median


def report(group, rows):
    assert len(rows) == (32 if group == ("fresh_process", 36) else 16)
    pairs = []
    times = {"9.0.0": [], "10.0.0": []}
    for index in range(0, len(rows), 2):
        sample = {row["engine"]: int(row["elapsed_ms"]) for row in rows[index:index + 2]}
        assert sample.keys() == times.keys()
        for engine, ms in sample.items():
            times[engine].append(ms)
        pairs.append(round(100 * (sample["10.0.0"] / sample["9.0.0"] - 1), 3))

    rng = Random(1007)
    resamples = sorted(median(rng.choices(pairs, k=len(pairs))) for _ in range(10_000))
    before, after = map(median, times.values())
    print(f"{group[0]}, {group[1]} photos, {len(pairs)} pairs")
    print(f"  medians  {before:g} ms -> {after:g} ms ({100*(after/before-1):+.1f}%)")
    print(f"  paired   {median(pairs):+.1f}% [{resamples[249]:+.1f}%, {resamples[9749]:+.1f}%]")


if __name__ == "__main__":
    groups = {}
    with Path(__file__).with_name("analysis.csv").open(encoding="utf-8", newline="") as file:
        for row in csv.DictReader(file):
            if row["warmup"] != "0":
                continue
            key = row["test"], int(row["photos"])
            assert int(row["shared_copies"]) == key[1] - 36
            assert [int(row[name]) for name in ("short", "standard", "full_story")] == [15, 27, 27]
            assert int(row["landmark_correct"]) == (15 if row["engine"] == "9.0.0" else 19)
            groups.setdefault(key, []).append(row)
    assert len(groups) == 3
    for key, group in groups.items():
        report(key, group)
