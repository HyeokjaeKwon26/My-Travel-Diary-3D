package com.traveler.core.media

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.security.MessageDigest

class AnalysisPixelsAndroidTest {
    @Test fun modelInputDigestRetainsEveryArgbByteAcrossDimensionsAndRepeatedCalls() {
        val hasher = AnalysisPixelHasher()
        val random = kotlin.random.Random(1200)
        for ((w,h) in listOf(512 to 512, 377 to 511, 1 to 1, 17 to 77, 512 to 403)) {
            val pixels = IntArray(w*h) { random.nextInt() or 0xff000000.toInt() }
            val image = Bitmap.createBitmap(pixels, w,h,Bitmap.Config.ARGB_8888)
            try {
                val bytes = ByteBuffer.allocate(pixels.size*4)
                bytes.asIntBuffer().put(pixels)
                val key = "${w}x$h|" + MessageDigest.getInstance("SHA-256").digest(bytes.array()).fastDigestHex()
                assertEquals(key,hasher.key(image))
                assertEquals(key,hasher.key(image))
                val result = IntArray(w*h)
                image.getPixels(result,0,w,0,0,w,h)
                assertArrayEquals(pixels,result)
            } finally { image.recycle() }
        }
    }
}
