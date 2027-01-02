"""Create the memory-mapped replay index. Python 3, pyshp 2.3 and shapely 2.1.
Inputs: Natural Earth 10m admin_1_states_provinces, ports, populated_places,
geography_marine_polys zips and the repository's Natural Earth lakes GeoJSON.
Provide a cache folder with the pinned zips. No personal trip input."""
from pathlib import Path
import json, math, struct, sys, hashlib, collections
import shapefile
from shapely.geometry import shape, box
from shapely import get_num_coordinates
cache, output = map(Path,sys.argv[1:3])
buckets = collections.defaultdict(list)
payload = bytearray()
strings = {}
def source(base, digest):
    p=cache/(base+'.zip')
    if hashlib.sha256(p.read_bytes()).hexdigest()!=digest:raise ValueError(base)
    return shapefile.Reader(str(p))
def sid(s):return strings.setdefault(s.strip(),len(strings))
def emit(kind,label,x,y,r,t,data):
    if not label:return
    offset = len(payload)
    # Corners in 1e-5 degrees. Each ring retains independent holes.
    payload.extend(struct.pack('>BHiiii',kind,sid(label),round(x*1e5),round(y*1e5),round(r*1e5),round(t*1e5)))
    payload.extend(data)
    for i in range(max(-90,math.floor(y)),min(90,math.floor(t)+1)):
        for j in range(max(-180,math.floor(x)),min(180,math.floor(r)+1)):
            buckets[(i+90)*360+j+180].append(offset)
def feature(kind,label,p):
    if p.is_empty or not label:return
    if p.geom_type!='Polygon':
        for item in getattr(p,'geoms',[]):feature(kind,label,item)
        return
    x,y,r,t=p.bounds
    if r-x<1e-5 or t-y<1e-5:return
    if (get_num_coordinates(p)>1600 and max(r-x,t-y)>.1) or max(r-x,t-y)>17:
        if not p.is_valid:p=p.buffer(0)
        cut=(x+r)*.5 if r-x>t-y else (y+t)*.5
        for tile in ([box(x,y,cut,t),box(cut,y,r,t)] if r-x>t-y else [box(x,y,r,cut),box(x,cut,r,t)]):
            feature(kind,label,p.intersection(tile))
        return
    parts=[p.exterior,*p.interiors]
    buf=bytearray(struct.pack('>H',len(parts)))
    for part in parts:
        xy=list(part.coords)[:-1]
        buf.extend(struct.pack('>H',len(xy)))
        for a,b,*_ in xy:
            buf.extend(struct.pack('>HH',round((a-x)*65535/(r-x)),round((b-y)*65535/(t-y))))
    emit(kind,label,x,y,r,t,buf)
def places():
    cities=source('ne_10m_populated_places','cd149186f03d2603e0410da399b980a4357d0ac32d3a2305a49ed3dffcc41d7b')
    names=collections.defaultdict(list)
    for it in cities.iterShapeRecords():
        x,y=it.shape.points[0]
        label=it.record.NAME_KO
        if label:
            for s in (it.record.NAME,it.record.NAME_EN,it.record.NAMEASCII):
                if s:names[s].append((x,y,label))
    for it in source('ne_10m_ports','1824cccd897a6c2ad546abbaf1f3545d51cff4bddfbda40244a1ad1ab1e4371d').iterShapeRecords():
        x,y=it.shape.points[0]
        label=it.record.name
        if not label:continue
        match=min(((math.hypot(x-u,y-v),n) for u,v,n in names[label]),default=(100,''))
        if match[0]<.38:label=match[1]
        # Point hints are used only on ferry segments, with a strict radius.
        emit(3,label,x-.12,y-.06,x+.12,y+.06,b'')
def build():
    admin=source('admin_1_states_provinces','efc59726337323058f9446210adc96673179cd344e053666ee3d28cb58ba2b05')
    idx=0
    for it in admin.iterShapeRecords():
        r=it.record
        if it.shape.points and (r.name_ko or r.name_en or r.name or r.admin):
            idx+=1
            feature(0,str(idx),shape(it.shape.__geo_interface__))
    admin_names=Path(__file__).parents[1]/'app/src/main/assets/places/regions.bin'
    if int.from_bytes(admin_names.read_bytes()[4:6],'big') != idx+1:
        raise ValueError('Admin 1 index differs from regions.bin')
    print('admin',len(payload),flush=True)
    lakes=Path(__file__).parent/'basemap_sources/ne_10m_lakes.geojson'
    for it in json.loads(lakes.read_bytes())['features']:
        r=it['properties']
        feature(1,r.get('name_ko') or r.get('name_en') or r.get('name'),shape(it['geometry']))
    waters=source('ne_10m_geography_marine_polys','a2d3395904c41e718e02c3ec5bc988712164c524c236fad32d95d282ca303b2a')
    for it in sorted(waters.iterShapeRecords(),key=lambda it:shape(it.shape.__geo_interface__).area):
        r=it.record
        feature(2,r.name_ko or r.name_en or r.name,shape(it.shape.__geo_interface__))
    places()
    with output.open('wb') as f:
        f.write(b'ARC1'+struct.pack('>H',len(strings)))
        for name in strings:
            text=name.encode()
            f.write(struct.pack('>H',len(text))+text)
        refs=[]
        for i in range(64800):
            f.write(struct.pack('>I',len(refs)))
            refs.extend(buckets.get(i,[]))
        f.write(struct.pack('>I',len(refs)))
        f.write(struct.pack('>'+str(len(refs))+'I',*refs))
        f.write(payload)
    print('names',len(strings),'refs',len(refs),'bytes',output.stat().st_size)
if __name__=='__main__':build()
