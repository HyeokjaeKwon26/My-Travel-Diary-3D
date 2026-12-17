package com.traveler.feature.map.environment

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.GeoDetail.Key
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.*

/** Explicit, bounded, trip-scoped offline acquisition. No HTTP on playback, export
 * or a Wi-Fi preference change. Shared immutable tiles are addressed by XYZ. */
internal object RoutePack {
    private val lock=Mutex()
    private const val MAX=96
    private const val CAP=128L*1024*1024
    fun folder(c:Context)=File(c.noBackupFilesDir,"trip-vector-v1")
    fun key(p:GeoPoint,z:Int):Key {
        val (u,v)=ChartRoute.xy(p)
        val n=1 shl z
        return Key(z,Math.floorMod(floor(u*n/16).toInt(),n),floor(v*n/16).toInt().coerceIn(0,n-1))
    }
    private fun <T> sample(points:List<T>,limit:Int):List<T> {
        if(points.size<=limit) return points
        return List(limit) { points[(it.toLong()*points.lastIndex/(limit-1)).toInt()] }
    }
    fun plan(model:TravelMapRenderModel):List<Key> {
        val stops=sample(model.visits.filter { it.placeName!="Private place" }.map { it.location }.distinct(),18)
        val legs=sample(model.segments.filterNot { it.isRecordingGap },24)
        val ends=legs.flatMap { listOf(it.startPoint,it.endPoint) }
        val focus=sample((stops+listOfNotNull(model.focusedLocation)+ends).distinct(),24)
        val path=legs.flatMap { s ->
            if(s.simplifiedPoints.isNotEmpty()) sample(s.simplifiedPoints,24)
            else if(s.rawPoints.isNotEmpty()) sample(s.rawPoints,24).map { it.coordinate }
            else listOf(s.startPoint,s.endPoint)
        }
        val result=linkedSetOf<Key>()
        // Allocate the route overview before spending the remainder on close-ups.
        for (z in listOf(9,12)) for (point in focus) result.add(key(point,z))
        result.addAll(sample(path.map { key(it,10) }.distinct(),22))
        for(point in focus) result.add(key(point,14))
        for(z in listOf(12,10,9)) for (radius in listOf(1,2)) {
            val n=1 shl z
            for((dx,dy) in listOf(1 to 0,-1 to 0,0 to -1,0 to 1,1 to 1,1 to -1,-1 to 1,-1 to -1)) {
                for(point in focus) {
                    val k=key(point,z)
                    val y=k.y+dy*radius
                    if(y in 0 until n) result.add(Key(z,Math.floorMod(k.x+dx*radius,n),y))
                    if(result.size>=MAX) return result.take(MAX)
                }
            }
        }
        return result.toList()
    }
    fun saved(c:Context,keys:List<Key>)=keys.count { File(folder(c),it.name).length() in 1L..GeoDetail.LIMIT.toLong() }

    suspend fun prepare(c:Context, keys:List<Key>, progress:(Int,Int)->Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val dir=folder(c).apply { mkdirs() }
            val local=File(c.cacheDir,"street_maps_v1")
            val job=currentCoroutineContext().job
            val server=MapSource { job.isActive }
            var template:String?=null
            var used=dir.listFiles().orEmpty().sumOf { it.length() }
            var count=saved(c,keys)
            val missing=keys.filter { !File(dir,it.name).isFile }
            try {
                for(key in missing) {
                    ensureActive()
                    val fromCache=File(local,key.name)
                    val bytes=if(fromCache.length() in 1L..GeoDetail.LIMIT.toLong()) fromCache.readBytes()
                    else {
                        val url=template ?: server.directoryUrl().also { template=it }
                        delay(120)
                        server.get(url.replace("{z}",key.z.toString()).replace("{x}",key.x.toString())
                            .replace("{y}",key.y.toString()),GeoDetail.LIMIT)
                    }
                    if(bytes.isEmpty()) continue
                    check(used+bytes.size<=CAP && dir.usableSpace>bytes.size+16L*1024*1024)
                    // Decode before publication. Keep a valid partial set on cancel or error.
                    VectorInk.draw(bytes,JourneyTheme.ORIGINAL,mutableListOf()).recycle()
                    val tmp=File.createTempFile("pack",".part",dir)
                    try {
                        tmp.writeBytes(bytes)
                        ensureActive()
                        Files.move(tmp.toPath(),File(dir,key.name).toPath(),StandardCopyOption.ATOMIC_MOVE)
                        used+=bytes.size
                        count++
                        withContext(Dispatchers.Main) { progress(count,keys.size) }
                    } finally { tmp.delete() }
                }
            } finally { ChartStore.revision.value++ }
            count
        }
    }
    suspend fun remove(c:Context,keys:List<Key>)=withContext(Dispatchers.IO) {
        lock.withLock {
            keys.forEach { File(folder(c),it.name).delete() }
            ChartStore.revision.value++
        }
    }
}
