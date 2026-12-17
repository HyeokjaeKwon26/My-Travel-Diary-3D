package com.traveler.feature.map.renderer

import android.graphics.Path
import java.util.IdentityHashMap
import kotlin.math.*

/**
 * Exact viewport rejection for dense geographic paths. A continuous run entirely
 * outside ONE clip plane can be replaced by its chord in the same half-plane.
 * Keep both end vertices so the entering/exiting segments and fill winding survive.
 * Never decimate a visible vertex, even on slow devices.
 */
internal class WorldPathIndex {
    private val bounds = IdentityHashMap<FloatArray,FloatArray>()
    private fun index(p: FloatArray): FloatArray {
        val summary=FloatArray(((p.size+127)/128)*4)
        var k=0
        for (i in p.indices step 128) {
            var l=p[i]; var r=l; var t=p[i+1]; var b=t
            for (j in i+2 until min(i+128,p.size) step 2) {
                l=min(l,p[j]);r=max(r,p[j]);t=min(t,p[j+1]);b=max(b,p[j+1])
            }
            summary[k++]=l;summary[k++]=t;summary[k++]=r;summary[k++]=b
        }
        return summary
    }

    fun append(path:Path, p:FloatArray, left:Double, top:Double, sx:Double, sy:Double,
               width:Int,height:Int,close:Boolean) {
        if(p.size<2) return
        fun vertex(i:Int) {
            val x=((p[i]-left)*sx).toFloat()
            val y=((p[i+1]-top)*sy).toFloat()
            if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
        }
        if (p.size < 512) {
            for(i in p.indices step 2) vertex(i)
        } else {
            val runs=bounds.getOrPut(p) { index(p) }
            val west=left-32/sx; val east=left+(width+32)/sx
            val north=top-32/sy; val south=top+(height+32)/sy
            var k=0
            while(k<runs.size) {
                val start=k*32
                val axis=when {
                    runs[k+2]<west -> 2
                    runs[k]>east -> 0
                    runs[k+3]<north -> 3
                    runs[k+1]>south -> 1
                    else -> -1
                }
                k+=4
                if(axis<0) {
                    for(i in start until min(p.size,k*32) step 2) vertex(i)
                } else {
                    while(k<runs.size && when(axis) {
                        2 -> runs[k+2]<west
                        0 -> runs[k]>east
                        3 -> runs[k+3]<north
                        else -> runs[k+1]>south
                    }) k+=4
                    vertex(start)
                    vertex(min(k*32,p.size)-2)
                }
            }
        }
        if(close) path.close()
    }
}
