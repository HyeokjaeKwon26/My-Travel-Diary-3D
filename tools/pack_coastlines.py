"""Build the bundled GSHHG land/water mask from the published charts-v1.0.0 files.

python tools/pack_coastlines.py PATH_TO_CHART_DIRECTORY
Input may be downloaded chart-000.mtc ... chart-255.mtc or verified 0.bin ... 255.bin.
No network or personal route data is used. See docs/BASEMAP_SOURCE.md.
"""
import gzip
import hashlib
from pathlib import Path
import struct
import sys
import zlib


def polygons(tile):
    cursor = 0
    while cursor < len(tile):
        start = cursor
        level, rings = struct.unpack_from(">BH", tile, cursor)
        cursor += 3
        for _ in range(rings):
            n, = struct.unpack_from(">I", tile, cursor)
            cursor += 4 + 8 * n
        if cursor > len(tile):
            raise ValueError("truncated chart")
        if level < 10:
            yield tile[start:cursor]


def build(folder, catalog, output):
    cells = [None] * 65536
    max_size = 0
    for line in catalog.read_text(encoding="utf-8").splitlines():
        key, _, size, _, digest = line.split()
        region = int(key)
        local = folder / f"{region}.bin"
        data = local.read_bytes() if local.exists() else gzip.decompress(
            (folder / f"chart-{region:03d}.mtc").read_bytes())
        if (len(data) != int(size) or hashlib.sha256(data).hexdigest() != digest
                or struct.unpack_from(">4sI", data) != (b"MTC6", region)):
            raise ValueError(f"Invalid source {key}")
        cursor = 8
        for i in range(256):
            length, = struct.unpack_from(">I", data, cursor)
            cursor += 4
            tile = b"".join(polygons(data[cursor:cursor+length]))
            cursor += length
            x = (region % 16) * 16 + i % 16
            y = (region // 16) * 16 + i // 16
            packed = zlib.compress(tile, 6) if tile else b""
            if packed and zlib.decompress(packed) != tile:
                raise ValueError("lossy compression")
            cells[y * 256 + x] = packed
            max_size = max(max_size, len(tile))
        if cursor != len(data):
            raise ValueError("trailing bytes")
    if None in cells or max_size > 4 * 1024 * 1024:
        raise ValueError("invalid coverage or cell size")
    offsets = [4 + 4 * (len(cells) + 1)]
    for cell in cells:
        offsets.append(offsets[-1] + len(cell))
    blob = b"MTC7" + struct.pack(">65537I", *offsets) + b"".join(cells)
    output.write_bytes(blob)
    print(len(blob), max_size, hashlib.sha256(blob).hexdigest())


if __name__ == "__main__":
    charts = Path(__file__).resolve().parents[1] / "app/src/main/assets/charts"
    build(Path(sys.argv[1]), charts / "index.tsv", charts / "earth.coast")
