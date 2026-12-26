"""Compare six paired ChartAndroidTest runs per version, using the same timing units."""
import argparse
import json
import statistics
from pathlib import Path

from measure_diary import motion


def compare(before, after):
    if len(set(path.resolve() for path in before + after)) != 12 or len(before) != 6 or len(after) != 6:
        raise ValueError("Expected six distinct files per build")
    result = {}
    for key, files in (("baseline", before), ("candidate", after)):
        run = motion(files)
        if run["frames"] != 648 or run["empty"]:
            raise ValueError(f"{key}: missing or blank frames")
        result[key] = dict(run, first_median_ms=round(statistics.median(run["first_ms"]), 3))
    metrics = ("first_median_ms", "p95_ms")
    result["delta_percent"] = {
        name: round((result["candidate"][name] / result["baseline"][name] - 1) * 100, 2)
        for name in metrics
    }
    # The caller orders baseline A1,A2 and candidate B1,B2 from each A-B-B-A group.
    # Keep the raw p95 for audit, but don't let one scheduling pause decide a release.
    a, b = [list(map(lambda p: motion([p]), paths)) for paths in (before, after)]
    first = [y["first_ms"][0] - x["first_ms"][0] for x,y in zip(a,b)]
    tails = [y["p95_ms"] - x["p95_ms"] for x,y in zip(a,b)]
    limit_first = max(result["baseline"]["first_median_ms"] * 0.05,
                      40 if result["baseline"]["first_median_ms"] >= 400 else 4)
    limit_p95 = max(statistics.median(x["p95_ms"] for x in a) * .10, 3)
    result["paired"] = dict(first_ms=first, p95_ms=tails,
                            first_limit_ms=limit_first, p95_limit_ms=limit_p95)
    result["passed"] = (statistics.median(first) <= limit_first and
                        max(result["candidate"]["first_ms"]) <= max(result["baseline"]["first_ms"]) * 1.1 and
                        not (statistics.median(tails) > limit_p95 and sum(x > 0 for x in tails) >= 5))
    return result


if __name__ == "__main__":
    cli = argparse.ArgumentParser()
    cli.add_argument("--before", type=Path, nargs=6, required=True)
    cli.add_argument("--after", type=Path, nargs=6, required=True)
    args = cli.parse_args()
    report = compare(args.before, args.after)
    print(json.dumps(report, indent=2))
    if not report["passed"]:
        raise SystemExit("Paired timing regression. Investigate and rerun matched pairs.")
