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
        // Spend detail on what viewers will see. Preserve sampling across the whole
        // journey, including visits without photos, and never infer a route across a gap.
        val visits=model.visits.filterNot { it.placeName=="Private place" }
        val exposure=model.photoSelections.orEmpty().values.asSequence().flatten()
            .filter { it.parentType=="VISIT" }.groupBy { it.parentId }
        val pinned=model.photos.asSequence().filter { it.isRepresentative }.mapNotNull { it.matchedVisitId }.toSet()
        val anchors=visits.sortedByDescending { v ->
            val screen=exposure[v.id].orEmpty().sumOf { it.durationStorySeconds.toDouble().coerceIn(0.0,60.0) }
            screen + (if(v.id in pinned) 30 else 0) + ln(1.0+v.durationMillis.coerceAtMost(86400000L)/60000.0)
        }.map { it.location }.distinct().take(6)
        val stops=(sample(visits.map { it.location }.distinct(),12)+anchors).distinct()
        val legs = model.segments.filterNot { it.isRecordingGap }
        val ends = listOfNotNull(legs.firstOrNull()?.startPoint,legs.lastOrNull()?.endPoint)
        val focus = (ends+listOfNotNull(model.focusedLocation)+stops).distinct()
        val result = linkedSetOf<Key>()
        val path = linkedSetOf<Key>()
        // Bound work for sparse, intercontinental tracks. Never interpolate across gaps.
        for (s in sample(legs,512)) {
            val points = when {
                s.simplifiedPoints.isNotEmpty() -> sample(s.simplifiedPoints,4096)
                s.rawPoints.isNotEmpty() -> sample(s.rawPoints,4096).map { it.coordinate }
                else -> emptyList()
            }
            var previous = s.startPoint
            path += key(previous,12)
            for (p in points + s.endPoint) {
                val a = key(previous,12)
                val b = key(p,12)
                val delta = Math.IEEEremainder(p.longitude - previous.longitude,360.0)
                val steps = max(min(abs(a.x-b.x),4096-abs(a.x-b.x)),abs(a.y-b.y)).coerceIn(1,384)
                if (steps>1 && path.size < 32768) for (i in 1 until steps*2) {
                    val t = i/(steps*2.0)
                    path += key(GeoPoint(previous.latitude + (p.latitude-previous.latitude)*t,
                        Math.IEEEremainder(previous.longitude+delta*t,360.0)),12)
                }
                if (path.size < 32768) path += b
                previous = p
            }
        }
        fun distribute(keys: Collection<Key>, slots: Int = MAX-result.size) {
            val left = keys.distinct().filterNot(result::contains)
            val count = minOf(left.size,slots,MAX-result.size)
            repeat(count) { i -> result += left[((i+.5)*left.size/count).toInt()] }
        }
        fun ring(points: List<GeoPoint>, z: Int, distance: Int) = buildList {
            val n = 1 shl z
            for (dx in -1..1) for (dy in -1..1) for (point in points) {
                val k=key(point,z)
                val y=k.y+dy*distance
                if (y in 0 until n) add(Key(z,Math.floorMod(k.x+dx*distance,n),y))
            }
        }
        // First protect arrival and departure. Then connect the route, spending spare slots on detail.
        distribute(focus.map { key(it,12) })
        distribute(ring(ends.distinct(),12,1))
        val hubs = (ends + listOfNotNull(model.focusedLocation)).distinct()
        for (z in listOf(9,10,14)) distribute(hubs.map { key(it,z) })
        // Keep up to six close-ups before a long track consumes the entire budget.
        distribute(anchors.map { key(it,14) })
        val middle = path.map { it.parent().parent() }.distinct()
        if (middle.count { it !in result } > MAX-result.size) distribute(middle.map { it.parent() })
        distribute(middle)
        distribute(focus.map { key(it,14) }, 8)
        distribute(path)
        for (z in listOf(12,10,9)) for (d in 1..2) {
            if (result.size >= MAX) break
            distribute(ring(focus,z,d))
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
            val missing=keys.filter { File(dir,it.name).length() !in 1L..GeoDetail.LIMIT.toLong() }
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
