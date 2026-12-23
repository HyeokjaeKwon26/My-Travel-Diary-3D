"""Read local Android test reports. No image, route or file name is emitted."""
import argparse
import csv
import json
import math
import re
import statistics
import unicodedata
from pathlib import Path

def album(path):
    def norm(x):
        return ''.join(c for c in unicodedata.normalize("NFKD", x.lower()) if c.isalnum()).replace("nationalmemorial","")
    groups = re.split("^run\\t",path.read_text(encoding="utf-8-sig"),flags=re.M)[1:]
    if not groups:
        raise ValueError("missing album run")
    results, selections, truth = [], [], None
    for group in groups:
        header,*rows = group.splitlines()
        _,ms,n,reused,_ = map(int,header.split("\t"))
        photos=[x.split("\t") for x in rows if x.startswith("photo\t")]
        profiles={x.split("\t")[1]:x.split("\t")[-1].split(",") for x in rows if x.startswith("cut\t")}
        cuts=[profiles[key] for key in ("SHORT","STANDARD","FULL_STORY")]
        labels=[norm(x[1]) for x in photos]
        if truth is not None and truth!=labels:
            raise ValueError("different reference labels between runs")
        truth=labels
        if n!=36 or len(photos)!=36 or len(profiles)!=3 or any("p-0-0" not in x for x in cuts):
            raise ValueError("expected 28 landmarks, 8 controls, 3 profiles with pinned cover")
        correct=[r for r in photos[:28] if norm(r[1])==norm(r[2])]
        results.append(dict(ms=ms,inputs=n,duplicates=reused,correct=len(correct),
            gps_aided=sum(r[9]=="true" for r in correct),
            wrong=sum(r[2]!="-" and r not in correct for r in photos[:28]),
            false_positive=sum(r[2]!="-" for r in photos[28:]),
            selected=list(map(len,cuts)),stops=[len({int(x.split("-")[1])//4 for x in cut}) for cut in cuts]))
        selections.append(cuts)
    return results,selections,truth

def motion(paths):
    first,values,blank=[],[],0
    for path in paths:
        rows=list(csv.DictReader(path.read_text(encoding="utf-8-sig").splitlines()))
        if [(int(r["rate"]),int(r["frame"])) for r in rows] != [(speed,i) for speed in (1,4,8) for i in range(36)]:
            raise ValueError("invalid frame order")
        if any(not math.isfinite(float(r["ms"])) or float(r["ms"])<0 for r in rows):
            raise ValueError("expected complete 108-frame sweep")
        first.append(round(float(rows[0]["ms"]),2))
        values.extend(float(r["ms"]) for r in rows)
        blank+=sum(int(r["distinctSamples"])<=3 for r in rows)
    return dict(frames=len(values),empty=blank,first_ms=first,median_ms=round(statistics.median(values),2),
                p95_ms=round(sorted(values)[math.ceil(len(values)*.95)-1],2))

def android_cases(path):
    """AndroidJUnitRunner counts assumptions in OK. Require an executed dot per case."""
    text=path.read_text(encoding="utf-8-sig")
    total=re.findall(r"OK \((\d+) tests?\)",text)
    groups={}
    for name,cases in re.findall(r"^com\.traveler\.([\w.]+):([.]*)$",text,re.M):
        groups[name]=groups.get(name,0)+len(cases)
    if len(total)!=1 or not groups or sum(groups.values())!=int(total[0]):
        raise ValueError("Android report incomplete, failed or skipped at least one case")
    return groups

if __name__=="__main__":
    cli=argparse.ArgumentParser()
    cli.add_argument("album",type=Path)
    cli.add_argument("--baseline",type=Path)
    cli.add_argument("--motion",nargs="+",type=Path)
    cli.add_argument("--tests",type=Path,help="optional raw am instrument -w transcript")
    args=cli.parse_args()
    runs,cuts,truth=album(args.album)
    result=dict(analysis=runs,stable=all(x==cuts[0] for x in cuts))
    if args.tests:
        result["android"]=android_cases(args.tests)
    if args.baseline:
        before,old,old_truth=album(args.baseline)
        if old_truth!=truth or before[0]["inputs"]!=runs[0]["inputs"]:
            raise ValueError("different reference albums")
        result["matching_profiles"]=[a==b for a,b in zip(old[0],cuts[0])]
    if args.motion:
        result["motion"]=motion(args.motion)
    print(json.dumps(result,indent=2))
