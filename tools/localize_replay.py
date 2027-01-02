"""Enrich an existing LOC2 using GeoNames preferred, non-historical Korean names.
python tools/localize_replay.py cities500.zip alternateNamesV2.zip localities.bin out.bin
Never translate a user caption or reuse a spelling by string alone.
"""
import sys,zipfile,hashlib,struct,math,re
from pathlib import Path
cities,aliases,src,dest=map(Path,sys.argv[1:])
assert hashlib.sha256(cities.read_bytes()).hexdigest()=='c23400cdb2ef881ab50db8b5fc05882f5df8c9fffc7898a7a604a09df957a80f'
assert hashlib.sha256(aliases.read_bytes()).hexdigest()=='982b5a99fc8e602d1db9661625a63bf42cba2529bbc990e7b33b812f0c791dc6'
ko={}
for raw in zipfile.ZipFile(aliases).open("alternateNamesV2.txt"):
    if b'\tko\t' not in raw:continue
    cols=raw.decode().rstrip('\n').split('\t')
    if cols[2]!='ko' or '1' in cols[6:8] or not re.fullmatch('[가-힣 ·-]{2,30}',cols[3]):continue
    if cols[4]=='1' or cols[1] not in ko:ko[cols[1]]=cols[3]
localized={}
ny={'West Village':'웨스트빌리지','East Village':'이스트빌리지','Manhattan':'맨해튼','Brooklyn Heights':'브루클린 하이츠','Greenpoint':'그린포인트','Maspeth':'매스페스','Sunnyside':'서니사이드','Bushwick':'부시윅','Financial District':'금융가','Long Island City':'롱아일랜드시티','Williamsburg':'윌리엄스버그','Jersey City':'저지시티','Hoboken':'호보컨','Battery Park City':'배터리파크시티','Lower East Side':'로어이스트사이드','Governors Island':'거버너스섬','Brooklyn':'브루클린','Queens':'퀸스','Staten Island':'스태튼아일랜드','Chelsea':'첼시','SoHo':'소호','Tribeca':'트라이베카','Red Hook':'레드훅','Chinatown':'차이나타운','Carroll Gardens':'캐럴가든스','The Bronx':'브롱크스','East New York':'이스트뉴욕','Weehawken':'위호켄','Union City':'유니언시티','Clinton Hill':'클린턴힐','Park Slope':'파크슬로프','Astoria':'애스토리아','Downtown Brooklyn':'다운타운 브루클린','Prospect Heights':'프로스펙트 하이츠','Midtown Manhattan':'미드타운 맨해튼','Bayonne':'베이온','Newark':'뉴어크'}
for raw in zipfile.ZipFile(cities).open('cities500.txt'):
    a=raw.decode().split('\t')
    lat,lon=map(float,a[4:6])
    name=ko.get(a[0])
    local=40.50<lat<40.94 and -74.25<lon<-73.78
    if local:name=ny.get(a[1],name)
    if not name:continue
    x,y=lon+180,lat+90
    key=(int(y)*360+int(x),int((x%1)*65536),int((y%1)*65536))
    localized[key]=(a[1],name,local and a[1] in ny)
data=src.read_bytes()
b=bytearray(data[:4]);pos=4;changes=set()
for side in [1,5,30]:
    n=64800//side**2
    offsets=struct.unpack_from('>'+str(n+1)+'I',data,pos)
    pos+=4*(n+1)
    blob=bytearray()
    for ix in range(n):
        b.extend(struct.pack('>I',len(blob)))
        k=pos+offsets[ix]
        while k<pos+offsets[ix+1]:
            rank,cell,x,y,flags=struct.unpack_from('>BHHHB',data,k)
            ln=flags&127
            old=data[k+8:k+8+ln].decode()
            s=old
            source=localized.get((cell,x,y))
            if source and not flags&128 and (source[0]==old or source[2]) and source[1]!=old:
                s=source[1];changes.add((cell,x,y))
            text=s.encode()
            blob.extend(struct.pack('>BHHHB',rank,cell,x,y,(flags&128)|len(text))+text)
            k+=ln+8
    pos+=offsets[-1]
    b.extend(struct.pack('>I',len(blob)));b.extend(blob)
assert pos==len(data)
dest.write_bytes(b)
print(len(ko),'Korean alternatives reviewed',len(changes),'unique position updates',len(b),'bytes')
