"""Build small offline street samples, not a cache of any user's itinerary.
Original tiles from OpenFreeMap / OpenMapTiles / OpenStreetMap contributors (ODbL).
Only the two public city centres below. Run from the repository root.
"""
from pathlib import Path
import gzip, math, subprocess, time
from concurrent.futures import ThreadPoolExecutor

SOURCE = 'https://tiles.openfreemap.org/planet/20261227_080001_pt'
DEST = Path('app/src/main/assets/streets')
# Fixed public bounding boxes, west, south, east, north.
CENTRES = [(-74.017, 40.698, -73.958, 40.800), (126.96, 37.55, 126.995, 37.58)]


def xy(lon, lat, z):
    n = 2 ** z
    return (int((lon+180)/360*n), int((1-math.asinh(math.tan(math.radians(lat)))/math.pi)*n/2))


def keys():
    for west, south, east, north in CENTRES:
        for z in (12, 13, 14):
            x0, y0 = xy(west, north, z)
            x1, y1 = xy(east, south, z)
            # Parent ring covers oblique camera edges and the transition to terrain.
            pad = 1 if z in (12, 13) else 0
            # A close view can straddle four columns even in a narrow extract.
            # Keep a complete neighbourhood at the centre on both axes.
            if z == 14:
                cx, cy = xy((west + east) * .5, (south + north) * .5, z)
                x0, x1 = min(x0, cx - 1), max(x1, cx + 2)
                y0, y1 = min(y0, cy - 1), max(y1, cy + 2)
            for y in range(y0-pad, y1+pad+1):
                for x in range(x0-pad, x1+pad+1):
                    yield z, x, y


def fetch(key):
    z, x, y = key
    target = DEST / f'{z}-{x}-{y}.mvt.gz'
    if target.exists():
        return
    time.sleep(0.15)
    raw = subprocess.check_output(['curl', '-fsS', '--retry', '2', '--max-time', '30',
                                   '--compressed', f'{SOURCE}/{z}/{x}/{y}.pbf'])
    if not 0 < len(raw) <= 3145728 or raw[0] != 26:
        raise ValueError(key)
    target.write_bytes(gzip.compress(raw, compresslevel=7, mtime=0))


if __name__ == '__main__':
    DEST.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(max_workers=2) as pool:
        list(pool.map(fetch, keys()))
    print(sum(1 for _ in keys()), sum(p.stat().st_size for p in DEST.glob('*.mvt.gz')))
