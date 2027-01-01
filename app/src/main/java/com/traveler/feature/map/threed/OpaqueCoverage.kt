package com.traveler.feature.map.threed

import java.nio.FloatBuffer
import kotlin.math.*

/** Only for the opaque, unbroken 64x64 local surface. Reject if any boundary
 * segment can touch the enlarged viewport, or if the loop misses the view axis.
 * Homogeneous half-spaces avoid division by w on tilted shots. */
internal object OpaqueCoverage {
    fun covers(mesh: FloatBuffer, matrix:FloatArray): Boolean {
        var lastMask=0
        var lastY=0f
        var winding=0
        if(mesh.limit()!=65*65*9 || matrix.any { !it.isFinite() }) return false
        val a=matrix
        for (j in 0..256) {
            val i=9*when {
                j<64 -> j
                j<128 -> (j-64)*65+64
                j<192 -> 64*65+(192-j)
                else -> (256-j)*65
            }
            val x=mesh.get(i);val y=mesh.get(i+1);val z=mesh.get(i+2)
            val u=a[0]*x+a[4]*y+a[8]*z+a[12]
            val v=a[1]*x+a[5]*y+a[9]*z+a[13]
            val limit=max(0.000002f,1.06f*(a[3]*x+a[7]*y+a[11]*z+a[15]))
            var mask=0
            if(u>limit) mask=mask or 1
            if(u < -limit) mask=mask or 2
            if(v>limit) mask=mask or 4
            if(v < -limit) mask=mask or 8
            if(mask==0 || (j>0 && (mask and lastMask)==0)) return false
            if(j>0 && (lastY>0f)!=(v>0f) && (mask and lastMask and 1)!=0)
                winding+=if(v>0f) 1 else -1
            lastMask=mask
            lastY=v
        }
        return abs(winding)==1
    }
}
