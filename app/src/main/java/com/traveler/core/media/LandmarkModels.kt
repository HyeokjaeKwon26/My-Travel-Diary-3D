package com.traveler.core.media

import android.content.Context
import android.graphics.Bitmap
import com.traveler.core.common.geo.GeoPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tensorflow.lite.Interpreter
import java.io.*
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

/** Pinned Google Landmarks v1, Apache-2.0. Downloaded on manual selection or a user-started library scan. */
internal enum class RegionModel(val slug:String, val title:String, val size:Long, val labelOffset:Long, val sha:String) {
    ASIA("asia","아시아",49672026,42500616,"1ae50c9a4f11890560636712fe770356a1bd3d322f8753b088d1b51f53d7cc14"),
    NORTH("north-america","북아메리카",50908148,48684363,"f0c8df5bc0de1fee3a53db904f600896b7b57eedea9afe422d9aed6f94669021"),
    EUROPE("europe","유럽",50056052,42542888,"4a486cab99c1296a5fd73e70bd111046a3541e798555271299999e31002a17f5"),
    SOUTH("south-america","남아메리카",50492916,42563640,"30a21efe6914b10044d336fec4dbb2d8845102fe1b2cff880a03f0058d240649"),
    AFRICA("africa","아프리카",23524241,23147769,"c028020601f3245ba5fda4fbc295dce9e920caf52078917daa0c96930e3b4fce"),
    PACIFIC("oceania-antarctica","오세아니아·남극",36580969,31683904,"3d181a72229bbb4d61afdea908b17d9b4ec751eaa4407dc3a70f1d1c3e469ed3");

    fun file(context: Context) = File(context.noBackupFilesDir,"landmarks-$slug-${sha.take(10)}.tflite")
    fun installed(c: Context) = file(c).length() == size

    private suspend fun valid(file: File): Boolean {
        if (file.length() != size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == sha
    }

    suspend fun remove(c: Context) = withContext(Dispatchers.IO) {
        lock.withLock { check(file(c).delete() || !file(c).exists()) }
    }

    suspend fun install(c: Context, progress: (Float)->Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val dest=file(c)
            if (valid(dest)) return@withLock
            // Only this installer owns these temporary files, and installs share one lock.
            c.noBackupFilesDir.listFiles()?.filter { it.name.startsWith("sights-") && it.name.endsWith(".part") }
                ?.forEach { it.delete() }
            check(c.noBackupFilesDir.usableSpace >= size + 8L * 1024 * 1024) { "저장 공간이 부족합니다." }
            val temp=File.createTempFile("sights-", ".part", c.noBackupFilesDir)
            try {
                val link="https://www.kaggle.com/api/v1/models/google/landmarks/TfLite/classifier-$slug-v1/1/download"
                val conn=URL(link).openConnection() as HttpsURLConnection
                conn.connectTimeout=15000
                conn.readTimeout=30000
                try {
                    conn.inputStream.buffered().use { unpack(it,temp,progress) }
                } finally { conn.disconnect() }
                currentCoroutineContext().ensureActive()
                Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        }
    }

    /** Read the single known archive member into a fixed private path. No path extraction. */
    internal suspend fun unpack(input: InputStream, dest: File, progress: (Float)->Unit) {
        val digest=MessageDigest.getInstance("SHA-256")
        DataInputStream(GZIPInputStream(input)).use { stream ->
            val header=ByteArray(512)
            stream.readFully(header)
            require(String(header,0,100,Charsets.US_ASCII).trimEnd('\u0000')=="1.tflite")
            require(String(header,124,12,Charsets.US_ASCII).trim('\u0000',' ').toLong(8)==size)
            val bytes=ByteArray(65536)
            var left=size
            dest.outputStream().buffered().use { output ->
                while(left>0) {
                    currentCoroutineContext().ensureActive()
                    val n=minOf(left,bytes.size.toLong()).toInt()
                    stream.readFully(bytes,0,n)
                    output.write(bytes,0,n)
                    digest.update(bytes,0,n)
                    left-=n
                    progress(1f-left.toFloat()/size)
                }
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it) } == sha)
    }

    companion object {
        private val lock=Mutex()
        fun suggested(p: GeoPoint): RegionModel {
            val lat=p.latitude
            val lon=p.longitude
            return when {
                lat < -60 || (lat < -10 && (lon > 110 || lon < -130)) -> PACIFIC
                lon < -30 && (lat < 8 || lat < 13 && lon > -77) -> SOUTH
                lon < -30 && lon > -170 || lon <= -170 && lat > 15 -> NORTH
                lon in -26.0..52.0 && (lat < 32 && (lon < 34 || lat < 12) || lat < 37 && lon < 12) -> AFRICA
                lon in -30.0..42.0 && lat >= 35 || lon in 42.0..60.0 && lat > 50 -> EUROPE
                else -> ASIA
            }
        }
    }
}

internal data class Recognition(val name:String,val score:Float) {
    // These are nearest-neighbour similarity scores, not calibrated probabilities.
    // A weak regional guess must never turn into a caption or a location.
    fun supported(point:GeoPoint?):Boolean {
        if (score !in .80f..1f || name.isBlank()) return false
        if (point==null) return score>=.95f
        return score>=.95f || WorldPlaces.nearby(point,6000.0).any { it.matches(name) }
    }
}

/** Holds at most one interpreter per batch, including journeys that cross continents. */
internal class LandmarkVision(private val context: Context) : Closeable {
    private var model:RegionModel?=null
    private var engine:Classifier?=null
    private val broken=mutableSetOf<RegionModel>()
    fun failed(region: RegionModel) = region in broken
    fun recognize(region:RegionModel, bitmap: Bitmap): Recognition? {
        if(region in broken) return null
        try {
            if (model != region) {
                close()
                engine=Classifier(region.file(context))
                model=region
            }
            return engine?.recognize(bitmap)
        } catch (_: Exception) { broken.add(region); close() }
          catch (_: LinkageError) { broken.add(region); close() }
        return null
    }
    override fun close() { engine?.close(); engine=null; model=null }

    internal class Classifier(path:File) : Closeable {
        // Android 16 rejects ZipFile on a FlatBuffer with an appended ZIP. Each verified
        // model has its own local header offset. Stream only its English labels.
        private val labels=FileInputStream(path).use { input ->
            input.channel.position(RegionModel.entries.single { it.size==path.length() }.labelOffset)
            ZipInputStream(input.buffered()).use { zip ->
                check(zip.nextEntry?.name=="probability-labels-en.txt")
                zip.bufferedReader().readLines()
            }
        }
        private val interpreter=FileInputStream(path).channel.use { channel ->
            Interpreter(channel.map(FileChannel.MapMode.READ_ONLY,0,channel.size()),Interpreter.Options().setNumThreads(2))
        }
        private val output=arrayOf(FloatArray(labels.size))
        private val pixels=IntArray(321*321)
        private val input=ByteBuffer.allocateDirect(pixels.size*3).order(ByteOrder.nativeOrder())

        fun recognize(source:Bitmap): Recognition? {
            val image=Bitmap.createScaledBitmap(source,321,321,true)
            try { image.getPixels(pixels,0,321,0,0,321,321) } finally { if(image !== source) image.recycle() }
            input.clear()
            for(p in pixels) input.put((p shr 16).toByte()).put((p shr 8).toByte()).put(p.toByte())
            input.rewind()
            interpreter.run(input,output)
            val scores=output[0]
            val index=scores.indices.maxByOrNull { scores[it] } ?: return null
            val best=scores[index]
            if (best !in .55f..1f || labels[index].isBlank()) return null
            return Recognition(labels[index],best)
        }
        override fun close()=interpreter.close()
    }
}
