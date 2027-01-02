"""Compare visible label sets at matched frames. Usage: python tools/check_replay_names.py BASELINE CANDIDATE
Input directories are pulled from externalFilesDir/regional after running ChartAndroidTest#regionalDrive
with auditLabels=true. Run the same instrumentation APK on both app builds. Synthetic data only.
"""
import csv
from collections import defaultdict
from pathlib import Path
import sys

def read_frames(folder):
    frames = defaultdict(list)
    for line in (Path(folder)/"names.tsv").read_text(encoding="utf-8").splitlines():
        size, i, names = line.split("\t")
        if len(frames[size]) != int(i):
            raise ValueError("Missing or repeated frame")
        frames[size].append(set(names.split("|")) if names else set())
    with (Path(folder)/"regional.csv").open(encoding="utf-8") as src:
        log = list(csv.DictReader(src))
    if sum(map(len,frames.values())) != len(log) or len(frames) != 3:
        raise ValueError("Incomplete regional drive")
    for row in log:
        count = len(frames[row["extent"]][int(row["frame"])])
        if count != int(row["count"]) or not count:
            raise ValueError("Empty frame or count mismatch")
    return frames

def measure(frames):
    visible = changes = flashes = 0
    for group in frames.values():
        visible += sum(map(len,group))
        changes += sum(len(a ^ b) for a,b in zip(group,group[1:]))
        for a,b,c in zip(group,group[1:],group[2:]):
            flashes += len((a & c) - b) + len(b - (a | c))
    return visible, changes, flashes

def compare(before, after):
    base = read_frames(before)
    current = read_frames(after)
    for group in (base,current):
        if any(len(v) != 36 for v in group.values()) or base.keys() != current.keys():
            raise ValueError("Expected three matched drives of 36 frames")
    old = measure(base)
    new = measure(current)
    print("Visible label occurrences, entries and exits, one-sample reversals")
    print("Baseline",old)
    print("Candidate",new)
    for key in base:
        print(key,measure({key:base[key]}),measure({key:current[key]}))
    # Guard against a false improvement from simply dropping the local name layer.
    if new[0] < .97 * old[0] or new[1] > old[1] or new[2] > old[2]:
        raise SystemExit("Investigate label coverage or instability before shipping")
    return old,new

if __name__ == "__main__":
    compare(*sys.argv[1:])
