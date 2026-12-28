package com.traveler.feature.map.threed

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.terrain.TerrainPack
import kotlin.math.*

/** View-space selection, including any visible part of the transition to the reference map. */
internal class TerrainBounds(pack: TerrainPack) {
    private val center = EarthGeometry.position(GeoPoint((pack.north+pack.south)/2,(pack.west+pack.east)/2))
    private val radius: Double
    init {
        // Angular distance is bounded by the sum of the two coordinate differences.
        // Include the whole skirt and the actual elevation range (also below sea level).
        var high=0.0
        for (v in pack.heights) if(v!=null) high=max(high,abs(v))
        radius=Math.toRadians((pack.north-pack.south+pack.east-pack.west)*.5) +
            (high+TerrainGeometry.REACH*1.1+40)/EarthGeometry.R
    }
    fun visible(m: FloatArray): Boolean {
        for (axis in 0..2) for (sign in -1..1 step 2) {
            val x=(m[3]+sign*m[axis]).toDouble()
            val y=(m[7]+sign*m[axis+4]).toDouble()
            val z=(m[11]+sign*m[axis+8]).toDouble()
            val d=center.x*x+center.y*y+center.z*z+m[15]+sign*m[axis+12]
            if(d < -radius*sqrt(x*x+y*y+z*z)-1e-5) return false
        }
        return true
    }
}

/** Project once per grid point. Every retained cell uses the same diagonal as meshElevation.
 * Coordinates and recorded heights are never modified by the transition beyond coverage. */
internal class TerrainGeometry(private val pack: TerrainPack, private val film: Boolean,
                               private val ground: (GeoPoint) -> Double?) {
    companion object {
        const val REACH = 6000.0
        private const val RINGS = 8
        const val STRIDE = 6 // xyz, daylight, Mercator uv
    }

    private val step=max(1,(max(pack.rows,pack.columns)-1)/128)
    val rows=(pack.rows-2)/step+1
    val columns=(pack.columns-2)/step+1
    private val width=columns+1
    val gridSize=width*(rows+1)
    private val perimeter=2*(rows+columns)
    // A 256x256 imported grid fits an unsigned short exactly. Split the rim into a second batch.
    val vertices=FloatArray(gridSize*STRIDE)
    val indices=ShortArray(rows*columns*6)
    var indexCount=0
        private set
    val rim=FloatArray((perimeter+4+4*(RINGS+1))*(RINGS+1)*STRIDE)
    val rimIndices=ShortArray((perimeter+4*RINGS)*RINGS*6)
    var rimCount=0
        private set
    var rimSize=0
        private set

    private val latStep=(pack.north-pack.south)/(pack.rows-1)
    private val lonStep=(pack.east-pack.west)/(pack.columns-1)
    private fun at(r:Int,c:Int)=GeoPoint(
        if(r==pack.rows-1) pack.south else pack.north-r*latStep,
        if(c==pack.columns-1) pack.east else pack.west+c*lonStep)
    private fun put(dst:FloatArray,i:Int,p:Vec3,uvX:Float,uvY:Float,l:Float) {
        val a=i*STRIDE
        dst[a]=p.x.toFloat(); dst[a+1]=p.y.toFloat(); dst[a+2]=p.z.toFloat()
        dst[a+3]=l; dst[a+4]=uvX; dst[a+5]=uvY
    }

    init {
        val grid=arrayOfNulls<Vec3>(gridSize)
        val x=IntArray(width) { min(it*step,pack.columns-1) }
        val y=IntArray(rows+1) { min(it*step,pack.rows-1) }
        val longitudes=DoubleArray(width) { Math.toRadians(at(0,x[it]).longitude) }
        val cosX=DoubleArray(width) { cos(longitudes[it]) }
        val sinX=DoubleArray(width) { sin(longitudes[it]) }
        val u=FloatArray(width) { WebMercator.project(at(0,x[it])).x.toFloat() }
        val v=FloatArray(rows+1) { WebMercator.project(at(y[it],0)).y.toFloat() }
        for(r in 0..rows) {
            val lat=Math.toRadians(at(y[r],0).latitude)
            val a=cos(lat); val b=sin(lat)
            for(c in 0..columns) {
                val h=pack.heights[y[r]*pack.columns+x[c]] ?: continue
                val radius=1+h/EarthGeometry.R
                grid[r*width+c]=Vec3(a*cosX[c]*radius,b*radius,-a*sinX[c]*radius)
            }
        }
        fun neighbor(r:Int,c:Int,here:Vec3):Vec3 {
            if(r in 0..rows && c in 0..columns) return grid[r*width+c] ?: here
            val lat=pack.north-(if(r<0) -step else if(r>rows) pack.rows-1+step else y[r])*latStep
            if(lat !in -85.052..85.052) return here
            val lon=pack.west+(if(c<0) -step else if(c>columns) pack.columns-1+step else x[c])*lonStep
            val p=GeoPoint(lat,Math.IEEEremainder(lon,360.0))
            return ground(p)?.let { EarthGeometry.position(p,it) } ?: here
        }
        for(r in 0..rows) {
            val lat=Math.toRadians(at(y[r],0).latitude)
            val up=cos(lat);val north=sin(lat)
            val radial=up-.6*north
            val vertical=north+.6*up
            for(c in 0..columns) {
                val i=r*width+c
                val p=grid[i] ?: continue
                val east=neighbor(r,c+1,p)-neighbor(r,c-1,p)
                val n=neighbor(r-1,c,p)-neighbor(r+1,c,p)
                val normal=east.cross(n).unit()
                // Light follows the vertex, not the centre of its source tile.
                val light=(normal.x*(radial*cosX[c]-.8*sinX[c])+normal.y*vertical-
                    normal.z*(radial*sinX[c]+.8*cosX[c]))*.7071067811865476
                // Preserve contrast in film after interpolation, anchored to the same flat-land daylight.
                val tone=if(film) .665+.48*max(0.0,light) else .71+.405*max(0.0,light)
                put(vertices,i,p,u[c],v[r],tone.toFloat())
                if(c==columns || r==rows || grid[i+1]==null || grid[i+width]==null || grid[i+width+1]==null) continue
                indices[indexCount++]=i.toShort();indices[indexCount++]=(i+width).toShort()
                indices[indexCount++]=(i+1).toShort();indices[indexCount++]=(i+1).toShort()
                indices[indexCount++]=(i+width).toShort();indices[indexCount++]=(i+width+1).toShort()
            }
        }
        // Only the last two samples beside a truly missing neighbour ease into flat
        // illumination. Keep the vertex positions and all interior detail unchanged.
        for(side in 0..3) {
            val vertical=side>=2
            val count=if(vertical) rows else columns
            val depth=if(vertical) columns else rows
            val start=when(side) { 1->rows*width; 3->columns; else->0 }
            val along=if(vertical) width else 1
            val inward=(if(vertical) 1 else width)*(if(side%2==0) 1 else -1)
            val north=when(side) { 0->1;1->-1;else->0 }
            val east=when(side) { 2->-1;3->1;else->0 }
            for(j in 0..count) {
                val i=start+along*j
                if(grid[i]==null || ground(outside(location(i),north,east,30.0))!=null) continue
                vertices[i*STRIDE+3]=1f
                if(depth>=4 && grid[i+inward]!=null) {
                    val slot=(i+inward)*STRIDE+3
                    vertices[slot]=.5f*(1f+vertices[slot])
                }
            }
        }
        edge(0,1,columns,1,0)
        edge(rows*width,1,columns,-1,0)
        edge(0,width,rows,0,-1)
        edge(columns,width,rows,0,1)
        corner(0,1,-1)
        corner(columns,1,1)
        corner(rows*width,-1,-1)
        corner(gridSize-1,-1,1)
    }
    private fun location(i:Int)=at(min(i/width*step,pack.rows-1),min(i%width*step,pack.columns-1))
    private fun height(i:Int)=pack.heights[min(i/width*step,pack.rows-1)*pack.columns+min(i%width*step,pack.columns-1)]
    private fun outside(p:GeoPoint,n:Int,e:Int,d:Double):GeoPoint {
        val lat=(p.latitude+n*d/111000).coerceIn(-85.052,85.052)
        return GeoPoint(lat,Math.IEEEremainder(p.longitude+e*d/(111000*max(.08,cos(Math.toRadians(p.latitude)))),360.0))
    }

    // Continue both strips around an exposed corner. The old strips ended at a right
    // angle, leaving the road on the reference sphere visible between them.
    private fun corner(i:Int,n:Int,e:Int) {
        if(height(i)==null) return
        val p=location(i)
        if(ground(outside(p,n,0,30.0))!=null || ground(outside(p,0,e,30.0))!=null ||
            ground(outside(p,n,e,30.0))!=null) return
        var last=-1
        for(s in 0..RINGS) {
            val angle=s*PI/(2*RINGS)
            val dx=if(s==0) 0.0 else sin(angle)
            val dy=if(s==RINGS) 0.0 else cos(angle)
            fun q(d:Double)=GeoPoint((p.latitude+n*dy*d/111000).coerceIn(-85.052,85.052),
                Math.IEEEremainder(p.longitude+e*dx*d/(111000*max(.08,cos(Math.toRadians(p.latitude)))),360.0))
            val next=ring(i,::q)
            if(last>=0) join(last,next) { ground(q(it))==null }
            last=next
        }
    }

    private inline fun ring(i:Int,position:(Double)->GeoPoint):Int {
        val base=rimSize
        val h=checkNotNull(height(i))
        vertices.copyInto(rim,rimSize++*STRIDE,i*STRIDE,(i+1)*STRIDE)
        for(k in 1..RINGS) {
            val f=k.toDouble()/RINGS
            val q=position(REACH*f)
            val a=1-f*f*f*(10+f*(6*f-15))
            val uv=WebMercator.project(q)
            put(rim,rimSize++,EarthGeometry.position(q,(h+2)*a-2),uv.x.toFloat(),uv.y.toFloat(),1f)
        }
        return base
    }
    private inline fun join(a:Int,b:Int,open:(Double)->Boolean) {
        for(k in 0 until RINGS) {
            if(!open((k+.5)*REACH/RINGS)) continue
            rimIndices[rimCount++]=(a+k).toShort();rimIndices[rimCount++]=(b+k).toShort()
            rimIndices[rimCount++]=(a+k+1).toShort();rimIndices[rimCount++]=(a+k+1).toShort()
            rimIndices[rimCount++]=(b+k).toShort();rimIndices[rimCount++]=(b+k+1).toShort()
        }
    }

    private fun edge(start:Int,stride:Int,count:Int,n:Int,e:Int) {
        // Only extrude exposed edges. The first vertex is copied bit for bit, including
        // its light and UV. A strip of constant white here used to leave a cut line.
        fun edgeRing(i:Int):Int {
            val p=location(i)
            return ring(i) { outside(p,n,e,it) }
        }
        var last=-1
        for(j in 0 until count) {
            val i=start+j*stride
            if(height(i)==null || height(i+stride)==null) { last=-1; continue }
            val p=location(i);val q=location(i+stride)
            val mid=GeoPoint((p.latitude+q.latitude)*.5,(p.longitude+q.longitude)*.5)
            if(ground(outside(mid,n,e,30.0))!=null) { last=-1; continue }
            val a=if(last<0) edgeRing(i) else last
            val b=edgeRing(i+stride)
            last=b
            join(a,b) { ground(outside(mid,n,e,it))==null }
        }
    }
}
