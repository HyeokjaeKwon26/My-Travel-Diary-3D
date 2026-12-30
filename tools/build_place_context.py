"""Build the offline water and road label directory from Natural Earth 1:10m.
Run python tools/build_place_context.py <cache> <output> with shapely 2.x.
Natural Earth, public domain. No trip data, API credentials or online geocoding.
"""
from pathlib import Path
import hashlib,sys,math,json,struct,collections,urllib.request
from shapely.geometry import shape,box
cache,out=map(Path,sys.argv[1:])
cache.mkdir(exist_ok=True,parents=True)
def features(name,digest):
 f=cache/('ne_10m_'+name+'.geojson')
 if not f.is_file():
  local=Path(__file__).with_name('basemap_sources')/f.name
  if local.is_file():f=local
  else:urllib.request.urlretrieve('https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/'+f.name,f)
 data=f.read_bytes().replace(b'\r\n',b'\n')
 assert hashlib.sha256(data).hexdigest()==digest
 return json.loads(data)['features']
names={}
cells=collections.defaultdict(set)
def anchor(label,k,lon,lat,bearing=0):
 if not label or abs(lat)>=90 or abs(lon)>180:return
 idx=names.setdefault(label,len(names))
 # fixed width, 1/65536 of a degree within each cell
 u,v=int((lon+180)*65536)%(360*65536),int((lat+90)*65536)
 cells[(v>>16)*360+(u>>16)].add(struct.pack('>HHHBB',u&65535,v&65535,idx,k,bearing))
tr={'Colorado':'콜로라도강','Colorado River':'콜로라도강','Niagara':'나이아가라강','Hudson':'허드슨강','Seine':'센강','Thames':'템스강','Danube':'도나우강','Rhine':'라인강','Nile':'나일강','Amazon':'아마존강','Mississippi':'미시시피강'}
def lines(g):
 if g['type']=='LineString':return [g['coordinates']]
 return g['coordinates'] if g['type']=='MultiLineString' else []
def samples(path,label,k,step):
 left=0.
 for a,b in zip(path,path[1:]):
  x,y=a[:2]
  dx,dy=b[0]-x,b[1]-y
  if abs(dx)>180:continue
  east=dx*math.cos(math.radians(y))
  dist=math.hypot(east,dy)
  if dist<=0:continue
  angle=round(math.degrees(math.atan2(east,dy)))%180
  while left<dist:
   anchor(label,k,x+dx*left/dist,y+dy*left/dist,angle)
   left+=step
  left-=dist
for item in features('lakes','2d036f53dedec578001c5c30c2959ee7d4eebc1306900fa4367c49929ec8f2d9'):
 p=item['properties']
 name=p.get('name_ko') or p.get('name_en') or p.get('name')
 if not name:continue
 lake=shape(item['geometry'])
 if not lake.is_valid:lake=lake.buffer(0)
 if lake.is_empty:continue
 point=lake.representative_point()
 anchor(name,0,point.x,point.y)
 x,y,u,v=lake.bounds
 step=max(.045,math.sqrt((u-x)*(v-y)/1250))
 if max(u-x,v-y)<step:continue
 for i in range(math.ceil((u-x)/step)):
  for j in range(math.ceil((v-y)/step)):
   a=x+step*i;b=y+step*j
   piece=lake.intersection(box(a,b,a+step,b+step))
   if not piece.is_empty and piece.area>0:
    pos=piece.representative_point()
    anchor(name,0,pos.x,pos.y)
for item in features('rivers_lake_centerlines','bb854a900ecbd3b408df46d5e16e3e0f974ba55993f9d8b5c26e855273c0905a'):
 p=item['properties']
 name=p.get('name_en') or p.get('name')
 if not name or 'lake' in str(p.get('featurecla')).lower():continue
 for path in lines(item['geometry']):samples(path,tr.get(name,name) if name not in ('Colorado','Colorado River') or (-116<path[0][0]<-104 and 31<path[0][1]<42) else name,1,.035)
for item in features('roads','66a0c7b438e92fd124822cc5921cfa11042f48c294ade5e0f03f2c6640fd0248'):
 p=item['properties']
 name=p.get('name')
 if not name or p.get('ignore') or p.get('question') or p.get('featurecla')!='Road':continue
 name=str(name).strip()
 if name.isdigit():name+='번 도로'
 if len(name)>30:continue
 for path in lines(item['geometry']):samples(path,name,2,.009)
assert len(names)<65536
out.parent.mkdir(exist_ok=True,parents=True)
with out.open('wb') as f:
 f.write(struct.pack('>IH',0x504c4331,len(names)))
 for n in names:
  b=n.encode()
  f.write(struct.pack('>H',len(b))+b)
 size=0
 for i in range(64801):
  f.write(struct.pack('>I',size))
  size+=len(cells.get(i,()))*8
 for i in sorted(cells):
  for row in sorted(cells[i]):f.write(row)
print('names',len(names),'anchors',size//8,'bytes',out.stat().st_size)
