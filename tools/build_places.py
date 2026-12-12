"""Build the offline regional captions. Requires numpy, pyshp and rasterio.
Usage: python tools/build_places.py <download-cache> <output directory>
Sources: Natural Earth 1:10m cultural vectors, public domain.
"""
import sys, hashlib, urllib.request, pathlib, struct
import shapefile, numpy as np
from rasterio.features import rasterize
from rasterio.transform import from_origin

cache, out = map(pathlib.Path, sys.argv[1:])
cache.mkdir(parents=True, exist_ok=True)
out.mkdir(parents=True, exist_ok=True)
def source(name, sha):
    path = cache/(name+'.zip')
    if not path.exists():
        urllib.request.urlretrieve('https://naturalearth.s3.amazonaws.com/10m_cultural/ne_10m_'+name+'.zip',path)
    assert hashlib.sha256(path.read_bytes()).hexdigest()==sha
    return shapefile.Reader(str(path))

admin = source('admin_1_states_provinces','efc59726337323058f9446210adc96673179cd344e053666ee3d28cb58ba2b05')
regions=['']
countries=['']
features=[]
for item in admin.iterShapeRecords():
    rec=item.record
    name=rec.name_ko or rec.name_en or rec.name or rec.admin
    if name and item.shape.points:
        features.append((item.shape.__geo_interface__,len(regions)))
        regions.append(name.strip())
        countries.append(str(rec.iso_a2))
(out/'countries.txt').write_text("\n".join(countries)+"\n",encoding="utf8",newline="\n")
# One cell spans .02 degrees. Store only changes along each row.
grid=rasterize(features, out_shape=(9000,18000),transform=from_origin(-180,90,.02,.02),dtype='uint16')
cities=source('populated_places','cd149186f03d2603e0410da399b980a4357d0ac32d3a2305a49ed3dffcc41d7b')
with open(out/'regions.bin','wb') as f:
    def emit(s):
        b=s.encode('utf8')
        f.write(struct.pack('>H',len(b))+b)
    f.write(b'LOC1'+struct.pack('>H',len(regions)))
    for name in regions: emit(name)
    for row in grid:
        starts=np.r_[0,np.flatnonzero(row[:-1]!=row[1:])+1]
        f.write(struct.pack('>H',len(starts)))
        f.write(np.column_stack([starts,row[starts]]).astype('>u2').tobytes())
    f.write(struct.pack('>H',len(cities)))
    for city in cities.iterShapeRecords():
        x,y=city.shape.points[0]
        f.write(struct.pack('>ff',y,x))
        emit(city.record.NAME_KO or city.record.NAME_EN or city.record.NAME)
print(len(regions)-1, len(cities), (out/'regions.bin').stat().st_size)
