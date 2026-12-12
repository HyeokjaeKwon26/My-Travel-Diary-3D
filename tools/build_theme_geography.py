"""Rebuild bundled relief and locality data with Python, numpy, Pillow, rasterio and scipy.
python tools/build_theme_geography.py CACHE app/src/main/assets
Use the archived GeoNames snapshots for byte-identical input. Supply --refresh for a new daily extract.
"""
from pathlib import Path
import hashlib, io, math, re, struct, sys, urllib.request, zipfile
import numpy as np
import rasterio
from scipy.ndimage import gaussian_filter
from PIL import Image

cache,out=map(Path,sys.argv[1:3])
cache.mkdir(parents=True,exist_ok=True)
def data(file,url,digest):
    path=cache/file
    if not path.is_file(): urllib.request.urlretrieve(url,path)
    sha=hashlib.file_digest(path.open("rb"),"sha256").hexdigest()
    if sha!=digest and not (file.endswith(".zip") and "--refresh" in sys.argv):
        raise ValueError("Snapshot changed: "+file+" "+sha)
    print(file,sha,flush=True)
    return path

def relief():
    # Continuous shaded relief. The horizontal derivative accounts for latitude.
    # Compute the halo before splitting the globe so no light seams occur between tiles.
    src=data("etopo.tif","https://www.ngdc.noaa.gov/mgg/global/relief/ETOPO2022/data/60s/60s_surface_elev_gtif/ETOPO_2022_v1_60s_N90W180_surface.tif","9d27d4b8ea8e76977e2988bca667d7c8fa68b927355feffcddd6b4875a7fd08e")
    tiles=[]
    def encode(a):
        buf=io.BytesIO()
        Image.fromarray(a).save(buf,"JPEG",quality=80,optimize=True)
        return buf.getvalue()
    with rasterio.open(src) as dem:
        assert dem.shape==(10800,21600)
        coarse=np.empty((1080,2160),np.uint8)
        for row in range(18):
            top=row*600
            h=dem.read(1,window=rasterio.windows.Window(0,top-24,21600,648),boundless=True,fill_value=0).astype("f")
            h=np.maximum(h,0)
            f=np.maximum(.28,np.cos(np.radians(90-(np.arange(top-24,top+624,dtype="f")+.5)/60)))[:,None]
            def shade(z,ex):
                dx=(np.roll(z,-1,1)-np.roll(z,1,1))*ex/f
                dy=(np.roll(z,-1,0)-np.roll(z,1,0))*ex
                return (dx*.72+dy*.69+.62)/np.sqrt(1+dx*dx+dy*dy)-.62
            direct=shade(h,.0037)
            broad=gaussian_filter(h,2.6,mode=("nearest","wrap"))
            result=128+direct*94+shade(broad,.008)*63+np.tanh((h-broad)/110)*27
            result=np.clip(np.rint(result[24:-24]),16,227).astype(np.uint8)
            coarse[row*60:(row+1)*60]=result.reshape(60,10,2160,10).mean((1,3))
            for t in np.hsplit(result,36):tiles.append(encode(t) if t.max()-t.min()>3 else b"")
    tiles.append(encode(coarse))
    dst=out/"environment/world.hshade"
    dst.parent.mkdir(parents=True,exist_ok=True)
    with dst.open("wb") as fp:
        fp.write(b"REL1"+struct.pack(">649I",*map(len,tiles)))
        for x in tiles: fp.write(x)
    print(dst,dst.stat().st_size,flush=True)

def towns():
    cells={}
    # Small transliteration corrections for names absent from the Korean aliases.
    jp={"Shinjuku":"신주쿠","Itabashi":"이타바시","Toshima":"도시마","Kita":"기타구","Nerima":"네리마","Shibuya":"시부야","Taito":"다이토","Suginami":"스기나미","Bunkyō":"분쿄","Setagaya":"세타가야","Chiyoda":"지요다","Minato":"미나토","Meguro":"메구로"}
    seen=set()
    for file,sha in [("cities500.zip","c23400cdb2ef881ab50db8b5fc05882f5df8c9fffc7898a7a604a09df957a80f"),("KR.zip","f74e8712e89939a673a12f68bd927504f4078115dbb85cf5ede5f2a36096c910")]:
        path=data(file,"https://download.geonames.org/export/dump/"+file,sha)
        for raw in zipfile.ZipFile(path).open(file.replace(".zip",".txt")):
            a=raw.decode().split("\t")
            lat,lon=map(float,a[4:6])
            if a[0] in seen or abs(lat)>=85 or abs(lon)>=180:continue
            pop=int(a[14] or 0)
            code=a[7]
            peak=code in ("MT","PK")
            korean=[n for n in a[3].split(",") if re.fullmatch("[가-힣 ]{2,25}",n)]
            if file=="KR.zip":
                if not korean or not (code in ("ADM2","ADM3") or (peak and int(a[16] or 0)>=300)):continue
            name=korean[0].replace(" ","") if korean else a[1]
            if a[8]=="JP" and 35.5<lat<35.9 and 139.4<lon<140: name=jp.get(a[1],name)
            # Aliases include historical names and are sorted alphabetically.
            if a[0]=="1835848" and "서울" in korean:name="서울"
            if name=="매복산" and "응복산" in korean:name="응복산"
            if code=="PPLC":score=247
            elif peak: score=min(179,76+int(a[16])//16)
            elif code=="ADM2":score=143
            elif code=="ADM3":score=76
            else: score=max({"PPLA":174,"PPLA2":110,"PPLA3":78}.get(code,0),min(242,int(29*math.log10(1+pop))))
            if not name or len(name.encode())>120:continue
            seen.add(a[0])
            x,y=lon+180,lat+90
            cell=int(y)*360+int(x)
            cells.setdefault(cell,[]).append((score,int((x%1)*65536),int((y%1)*65536),peak,name))
    dst=out/"places/localities.bin"
    dst.parent.mkdir(parents=True,exist_ok=True)
    with dst.open("wb") as fp:
        fp.write(b"LOC2")
        # Direct offsets for fine, regional and world views. At most a few
        # hundred records are decoded on a typical route.
        for scale,floor in [(1,0),(5,153),(30,202)]:
            groups=[[] for _ in range(64800//scale**2)]
            for cell,points in cells.items():
                group=groups[(cell//360//scale)*(360//scale)+cell%360//scale]
                for rank,x,y,peak,name in points:
                    if rank>=floor:group.append((rank,cell,x,y,peak,name))
            payload=bytearray()
            for items in groups:
                fp.write(struct.pack(">I",len(payload)))
                for rank,cell,x,y,peak,name in sorted(items,reverse=True):
                    b=name.encode()
                    payload.extend(struct.pack(">BHHHB",rank,cell,x,y,len(b)|(128 if peak else 0))+b)
            fp.write(struct.pack(">I",len(payload)))
            fp.write(payload)
    print("locations",len(seen),dst.stat().st_size,flush=True)
if __name__=="__main__":
    towns()
    if "--names-only" not in sys.argv: relief()
