package com.traveler.feature.map.environment

import kotlin.math.*

/** Same continuous zoom for live, movie and every palette. */
internal data class DetailZoom(val level:Int,val mix:Float,val strength:Float) {
    companion object {
        fun smooth(t:Double):Float {
            val x=t.coerceIn(0.0,1.0)
            return (x*x*(3-2*x)).toFloat()
        }
        // Projected extent, independent of texture resolution and device DPI.
        // At street scale preserve footprints even in a padded 3D texture.
        fun city(span:Double) = smooth((9.0-span*8192.0)/5.0)
        fun streets(span:Double) = smooth((3.5-span*8192.0)/1.6)

        fun at(span:Double,pixels:Int):DetailZoom {
            val z=log2(pixels.coerceIn(256,1536)/256.0/span.coerceAtLeast(1e-9))
            val high=ceil(z).toInt().coerceIn(6,14)
            return DetailZoom(high,smooth((z-high+.96)/.92),smooth((z-5.3)/.7))
        }
    }
}
