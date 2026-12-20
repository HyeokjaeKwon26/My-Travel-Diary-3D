package com.traveler.feature.map.threed

import kotlin.math.abs

/** Coarse conservative frustum test for a route ribbon. Each block includes its
 * end vertex. Touching blocks and the range between them use a single draw call.
 * Clip planes are extracted from column-major projection * view, including the
 * off-centre photo composition. Never divide by w near the camera. */
internal class RibbonVisibility(xyz:List<Vec3>) {
    private val edges=maxOf(0,xyz.lastIndex)
    private val blocks=Array((edges+BLOCK-1)/BLOCK) { block ->
        val start=block*BLOCK
        var loX=Double.POSITIVE_INFINITY; var hiX=Double.NEGATIVE_INFINITY
        var loY=loX; var hiY=hiX
        var loZ=loX; var hiZ=hiX
        for(i in start..minOf(edges,start+BLOCK)) {
            val p=xyz[i]
            loX=minOf(loX,p.x);hiX=maxOf(hiX,p.x)
            loY=minOf(loY,p.y);hiY=maxOf(hiY,p.y)
            loZ=minOf(loZ,p.z);hiZ=maxOf(hiZ,p.z)
        }
        Bounds((loX+hiX)*.5,(loY+hiY)*.5,(loZ+hiZ)*.5,
            (hiX-loX)*.5,(hiY-loY)*.5,(hiZ-loZ)*.5)
    }

    var startVertex = 0
        private set
    var vertexCount = 0
        private set

    private class Bounds(val x:Double,val y:Double,val z:Double,val dx:Double,val dy:Double,val dz:Double) {
        fun visible(m:FloatArray, width:Double):Boolean {
            for (axis in 0..2) for (sign in -1..1 step 2) {
                val a=m[3].toDouble()+sign*m[axis]
                val b=m[7].toDouble()+sign*m[axis+4]
                val c=m[11].toDouble()+sign*m[axis+8]
                val d=m[15].toDouble()+sign*m[axis+12]
                val center=a*x+b*y+c*z+d
                // Include vertex shader extrusion on all axes and a float rounding guard.
                val radius=abs(a)*(dx+width)+abs(b)*(dy+width)+abs(c)*(dz+width)
                if (center+radius < -1e-6) return false
            }
            return true
        }
    }

    fun update(matrix:FloatArray,extrusion:Double) {
        val width=extrusion+1e-6
        var start=0
        while(start<blocks.size && !blocks[start].visible(matrix,width)) start++
        var last=blocks.lastIndex
        while(last>start && !blocks[last].visible(matrix,width)) last--
        startVertex=6*minOf(edges,start*BLOCK)
        vertexCount=6*minOf(edges,(last+1)*BLOCK)-startVertex
    }

    companion object { private const val BLOCK=96 }
}
