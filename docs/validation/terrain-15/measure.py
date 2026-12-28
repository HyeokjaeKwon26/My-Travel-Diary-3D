"""Compare pairs of real rendered PNGs at projected grid edges. No image resampling or alignment."""
from pathlib import Path
import math,sys,gzip,struct,hashlib
import numpy as np
from PIL import Image
W=Path.cwd()
def load():
 tiles={}
 for f in sorted((W/'grids').glob('*.height')):
  data=gzip.decompress(f.read_bytes())
  assert hashlib.sha256(data[32:]).digest()==data[:32]
  magic,z,x,y,size=struct.unpack('>5i',data[32:52])
  assert magic==0x54455232 and z==12 and size==65
  tiles[x,y]=np.frombuffer(data[52:],'>i2').reshape(65,65).astype(float)
 assert len(tiles)==24
 heights=np.zeros((257,385))
 n=np.zeros_like(heights)
 for (x,y),tile in tiles.items():
  j=(y-1606)*64;i=(x-771)*64
  heights[j:j+65,i:i+65]+=tile;n[j:j+65,i:i+65]+=1
 heights/=n
 radius=1+heights/6371000
 lat=np.arctan(np.sinh(math.pi*(1-2*np.arange(1606,1611)/4096)))
 lat=np.interp(np.arange(257),np.arange(5)*64,lat)[:,None]
 lon=(np.arange(385)/64+771)*2*math.pi/4096-math.pi
 xyz=np.stack([np.cos(lat)*np.cos(lon)*radius,np.sin(lat)*radius,-np.cos(lat)*np.sin(lon)*radius,np.ones_like(radius)],axis=-1)
 return xyz
def read(d,key):
 p=Path(d)/key
 rgba=np.array(Image.open(p.with_suffix('.png')).convert('RGB'),float)
 return rgba@np.array([.2126,.7152,.0722]),np.loadtxt(p.with_suffix('.txt'),delimiter=',').reshape(4,4)
def coords(xyz,m):
 p=xyz@m
 xy=p[:,:,:2]/p[:,:,3:]
 return (xy*[1,-1]+1)*[800,360]-.5
def sample(a,p):
 x,y=np.rint(p).astype(int).T
 return a[y,x]
def lines(p):
 for j in range(1,4):
  for i in range(6):yield p[64*j,i*64:(i+1)*64+1]
 for j in range(4):
  for i in range(1,6):yield p[j*64:(j+1)*64+1,64*i]
def contrast(a,b,p):
 edges=[];detail=[]
 for line in lines(p):
  f=np.arange(0,64,.2)
  i=f.astype(int)
  centers=line[i]+(f-i)[:,None]*(line[i+1]-line[i])
  tangent=line[i+1]-line[i]
  v=tangent[:,::-1]*[1,-1]/np.maximum(.00001,np.linalg.norm(tangent,axis=1)[:,None])
  x,y=centers.T
  ok=(x>17)&(x<1582)&(y>17)&(y<702)
  if ok.sum()<60:continue
  centers=centers[ok];v=v[ok]
  # Require in-frame segments. Sample 2 pixels across the surveyed grid edge and both flanks.
  def analyze(image):
   def step(d):return abs(sample(image,centers+v*(d-1))-sample(image,centers+v*(d+1)))
   flank=np.mean([step(d) for d in (-10,-7,7,10)],axis=0)
   return [np.mean(step(0)),np.mean(flank),np.mean(step(0)>30)]
  edges.append([analyze(a),analyze(b)])
 for y in range(4):
  for x in range(6):
   pts=p[y*64+4:y*64+60,x*64+4:x*64+60].reshape(-1,2)
   u,v=pts.T
   pts=pts[(u>6)&(u<1593)&(v>6)&(v<713)]
   if len(pts)<150:continue
   def energy(img):
    return np.mean([np.minimum(abs(sample(img,pts+d)-sample(img,pts-d)),55) for d in ([1,0],[0,1])])
   detail.append([energy(a),energy(b)])
 return edges,detail
def compare(old,new):
 xyz=load()
 for mode in ['play','film']:
  edges=[];detail=[]
  for i in range(5):
   a,m=read(old,mode+str(i));b,n=read(new,mode+str(i))
   assert np.array_equal(m,n),'camera mismatch'
   e,d=contrast(a,b,coords(xyz,m));edges+=e;detail+=d
  e=np.array(edges);d=np.array(detail)
  excess=e[:,:,0]-e[:,:,1]
  print(mode,'edges',len(e),'excess (>8)',(excess>8).sum(axis=0),'p95 excess',np.percentile(excess,95,axis=0),'max',excess.max(axis=0),'details',len(d),d.mean(axis=0),'mean top half',d[d[:,0]>=np.median(d[:,0])].mean(axis=0))
if __name__=='__main__':compare(*sys.argv[1:])
