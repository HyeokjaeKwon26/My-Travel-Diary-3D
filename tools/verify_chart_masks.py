"""Check the raw output of ChartAndroidTest. See docs/VERIFICATION_6_0.md."""
import csv
from pathlib import Path
import re
import sys

import numpy as np
from PIL import Image


ROOT = Path(__file__).resolve().parents[1]
THEMES = ("original", "mini", "scroll", "atlas", "realm", "pixel")
AREAS = ("bay", "island", "alps", "canyon", "amazon", "delta", "dateline", "polar")


def palette():
    source = (ROOT / "app/src/main/java/com/traveler/feature/map/JourneyTheme.kt").read_text(
        encoding="utf-8-sig"
    )
    result = {}
    for theme in THEMES:
        block = source.split('("' + theme + '",', 1)[1]
        colors = re.findall(r"0xff([0-9a-f]{6})", block)[:2]
        result[theme] = [np.array(list(bytes.fromhex(rgb)), dtype=np.float32) for rgb in colors]
    return result


def coverage(path, land, water):
    """Project antialiased colors onto the palette's water-to-land vector."""
    with Image.open(path) as image:
        if image.size != (480, 320) or image.convert("RGBA").getchannel("A").getextrema() != (255, 255):
            raise ValueError(f"Incomplete image: {path.name}")
        pixels = np.array(image.convert("RGB"), dtype=np.float32)
    ratio = np.sum((pixels - water) * (land - water), axis=2) / np.sum((land - water) ** 2)
    return np.clip(ratio, 0.0, 1.0)


def mismatches(a, b):
    """Count confident pixels whose counterpart and four neighbors all disagree."""
    pad = np.pad(b, 1, mode="edge")
    neighbors = [b, pad[:-2, 1:-1], pad[2:, 1:-1], pad[1:-1, :-2], pad[1:-1, 2:]]
    low, high = np.minimum.reduce(neighbors), np.maximum.reduce(neighbors)
    return int(((a > .65) & (high < .35)).sum() + ((a < .35) & (low > .65)).sum())


def rows(path):
    with path.open(encoding="utf-8-sig", newline="") as file:
        return list(csv.DictReader(file))


def analyse(folder):
    colors = palette()
    results = []
    for area in AREAS:
        base = coverage(folder / f"{area}-original.png", *colors["original"])
        for theme in THEMES:
            trial = coverage(folder / f"{area}-{theme}.png", *colors[theme])
            unmatched = max(mismatches(trial, base), mismatches(base, trial))
            error = float(np.abs(trial - base).mean())
            results.append((area, theme, unmatched, round(error, 7)))

    with (folder / "coast-analysis.csv").open("w", newline="", encoding="utf8") as file:
        table = csv.writer(file)
        table.writerow(("area", "theme", "unmatched", "meanAbsCoverageError"))
        table.writerows(results)
    if any(unmatched or error >= .01 for _, _, unmatched, error in results):
        raise ValueError("Boundary check failed. See coast-analysis.csv")

    frames = rows(folder / "motion.csv")
    expected = {(rate, frame) for rate in (1, 4, 8) for frame in range(36)}
    if {(int(row["rate"]), int(row["frame"])) for row in frames} != expected or len(frames) != 108:
        raise ValueError("Incomplete playback run")
    if any(int(row["distinctSamples"]) <= 3 for row in frames):
        raise ValueError("Possible blank frame")
    bounds = rows(folder / "boundaries.csv")
    if len(bounds) != 48 or any(int(row["interiorDifferences"]) for row in bounds):
        raise ValueError("Missing masks or detected land/water swaps")
    print(f"{len(frames)} frames, {len(results)} masks, worst mean error {max(r[3] for r in results)}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python tools/verify_chart_masks.py <chart-results>")
    analyse(Path(sys.argv[1]))
