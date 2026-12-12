"""Generate tileable stippling, ridge hatching, sand and urban paper grain.
These are decorative marks. The geographic layers come from build_theme_geography.py.
Usage: python tools/build_ground_grain.py app/src/main/assets/environment
"""
from pathlib import Path
import sys
import numpy as np
from scipy.ndimage import map_coordinates, gaussian_filter

out=Path(sys.argv[1])
out.mkdir(parents=True,exist_ok=True)
rng=np.random.default_rng(57332)
N=576
y,x=np.indices((N,N))
def field(n):
    a=rng.normal(size=(n,n))
    b=map_coordinates(a,(y*n/N,x*n/N),order=3,mode="grid-wrap")
    return b/b.std()
def sample(a,dx,dy):
    return map_coordinates(a,(y+dy,x+dx),order=1,mode="grid-wrap")
def light(a,r=1):
    return (np.roll(a,-r,0)+np.roll(a,-r,1)-np.roll(a,r,0)-np.roll(a,r,1))/r
def scaled(a):
    return a/a.std()
def soften(a,n=1):
    return gaussian_filter(a,n,mode='wrap')
# All marks repeat exactly at the antimeridian. Do not bake any region's geometry into a texture.
base=field(5)
a,b,c,d=field(11),field(23),field(47),field(97)
u,v=field(6)*17+field(19)*4+field(72),field(7)*16+field(19)*4+field(72)
ridge=sample(15*base-11*abs(a)-4.5*abs(b)-2.5*abs(c)-abs(d),u,v)
r=scaled(light(soften(ridge,.65)))+.50*scaled(light(soften(ridge,4),3))+.25*scaled(ridge)
grain=rng.normal(size=(N,N))
ridge=scaled(r)*29+grain*4
# Tree crowns at two scales, with a softly lit northwest edge.
canopy=soften(field(145)*.6+field(77)+.8*field(39),.6)
canopy=scaled(light(canopy)*.7+np.tanh(canopy)*.78+field(19)*.7+field(8)*.45)*29+grain*5
# Elongated dune crests.
phase=(x*14+y*6)*(2*np.pi/N)+base*2.1+a*1.1+b*.18
sand=scaled(light(np.sin(phase)+.34*np.sin(2*phase+.73)+.09*np.sin(3*phase+.34))
            +.16*np.cos(phase)+.055*c)*23+grain*2
# Oblique ink hatching, used only as a built-up area fill.
i=(57*x-19*y+u*.35)/N
j=(24*x+72*y+v*.35)/N
blocks=(np.sin(i*2*np.pi)>-.6)*(np.sin(j*2*np.pi)>-.42)
noise=rng.normal(size=(100,100))
city=scaled(soften(blocks*(1.4+.75*noise[np.floor(i).astype(int)%100,np.floor(j).astype(int)%100]),.62)
            -.34*light(blocks.astype(float))+.31*b+.18*base)*21+grain*4
with (out/'grain.bin').open("wb") as fp:
    for a in [ridge,canopy,sand,city]:
        fp.write(np.clip(np.rint(a),-78,78).astype("i1").tobytes())
