package com.traveler.feature.map.environment

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.*

internal data class ChartSpec(val id:Int, val size:Int, val expanded:Int, val sha:String, val rawSha:String) {
    init {
        require(id in 0..255 && size in 32..16_777_216 && expanded in 1032..33_554_432)
        require(listOf(sha,rawSha).all { it.matches(Regex("[a-f0-9]{64}")) })
    }
    val file get() = "chart-"+id.toString().padStart(3,'0')+".mtc"
    val url get() = "https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/download/charts-v1.0.0/$file"
}

/** Local route planner. Only coarse file IDs leave the phone after consent. */
internal object ChartRoute {
    fun xy(point:GeoPoint):Pair<Double,Double> {
        val lat=Math.toRadians(point.latitude.coerceIn(-85.05112878,85.05112878))
        return (point.longitude+180.0)/360*16 to (1-asinh(tan(lat))/PI)*8
    }
    fun plan(model: TravelMapRenderModel):Set<Int> {
        val result=linkedSetOf<Int>()
        fun add(x:Double,y:Double) {
            // Include one neighbouring detail cell for the camera at a pack edge.
            for (dx in listOf(-.0625,.0625)) for (dy in listOf(-.0625,.0625)) {
                result.add(floor(y+dy).toInt().coerceIn(0,15)*16 + Math.floorMod(floor(x+dx).toInt(),16))
            }
        }
        fun stop(p:GeoPoint) { val (x,y)=xy(p); add(x,y) }
        model.visits.forEach { stop(it.location) }
        model.focusedLocation?.let(::stop)
        for (seg in model.segments) {
            stop(seg.startPoint)
            stop(seg.endPoint)
            if (seg.isRecordingGap) continue
            var last=xy(seg.startPoint)
            fun step(p:GeoPoint) {
                val b=xy(p)
                val dx=(b.first-last.first).let { it-round(it/16)*16 }
                val dy=b.second-last.second
                val n=ceil(max(abs(dx),abs(dy))*16).toInt().coerceIn(1,256)
                for (i in 1..n) add(last.first+dx*i/n,last.second+dy*i/n)
                last=b
            }
            if (seg.simplifiedPoints.isNotEmpty()) seg.simplifiedPoints.forEach(::step)
            else seg.rawPoints.forEach { step(it.coordinate) }
            step(seg.endPoint)
        }
        return result
    }
}

/** An open snapshot survives atomic replacement or removal during an encode. */
internal class ChartRegion(private val data:ByteBuffer, id:Int) {
    private val offsets=IntArray(256)
    init {
        val b=data.duplicate()
        require(b.int==0x4d544336 && b.int==id)
        for (i in offsets.indices) {
            val len=b.int
            require(len in 0..b.remaining())
            offsets[i]=b.position()
            b.position(b.position()+len)
        }
        require(!b.hasRemaining())
    }
    fun tile(index:Int):ByteBuffer {
        val p=offsets[index]
        val b=data.duplicate()
        b.position(p)
        b.limit(p+b.getInt(p-4))
        return b.slice()
    }
}

internal object ChartStore {
    @Volatile private var atlas: CoastAtlas? = null

    /** The signed asset is the same in import, playback and encoding, even in airplane mode. */
    private fun bundled(app: Context): CoastAtlas? = atlas ?: synchronized(this) {
        atlas ?: try {
            app.assets.openFd("charts/earth.coast").use { fd ->
                java.io.FileInputStream(fd.fileDescriptor).channel.use { channel ->
                    CoastAtlas(channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
                }
            }.also { atlas = it }
        } catch (_: java.io.IOException) {
            null // A missing asset cannot count as open sea.
        }
    }

    fun layer(context: Context) = ChartLayer(snapshot(context), bundled(context))

    fun coastLookup(context: Context): (GeoPoint) -> Boolean? {
        val app = context.applicationContext
        val offline by lazy { bundled(app) }
        val tiles by lazy { snapshot(app) }
        val index = CoastIndex { x, y ->
            offline?.tile(x, y) ?: tiles[(y shr 4)*16+(x shr 4)]?.tile((y and 15)*16+(x and 15))
        }
        return index::water
    }

    private const val DIR="coasts-v1"
    private val mutex=Mutex()
    val revision=MutableStateFlow(0L)
    @Volatile private var index:Map<Int,ChartSpec>?=null
    private val loaded=java.util.concurrent.ConcurrentHashMap<Int,ChartRegion>()
    fun catalog(c:Context):Map<Int,ChartSpec> = index ?: c.assets.open("charts/index.tsv").bufferedReader().useLines { lines ->
        lines.associate {
            val p=it.split('\t')
            require(p.size==5)
            val item=ChartSpec(p[0].toInt(),p[1].toInt(),p[2].toInt(),p[3],p[4])
            item.id to item
        }.also { require(it.size==256);index=it }
    }
    fun directory(c:Context)=File(c.noBackupFilesDir,DIR)
    private fun raw(c:Context,item:ChartSpec)=File(directory(c),item.file+".bin")
    fun digest(data:ByteBuffer):String {
        val md=MessageDigest.getInstance("SHA-256")
        md.update(data.duplicate())
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    fun validate(spec:ChartSpec,bytes:ByteArray):ByteArray {
        require(bytes.size==spec.size && digest(ByteBuffer.wrap(bytes))==spec.sha)
        val buf=GZIPInputStream(bytes.inputStream()).use { it.bounded(spec.expanded){} }
        require(buf.size==spec.expanded && digest(ByteBuffer.wrap(buf))==spec.rawSha)
        ChartRegion(ByteBuffer.wrap(buf),spec.id)
        return buf
    }
    @Synchronized private fun region(c:Context,s:ChartSpec):ChartRegion? {
        loaded[s.id]?.let { return it }
        val file=raw(c,s)
        if (file.length()!=s.expanded.toLong()) return null
        return runCatching {
            val bytes=file.inputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY,0,s.expanded.toLong()) }
            require(digest(bytes)==s.rawSha)
            ChartRegion(bytes,s.id).also { loaded[s.id]=it }
        }.getOrNull()
    }
    fun snapshot(c:Context,ids:Set<Int>?=null):Map<Int,ChartRegion> {
        if (!directory(c).exists()) return emptyMap()
        val specs=catalog(c)
        return (ids ?: specs.keys).mapNotNull { key -> region(c,specs.getValue(key))?.let { key to it } }.toMap()
    }
    suspend fun prepare(c:Context,ids:Set<Int>,progress:(Int,Int)->Unit, allowed:()->Boolean={true}) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val dir=directory(c).apply { mkdirs() }
            val specs=catalog(c)
            val missing=ids.filter { region(c,specs.getValue(it))==null }
            require(dir.usableSpace>missing.sumOf { specs.getValue(it).expanded.toLong() }+32L*1024*1024) { "저장 공간이 부족합니다." }
            for ((i,id) in missing.withIndex()) {
                ensureActive()
                val item=specs.getValue(id)
                val downloaded=fetchEnvironment(item.url,item.size,{ isActive && allowed() })
                val data=validate(item,downloaded)
                val tmp=File.createTempFile("coast", ".partial",dir)
                try {
                    tmp.outputStream().use { it.write(data);it.fd.sync() }
                    ensureActive()
                    Files.move(tmp.toPath(),raw(c,item).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    checkNotNull(region(c,item))
                    revision.value++
                    progress(i+1,missing.size)
                } finally { tmp.delete() }
            }
        }
    }
    suspend fun remove(c:Context,ids:Set<Int>)=withContext(Dispatchers.IO) {
        mutex.withLock {
            val specs=catalog(c)
            for (id in ids) {
                val f=raw(c,specs.getValue(id))
                if (!f.exists() || f.delete()) loaded.remove(id)
            }
            revision.value++
        }
    }
}
