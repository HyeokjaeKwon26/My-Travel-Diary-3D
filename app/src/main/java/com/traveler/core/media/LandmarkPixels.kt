package com.traveler.core.media

import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Owned by one producer. Only the packed buffer crosses the frame boundary. */
internal class LandmarkPixels {
    private val pixels=IntArray(SIDE*SIDE)
    private val packed=ByteArray(pixels.size*3)
    fun fill(source:Bitmap, target:ByteBuffer=buffer()):ByteBuffer {
        val image=Bitmap.createScaledBitmap(source,SIDE,SIDE,true)
        try { image.getPixels(pixels,0,SIDE,0,0,SIDE,SIDE) }
        finally { if (image!==source) image.recycle() }
        var i=0
        for (pixel in pixels) {
            packed[i++]=(pixel ushr 16).toByte()
            packed[i++]=(pixel ushr 8).toByte()
            packed[i++]=pixel.toByte()
        }
        target.clear()
        target.put(packed)
        target.rewind()
        return target
    }
    companion object {
        const val SIDE=321
        fun buffer():ByteBuffer=ByteBuffer.allocateDirect(SIDE*SIDE*3).order(ByteOrder.nativeOrder())
    }
}
