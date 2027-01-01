package com.traveler.feature.map.environment

import com.traveler.core.common.geo.GeoPoint
import java.nio.ByteBuffer
import kotlin.math.*

/** The same clipped polygons and even/odd fill as ChartLayer. Null means no coverage. */
internal class CoastIndex(private val tile:(Int,Int)->ByteBuffer?) {
    private class Ring(val xy:IntArray) {
        val low = xy.indices.step(2).minOf { xy[it+1] }
        val high = xy.indices.step(2).maxOf { xy[it+1] }
        fun contains(x:Double,y:Double):Boolean {
            if (y<low || y>=high) return false
            var hit=false
            var i=xy.size-2
            var j=0
            while(j<xy.size) {
                val ya=xy[i+1];val yb=xy[j+1]
                if ((ya>y)!=(yb>y) && x<xy[i]+(xy[j]-xy[i])*(y-ya)/(yb-ya)) hit=!hit
                i=j;j+=2
            }
            return hit
        }
    }
    private class Shape(val land:Boolean,val rings:List<Ring>)
    private val cache=LinkedHashMap<Int,List<Shape>>(8,.75f,true)
    private fun read(buf:ByteBuffer):List<Shape> = buildList {
        while(buf.hasRemaining()) {
            val level=buf.get().toInt() and 255
            val count=buf.short.toInt() and 65535
            val rings=ArrayList<Ring>()
            repeat(count) {
                val n=buf.int
                require(n>=0 && n<=buf.remaining()/8)
                if (level>=10 || n<3) { buf.position(buf.position()+n*8) }
                else {
                    val xy=IntArray(n*2)
                    for(i in xy.indices) xy[i]=buf.int + if (i>=2) xy[i-2] else 0
                    rings.add(Ring(xy))
                }
            }
            if(rings.isNotEmpty()) add(Shape(level%2==1,rings))
        }
    }
    @Synchronized fun water(p:GeoPoint):Boolean? {
        if(abs(p.latitude)>85.051128) return null
        val x=(p.longitude+180)/360*256
        val y=(1-asinh(tan(Math.toRadians(p.latitude)))/PI)*128
        val col=floor(x).toInt() and 255
        val row=floor(y).toInt()
        val key=row*256+col
        val shapes=cache[key] ?: run {
            val source=tile(col,row) ?: return null
            val decoded=read(source.duplicate())
            if(cache.size>=8) cache.remove(cache.keys.first())
            cache[key]=decoded
            decoded
        }
        val u=(x-floor(x))*524288
        val v=(y-floor(y))*524288
        for(i in shapes.indices.reversed()) {
            val shape=shapes[i]
            var inside=false
            for(ring in shape.rings) if(ring.contains(u,v)) inside=!inside
            if(inside) return !shape.land
        }
        return true
    }
}
