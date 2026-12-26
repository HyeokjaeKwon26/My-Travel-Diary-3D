package com.traveler.core.media

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test

class LandmarkPixelsAndroidTest {
    @Test fun jpegOrientationAndAspectSurviveNativeSampling() {
        val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val file=java.io.File.createTempFile("input-", ".jpg",fixtureDir(context))
        val image=Bitmap.createBitmap(1536,768,Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(android.graphics.Color.BLUE)
            val paint=android.graphics.Paint().apply { color=android.graphics.Color.RED }
            android.graphics.Canvas(image).drawRect(0f,0f,768f,768f,paint)
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG,95,it)) }
            val item=com.traveler.core.model.MediaItem("frame",TripMediaFiles.uri(context,file),file.name,"image/jpeg",null)
            for (orientation in 1..8) {
                val exif=androidx.exifinterface.media.ExifInterface(file.path)
                exif.setAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,orientation.toString())
                exif.saveAttributes()
                val old=checkNotNull(MediaBitmapDecoder.decode(context,item,512,512))
                val next=checkNotNull(MediaBitmapDecoder.analysisPhoto(context,item))
                try {
                    assertEquals(old.width,next.width)
                    assertEquals(old.height,next.height)
                    for(x in listOf(20,next.width-20)) for(y in listOf(20,next.height-20))
                        assertEquals(android.graphics.Color.red(old.getPixel(x,y))>128,android.graphics.Color.red(next.getPixel(x,y))>128)
                } finally { old.recycle(); next.recycle() }
            }
        } finally { image.recycle(); file.delete() }
    }

    @Test fun producerPreservesClassifierInputAndBufferOwnership() {
        val packer=LandmarkPixels()
        val first=LandmarkPixels.buffer()
        val second=LandmarkPixels.buffer()
        val image=Bitmap.createBitmap(541,309,Bitmap.Config.ARGB_8888)
        try {
            val values=IntArray(541*309) { i -> 0xff000000.toInt() or ((i*13933) and 0xffffff) }
            image.setPixels(values,0,541,0,0,541,309)
            val reference=Bitmap.createScaledBitmap(image,321,321,true)
            val decoded=IntArray(321*321)
            reference.getPixels(decoded,0,321,0,0,321,321)
            reference.recycle()
            val bytes=ByteArray(321*321*3)
            for ((i,p) in decoded.withIndex()) {
                bytes[3*i]=(p shr 16).toByte()
                bytes[3*i+1]=(p shr 8).toByte()
                bytes[3*i+2]=p.toByte()
            }
            assertSame(first,packer.fill(image,first))
            image.eraseColor(0xff000000.toInt())
            packer.fill(image,second)
            assertArrayEquals(bytes,ByteArray(bytes.size).also { first.get(it) })
            assertEquals(0,second.get(0).toInt())
            assertEquals(0,packer.fill(image,first).position())
            assertArrayEquals(ByteArray(bytes.size),ByteArray(bytes.size).also { first.get(it) })
        } finally { image.recycle() }
    }
}
