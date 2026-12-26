package com.traveler.feature.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.roundToInt
import org.junit.Test

/** Read-only, offline experiment. No derivative pictures or filenames leave memory. */
class ThumbnailCodecAndroidTest {
    private class Stats(val label: String, val codec: Bitmap.CompressFormat) {
        private val enc = mutableListOf<Long>()
        private val dec = mutableListOf<Long>()
        private var bytes = 0L
        private var maxBitmap = 0
        private var rgbError = 0L
        private var samples = 0L

        fun measure(reference: Bitmap, pixels: IntArray, scratch: IntArray, warmup: Boolean = false) {
            val stream = ByteArrayOutputStream(32768)
            val begin = System.nanoTime()
            check(reference.compress(codec,84,stream))
            val data = stream.toByteArray()
            val middle = System.nanoTime()
            val decoded = checkNotNull(BitmapFactory.decodeByteArray(data,0,data.size))
            val end = System.nanoTime()
            try {
                check(decoded.width==reference.width && decoded.height==reference.height)
                if (warmup) return
                enc += middle-begin
                dec += end-middle
                bytes += data.size
                maxBitmap = maxOf(maxBitmap,decoded.allocationByteCount)
                decoded.getPixels(scratch,0,decoded.width,0,0,decoded.width,decoded.height)
                for (i in pixels.indices) {
                    val a = pixels[i]
                    val b = scratch[i]
                    val red = (a ushr 16 and 255) - (b ushr 16 and 255)
                    val green = (a ushr 8 and 255) - (b ushr 8 and 255)
                    val blue = (a and 255) - (b and 255)
                    rgbError += red*red + green*green + blue*blue
                }
                samples += pixels.size*3L
            } finally { decoded.recycle() }
        }

        fun row(n: Int): String {
            check(enc.size==2*n && enc.size==dec.size)
            fun p(values: List<Long>, fraction: Double) =
                values.sorted()[ceil(values.size*fraction).toInt()-1]/1e6
            val psnr = 10*log10(255.0*255.0*samples/rgbError.coerceAtLeast(1))
            return String.format(Locale.ROOT,"%s,%d,%d,384,84,%.1f,%.3f,%.3f,%.3f,%.3f,%d,%.3f",
                label,n,enc.size,bytes.toDouble()/enc.size,p(enc,.5),p(enc,.95),p(dec,.5),p(dec,.95),maxBitmap,psnr)
        }
    }

    private fun thumbnail(file: File): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeFile(file.path,options)
        val longSide = maxOf(options.outWidth,options.outHeight)
        check(longSide>0)
        options.inSampleSize = Integer.highestOneBit((longSide/384).coerceAtLeast(1))
        options.inJustDecodeBounds = false
        val b = checkNotNull(BitmapFactory.decodeFile(file.path,options))
        val k = minOf(1.0,384.0/maxOf(b.width,b.height))
        if (k==1.0) return b
        return Bitmap.createScaledBitmap(b,(k*b.width).roundToInt().coerceAtLeast(1),
            (k*b.height).roundToInt().coerceAtLeast(1),true).also { if (it !== b) b.recycle() }
    }

    @Suppress("DEPRECATION")
    @Test fun compareAtFixedSize() {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(c.filesDir,"qa90").canonicalFile
        val index = File(dir,"index.tsv")
        org.junit.Assume.assumeTrue(index.isFile)
        val names = index.readLines().map { it.substringBefore('\t') }
        check(names.size==36)
        val jpeg = Stats("jpeg",Bitmap.CompressFormat.JPEG)
        val webp = Stats("webp",if (Build.VERSION.SDK_INT>=30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP)
        val digest = MessageDigest.getInstance("SHA-256")
        fun hash(file: File): ByteArray {
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(32768)
                while (true) {
                    val n = input.read(buffer)
                    if (n<0) break
                    digest.update(buffer,0,n)
                }
            }
            return digest.digest()
        }
        for ((i,name) in names.withIndex()) {
            val file = File(dir,"$name.jpg").canonicalFile
            check(file.parentFile==dir && file.isFile)
            val original = hash(file)
            val image = thumbnail(file)
            try {
                val pixels = IntArray(image.width*image.height)
                val scratch = IntArray(pixels.size)
                image.getPixels(pixels,0,image.width,0,0,image.width,image.height)
                val order = if (i%2==0) listOf(jpeg,webp) else listOf(webp,jpeg)
                if (i==0) order.forEach { it.measure(image,pixels,scratch,true) }
                for (codec in order + order.asReversed()) codec.measure(image,pixels,scratch)
            } finally { image.recycle() }
            check(original.contentEquals(hash(file)))
        }
        val csv = "codec,images,samples,maxEdge,quality,meanBytes,encodeP50Ms,encodeP95Ms,decodeP50Ms,decodeP95Ms,peakDecodedBytes,rgbPsnrDb\n" +
            jpeg.row(names.size)+"\n"+webp.row(names.size)+"\n"
        File(c.getExternalFilesDir(null),"thumbnail-codec.csv").writeText(csv)
        Log.i("ThumbnailCodec",csv)
    }
}
