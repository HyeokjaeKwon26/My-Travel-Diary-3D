"""Build using GeoNames allCountries.zip (CC BY 4.0, https://www.geonames.org/).
Usage: python tools/build_landmark_index.py allCountries.zip
Store independently compressed geographic cells; phones only inflate nearby cells.
"""
import collections
import gzip
import math
import pathlib
import re
import struct
import sys
import zipfile

KINDS = {
    "falls": "FLLS",
    "shore": "BCH",
    "peak": "PK MT VOLC GLCR",
    "nature": "CAVE CNYN PRKN",
    "park": "PRK GDN ZOO",
    "bridge": "BDG",
    "tower": "TOWR",
    "heritage": "PAL CSTL HSTS ANS RUIN MNMT ARCH SHRN TMPL MSTY",
    "gallery": "MUS OBS STDM",
    "lake": "LK",
    "island": "ISL"
}
kinds = {code: kind for kind, codes in KINDS.items() for code in codes.split()}
# Extra display names for common viewpoints, including subjects offshore.
special = [
    (35.153,129.128,"bridge","광안대교","Gwangan Bridge","KR"),
    (35.1531,129.1186,"shore","광안리해수욕장","Gwangalli Beach","KR"),
    (35.1587,129.1604,"shore","해운대해수욕장","Haeundae Beach","KR"),
    (37.5796,126.977,"heritage","경복궁","Gyeongbokgung","KR"),
    (37.5512,126.9882,"tower","남산서울타워","N Seoul Tower","KR"),
    (35.3606,138.7274,"peak","富士山","Mount Fuji","JP"),
    (34.9949,135.785,"heritage","清水寺","Kiyomizu-dera","JP"),
    (48.8583,2.2945,"tower","Tour Eiffel","Eiffel Tower","FR"),
    (41.8902,12.4922,"heritage","Colosseo","Colosseum","IT"),
    (45.9763,7.6586,"peak","Matterhorn","Matterhorn","CH"),
    (43.0962,-79.0377,"falls","Niagara Falls","Niagara Falls","CA")
]
def build(lines, target):
    cells = collections.defaultdict(list)
    countries = set()
    def add(lat, lon, kind, name, alias, country, weight):
        cell = min(179,math.floor(lat)+90)*360 + min(359,math.floor(lon)+180)
        if not (0 <= cell < 64800) or not name.strip(): return
        countries.add(country)
        cells[cell].append(f"{lat:.5f}\t{lon:.5f}\t{kind}\t{name[:96]}\t{alias[:96] if alias != name else ''}\t{weight}\n")
    for row in special: add(*row, 99)
    for line in lines:
        d = line.decode("utf8").split("\t")
        code = d[7]
        if code not in kinds or not d[8]: continue
        aliases = d[3].split(",") if d[3] else []
        if code in ("MT","ISL","LK","PRK","TOWR","BDG","MSTY","SHRN","RUIN") and len(aliases) < 2: continue
        if code == "TOWR" and re.search(r"transmitter|radio |mast | antenna|\([AF]M\)",d[1],re.I):continue
        add(float(d[4]),float(d[5]),kinds[code],d[1],d[2],d[8],min(90,len(aliases)))
    with target.open("wb") as out:
        out.write(b"MTD1"+bytes(4*64801))
        offsets = []
        for key in range(64800):
            offsets.append(out.tell())
            if key in cells: out.write(gzip.compress("".join(cells[key]).encode(),compresslevel=6,mtime=0))
        offsets.append(out.tell())
        out.seek(4)
        out.write(struct.pack(">64801I",*offsets))
    print(sum(map(len,cells.values())),len(countries),len(cells),target.stat().st_size)

if __name__ == "__main__":
    with zipfile.ZipFile(sys.argv[1]).open("allCountries.txt") as source:
        build(source, pathlib.Path(__file__).resolve().parents[1]/"app/src/main/assets/world.gaz")
