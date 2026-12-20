"""Build a supplementary GeoNames index for landmark confirmation only.

Usage: python tools/build_architecture_index.py allCountries.zip directory_of_region_models
Source: GeoNames CC BY 4.0. The regional model vocabularies only filter which
hotels to include. All stored coordinates and names come from GeoNames.
"""
from collections import defaultdict, Counter
from pathlib import Path
import gzip
import math
import struct
import sys
from zipfile import ZipFile

def build(geonames, models, destination):
    hotel_names = set()
    for model in sorted(models.glob("*.tflite")):
        with ZipFile(model) as archive:
            for label in archive.read("probability-labels-en.txt").decode().splitlines():
                tokens=label.casefold().split()
                for length in range(max(2, len(tokens)-3),len(tokens)+1):
                    key=" ".join(tokens[:length])
                    if len(key)>=10:
                        hotel_names.add(key)
    if not hotel_names:
        raise ValueError("No regional landmark labels")
    kinds={"BLDG":"building","ADMF":"civic","HSE":"building","GOVL":"civic",
           "HTL":"hotel","STDM":"stadium","CH":"church","CATH":"church"}
    cells=defaultdict(list)
    counts=Counter()
    with ZipFile(geonames) as archive, archive.open("allCountries.txt") as source:
        for line in source:
            if b"\tS\t" not in line:
                continue
            fields=line.decode("utf-8").split("\t",9)
            kind=kinds.get(fields[7])
            if not kind or fields[6]!="S" or not fields[8]:
                continue
            name,alias=fields[1:3]
            n=len(fields[3].split(",")) if fields[3] else 0
            if kind=="hotel":
                if not (name.casefold() in hotel_names or alias.casefold() in hotel_names):
                    continue
            elif n<4:
                continue
            if name.startswith("The ") and name[4:] in fields[3].split(","):
                alias=name[4:]
            lat,lon=map(float,fields[4:6])
            key=min(179,math.floor(lat)+90)*360+min(359,math.floor(lon)+180)
            if 0<=key<64800 and name.strip():
                cells[key].append(f"{lat:.5f}\t{lon:.5f}\t{kind}\t{name[:96]}\t{alias[:96] if alias!=name else ''}\t{min(90,n)}\n")
                counts[kind]+=1
    with destination.open("wb") as out:
        out.write(b"MTD1"+bytes(4*64801))
        offsets=[]
        for key in range(64800):
            offsets.append(out.tell())
            if key in cells:
                out.write(gzip.compress("".join(cells[key]).encode(),compresslevel=6,mtime=0))
        offsets.append(out.tell())
        out.seek(4)
        out.write(struct.pack(">64801I",*offsets))
    print(dict(counts),len(cells),destination.stat().st_size)

if __name__=="__main__":
    build(Path(sys.argv[1]),Path(sys.argv[2]),Path(__file__).resolve().parents[1]/"app/src/main/assets/architecture.gaz")
