"""Compare matching Android rendering probes with -e auditLabels true.

Use regionalDrive with -e fixedMaps true for GLES pixel parity. The live
renderer fades in background tiles against real time. Compare label names,
not exact pixels, across live GLES runs. Pass the pulled CSV directories as
arguments; no device or access to personal trips is needed.
"""
import argparse
import csv
from pathlib import Path


def load(folder, filename, keys, expected):
    with (folder / filename).open(encoding="utf-8", newline="") as stream:
        rows = list(csv.DictReader(stream))
    indexed = {tuple(row[key] for key in keys): row for row in rows}
    if len(indexed) != expected or len(rows) != expected:
        raise ValueError(f"{folder}/{filename} incomplete or duplicate frames")
    return indexed


def compare(before, after, filename, keys, size, fields):
    a, b = [load(folder, filename, keys, size) for folder in (before, after)]
    if a.keys() != b.keys():
        raise ValueError(f"Different frame samples in {filename}")
    for field in fields:
        if not any(int(row[field]) for row in a.values()):
            raise ValueError(f"{field} absent. Re-run the instrumented tests with auditLabels=true")
        changed = [k for k in a if a[k][field] != b[k][field]]
        if changed:
            raise ValueError(f"{filename} {field} changed in {len(changed)} frames, first {changed[0]}")
    print(f"OK {filename} {size} frames {', '.join(fields)}")


def check_channels(pair, tolerance):
    # Only requested for the explicitly captured GLES buffers. Do not use a
    # downsample, a mean threshold or a screenshot comparison to hide missing edges.
    import zlib
    import numpy as np

    if not 0 <= tolerance <= 2:
        raise ValueError("Expected an explicit 8-bit RGB tolerance between 0 and 2")
    tables = [load(p, "regional.csv", ("extent", "frame"), 108) for p in pair]
    worst = different = samples = squared = 0
    for extent, index in tables[0]:
        frames = []
        for folder, table in zip(pair, tables):
            frame = (folder / "raw" / f"{extent}-{index}.rgba").read_bytes()
            if len(frame) != 540*1158*4 or zlib.crc32(frame) != int(table[extent, index]["rgba"]):
                raise ValueError(f"Invalid buffer {folder} {extent} {index}")
            frames.append(np.frombuffer(frame, dtype=np.uint8).reshape(-1, 4))
        delta = np.abs(frames[0].astype(np.int16) - frames[1])
        if delta[:, 3].any():
            raise ValueError(f"Alpha changed in {extent} {index}")
        worst = max(worst, int(delta.max()))
        different += int(np.any(delta, axis=1).sum())
        squared += int(np.square(delta, dtype=np.int32).sum())
        samples += len(delta)
    print(f"GLES {samples} pixels, {different} changed, max RGB {worst}, "
          f"RMSE {(squared / (samples * 3)) ** .5:.4f}, alpha identical")
    if worst > tolerance:
        raise ValueError(f"GLES channel error {worst} exceeds {tolerance}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--fixed-gles", nargs=2, type=Path, metavar=("REF", "NEW"))
    parser.add_argument("--raw-rgb-tolerance", type=int,
                        help="Compare all fixedMaps rawFrames=true captures with NumPy (0..2)")
    args = parser.parse_args()
    if args.raw_rgb_tolerance is not None and not args.fixed_gles:
        parser.error("Raw GLES comparison needs --fixed-gles")
    pair = (args.reference, args.candidate)
    compare(*pair, "coverage.csv", ("film", "span", "frame"), 576, ("count", "signature"))
    compare(*pair, "frames.csv", ("round", "index", "seconds"), 144, ("rgba",))
    live = ("count", "labels")
    if args.fixed_gles:
        fields = (*live, "rgba") if args.raw_rgb_tolerance is None else live
        compare(*args.fixed_gles, "regional.csv", ("extent", "frame"), 108, fields)
        if args.raw_rgb_tolerance is not None:
            check_channels(args.fixed_gles, args.raw_rgb_tolerance)
    else:
        live += ("rgba",)
    compare(*pair, "regional.csv", ("extent", "frame"), 108, live)


if __name__ == "__main__":
    main()
