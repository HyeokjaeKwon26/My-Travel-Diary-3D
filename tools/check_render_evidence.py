"""Compare paired 14.x/15.x emulator evidence without collecting private media.

Run with a JSON file containing old/new ordered arrays of motion CSV paths,
cold album TSV paths and (for 3D) startup CSV paths. All paths are relative to
the manifest. Versions come from dumpsys package after each installation.
"""
import argparse
import csv
import json
import statistics
from pathlib import Path

from measure_diary import album, motion


def compare(manifest):
    spec = json.loads(manifest.read_text(encoding="utf-8-sig"))
    if spec["edition"] not in ("2D", "3D") or spec["old"]["version"] == spec["new"]["version"]:
        raise ValueError("expected one edition and two versions")
    result = {"edition": spec["edition"]}
    reference = None
    cuts = []
    for arm in ("old", "new"):
        entry = spec[arm]
        runs = entry["runs"]
        if len(runs) != len(spec["old"]["runs"]) or len(runs) < 2:
            raise ValueError("at least two paired runs required")
        videos, detail, images = [], [], []
        for run in runs:
            videos.append(manifest.parent / run["motion"])
            if spec["edition"] == "3D":
                with (manifest.parent / run["startup"]).open(encoding="utf-8-sig") as src:
                    row, = csv.DictReader(src)
                frame = int(row["detailFrame"])
                if not 0 <= frame <= 35:
                    raise ValueError("late or missing detailed map")
                detail.append(frame)
            rows, selections, truth = album(manifest.parent / run["album"])
            if reference is None:
                reference = truth
            if truth != reference or len(rows) != 1:
                raise ValueError("single run on identical reference images required")
            images.extend(rows)
            cuts.extend(selections)
        aggregate = motion(videos)
        if aggregate["empty"]:
            raise ValueError("empty map frames")
        result[arm] = dict(version=entry["version"], motion=aggregate,
                          perRun=[motion([p]) for p in videos], detailFrames=detail,
                          album=images, median_ms=statistics.median(x["ms"] for x in images))
    result["sameCuts"] = [all(x[i] == cuts[0][i] for x in cuts) for i in range(3)]
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    print(json.dumps(compare(parser.parse_args().manifest), indent=2))
