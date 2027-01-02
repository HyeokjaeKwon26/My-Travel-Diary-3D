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

/** Bounded, consent-based offline acquisition. No HTTP from the renderer or exporter. Shared immutable tiles are addressed by XYZ. */
internal object RoutePack {
    private val lock=Mutex()
    internal const val MAX=1024
    internal const val BATCH=192
    internal const val PASS_BYTES=24L*1024*1024
    internal class LimitReached(val global:Boolean) : Exception()
    private const val CAP=128L*1024*1024
    fun folder(c:Context)=File(c.noBackupFilesDir,"trip-vector-v1")
    fun key(p:GeoPoint,z:Int):Key {
        val (u,v)=ChartRoute.xy(p)
        val n=1 shl z
        return Key(z,Math.floorMod(floor(u*n/16).toInt(),n),floor(v*n/16).toInt().coerceIn(0,n-1))
    }
    internal fun <T> sample(points:List<T>,limit:Int):List<T> {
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
        val focused = model.focusedLocation?.takeUnless { point ->
            model.visits.any { it.placeName=="Private place" && it.location == point }
        }
        val focus = (ends+listOfNotNull(focused)+stops).distinct()
        val result = linkedSetOf<Key>()
        // Traverse the projected grid instead of skipping cells between widely spaced fixes.
        // Work is bounded even for tracks with millions of points or dozens of world crossings.
        val path = linkedSetOf<Key>()
        val low = linkedSetOf<Key>()
        val tracks = sample(legs,512)
        val limit = min(4096, 65536 / maxOf(1,tracks.size))
        var remaining = 131072
        for (leg in tracks) {
            var previous = ChartRoute.xy(leg.startPoint)
            fun step(point: GeoPoint) {
                val next = ChartRoute.xy(point)
                if (remaining > 0 && path.size < 32768) {
                    remaining -= walk(previous,next,12,path)
                } else {
                    walk(previous,next,6,low)
                }
                previous = next
            }
            if (leg.simplifiedPoints.isNotEmpty()) sample(leg.simplifiedPoints,limit).forEach(::step)
            else sample(leg.rawPoints,limit).forEach { step(it.coordinate) }
            step(leg.endPoint)
        }
        fun level(z: Int) = path.mapTo(linkedSetOf()) { Key(z,it.x shr (12-z),it.y shr (12-z)) }
        val middle = level(10)
        val base = level(6).apply { addAll(low) }
        val budget = (96 + 2 * (middle.size - 36).coerceAtLeast(0)).coerceAtMost(BATCH)
        fun distribute(keys: Collection<Key>, slots: Int = budget-result.size) {
            val left = keys.distinct().filterNot(result::contains)
            val count = minOf(left.size,slots,budget-result.size)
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
        // GeoDetail accepts at most four ancestor levels. z6 bridges the overview to
        // z10, which remains available through z14. Never join disconnected segments.
        val hubs = (ends + listOfNotNull(focused)).distinct()
        distribute(hubs.map { key(it,6) })
        distribute(base,budget / 2)
        distribute(focus.map { key(it,6) })
        distribute(hubs.map { key(it,10) })
        distribute(hubs.map { key(it,12) })
        distribute((hubs + anchors).map { key(it,14) })
        distribute(focus.map { key(it,12) })
        // z6 already serves overview through z10. If affordable, improve its sharpness
        // between stops with z8. Otherwise prioritize z9 which can still serve
        // z11..13, then use larger scales to fill previously uncovered corridors first.
        val spare = budget - result.size
        val available = spare * 2 / 3
        if (middle.count { it !in result } > available) {
            distribute(level(9),available * 2 / 3)
        } else {
            val overview = level(8)
            if (overview.size + middle.size <= available) distribute(overview)
        }
        distribute(focus.map { key(it,10) }, min(12,available))
        val mediumSlots = min(available,(budget-result.size)*2/3)
        val holes = middle.filter { it.parent() !in result }.distinctBy { it.parent() }
        val before = result.size
        distribute(holes,mediumSlots)
        distribute(middle,mediumSlots-(result.size-before))
        distribute(focus.map { key(it,14) }, 8)
        val uncovered = path.filter { it.parent().parent() !in result &&
            it.parent().parent().parent() !in result }.distinctBy { it.parent().parent().parent() }
        distribute(uncovered)
        distribute(path)
        for (z in listOf(12,10,8,6)) for (d in 1..2) {
            if (result.size >= budget) break
            distribute(ring(focus,z,d))
        }
        return result.toList()
    }

    /** Grid walk in fractional Mercator cells. The x coordinate wraps at the date line. */
    internal fun walk(a:Pair<Double,Double>, b:Pair<Double,Double>, z:Int, into:MutableSet<Key>):Int {
        val n = 1 shl z
        val x0 = a.first * n / 16
        val y0 = (a.second * n / 16).coerceIn(0.0,n.toDouble())
        val x1 = x0 + Math.IEEEremainder((b.first-a.first)*n/16,n.toDouble())
        val y1 = (b.second * n / 16).coerceIn(0.0,n.toDouble())
        var x = floor(x0).toInt()
        var y = floor(y0).toInt().coerceIn(0,n-1)
        val lastX = floor(x1).toInt()
        val lastY = floor(y1).toInt().coerceIn(0,n-1)
        val sx = lastX.compareTo(x)
        val sy = lastY.compareTo(y)
        val dx = abs(x1-x0)
        val dy = abs(y1-y0)
        var steps = 0
        while (true) {
            into.add(Key(z,Math.floorMod(x,n),y))
            steps++
            if (x==lastX && y==lastY) return steps
            val tx = if (x==lastX) Double.POSITIVE_INFINITY else abs(x + max(0,sx) - x0) / dx
            val ty = if (y==lastY) Double.POSITIVE_INFINITY else abs(y + max(0,sy) - y0) / dy
            if (tx <= ty) x += sx
            if (ty <= tx) y += sy
        }
    }

    fun saved(c:Context,keys:List<Key>):Int {
        val included=StreetLibrary(c.assets).names
        val dir=folder(c)
        return keys.count { it.name in included || File(dir,it.name).length() in 1L..GeoDetail.LIMIT.toLong() }
    }

    suspend fun prepare(c:Context, keys:List<Key>, allowed:()->Boolean={ true },
                        wifi:android.net.Network?=null, progress:(Int,Int)->Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(keys.size <= MAX && keys.distinct().size == keys.size)
            val dir=folder(c).apply { mkdirs() }
            val local=File(c.cacheDir,"street_maps_v1")
            val job=currentCoroutineContext().job
            // Bind auto requests to the actual Wi-Fi socket. A disappearing default
            // network must never route the next request over a cellular connection.
            fun permitted()=job.isActive && allowed() && (wifi==null || wifi==routeWifiNetwork(c))
            val server=if(wifi==null) MapSource(allowed=::permitted) else MapSource(open={ url ->
                wifi.openConnection(java.net.URL(url)) as java.net.HttpURLConnection
            },allowed=::permitted)
            var template:String?=null
            var used=dir.listFiles().orEmpty().sumOf { it.length() }
            var remaining=PASS_BYTES
            var count=saved(c,keys)
            val included=StreetLibrary(c.assets).names
            val missing=keys.filter { it.name !in included && File(dir,it.name).length() !in 1L..GeoDetail.LIMIT.toLong() }
            try {
                for((i,key) in missing.withIndex()) {
                    if(i>=BATCH)throw LimitReached(false)
                    if (!permitted()) throw CancellationException("Map preparation paused")
                    ensureActive()
                    if (used >= CAP) throw LimitReached(true)
                    val fromCache=File(local,key.name)
                    val localBytes=fromCache.length()
                    val bytes=if(localBytes in 1L..GeoDetail.LIMIT.toLong()) {
                        if (localBytes > remaining) throw LimitReached(false)
                        fromCache.readBytes()
                    } else {
                        // Reserve room for a full decoded response before sending the request.
                        if (remaining < GeoDetail.LIMIT) throw LimitReached(false)
                        val url=template ?: server.directoryUrl().also { template=it }
                        delay(120)
                        server.get(url.replace("{z}",key.z.toString()).replace("{x}",key.x.toString())
                            .replace("{y}",key.y.toString()),GeoDetail.LIMIT)
                    }
                    if(bytes.isEmpty()) continue
                    ensureActive()
                    if (bytes.size > remaining) throw LimitReached(false)
                    if (used+bytes.size > CAP) throw LimitReached(true)
                    check(dir.usableSpace>bytes.size+16L*1024*1024)
                    remaining-=bytes.size
                    // Decode before publication. Keep a valid partial set on cancel or error.
                    val labels=mutableListOf<VectorInk.Anchor>()
                    val image=VectorInk.draw(bytes,JourneyTheme.ORIGINAL,labels)
                    try {
                        if(key.z in 12..14) RasterShelf(RasterShelf.folder(c)).put(bytes,image,labels)
                    } finally { image.recycle() }
                    val tmp=File.createTempFile("pack",".part",dir)
                    try {
                        tmp.writeBytes(bytes)
                        ensureActive()
                        if (!permitted()) throw CancellationException("Map preparation paused")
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
    suspend fun clear(c:Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            RasterShelf(RasterShelf.folder(c)).clear()
            folder(c).listFiles().orEmpty().filter { it.isFile }.forEach {
                check(it.delete() || !it.exists()) { "사용 중인 상세 지도가 있습니다." }
            }
            ChartStore.revision.value++
        }
    }

    suspend fun remove(c:Context,keys:List<Key>)=withContext(Dispatchers.IO) {
        lock.withLock {
            keys.forEach { File(folder(c),it.name).delete() }
            RasterShelf(RasterShelf.folder(c)).clear()
            ChartStore.revision.value++
        }
    }
}
