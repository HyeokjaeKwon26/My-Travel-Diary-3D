package com.traveler.feature.map.threed

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.traveler.feature.map.environment.GeoDetail.Stroke
import com.traveler.feature.map.environment.PrecisionAtlas
import android.graphics.Canvas
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.common.geo.WorldPoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import kotlin.math.floor

internal data class AtlasRequest(val window: OfflineMapDrape.Window, val tiles: Set<StreetTile>, val revision: Long,
    val ecology: com.traveler.feature.map.environment.Ecology? = null) {
    fun matches(other: AtlasRequest?) = window == other?.window && ecology === other.ecology
}
internal data class MapAtlas(val request: AtlasRequest, val bitmap: Bitmap, val base: FloatBuffer,
    val strokes:List<Stroke> = emptyList(),
    val surfaces:List<PrecisionAtlas.Surface> = emptyList()) {
    // Compare with the physical texture being reused, not the most recent display frame.
    // Retain only rects and serial numbers, never references to evictable map bitmaps.
    fun changedArea(old: List<Stroke>):Rect? {
        val area=Rect()
        fun add(stroke:Stroke) {
            val b=stroke.destination
            area.union(floor(b.left).toInt()-2,floor(b.top).toInt()-2,
                kotlin.math.ceil(b.right).toInt()+2,kotlin.math.ceil(b.bottom).toInt()+2)
        }
        val before=old.toHashSet()
        val after=strokes.toHashSet()
        for (s in old) if(s !in after) add(s)
        for (s in strokes) if(s !in before) add(s)
        if(!area.intersect(0,0,bitmap.width,bitmap.height)) return Rect()
        return area.takeIf { it.width()*it.height()<bitmap.width*bitmap.height*.58 }
    }
}

/** One owner for raster/mesh preparation. Export calls it synchronously; live playback uses a worker. */
internal class MapAtlasPainter(context: Context, private val streets: StreetMapSession, private val film: Boolean = false, private val size: Int = 2048,
    private val theme: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL) : AutoCloseable {
    private val drape by lazy { OfflineMapDrape(context,theme) }
    private var window: OfflineMapDrape.Window? = null
    private var reference: Bitmap? = null
    private var base: FloatBuffer? = null
    private val pool = ArrayDeque<Bitmap>()
    private var closed = false

    fun prepare(request: AtlasRequest): MapAtlas {
        val detail=streets.geo
        fun surfaces()=with(request.window) { detail?.surfaces(x,y,span).orEmpty() }
        if (detail!=null && !theme.styled && !theme.imagery) {
            val target=synchronized(pool) {
                check(!closed)
                if(pool.isEmpty()) Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888) else pool.removeFirst()
            }
            val strokes=mutableListOf<Stroke>()
            val w=request.window
            if(detail.sheet(Canvas(target),w.x,w.y,w.span,w.span,true,strokes=strokes)) {
                return MapAtlas(request,target,if(window==w) base!! else buildBase(w),strokes,surfaces())
            }
            recycle(target)
        }
        if (window != request.window || drape.art?.ecology !== request.ecology) {
            drape.art?.ecology = request.ecology
            reference?.recycle()
            reference = drape.rasterize(request.window, size=size, film = film)
            base = buildBase(request.window)
            window = request.window
        }
        val bitmap = synchronized(pool) {
            check(!closed)
            if (pool.isEmpty()) Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888) else pool.removeFirst()
        }
        try {
            val canvas = Canvas(bitmap)
            canvas.drawBitmap(reference!!, 0f, 0f, null)
            val wash = if (theme.styled && request.tiles.isNotEmpty())
                canvas.saveLayerAlpha(0f,0f,size.toFloat(),size.toFloat(),99) else null
            if (film) {
                // Decode, draw and release in bounded batches. A late batch cannot evict
                // an earlier tile before its pixels have been copied into the atlas.
                for (batch in request.tiles.chunked(24)) {
                    val plan = StreetTilePlan(batch,batch.first().z)
                    streets.request(plan)
                    streets.paint(canvas,request.window,bitmap.width,plan)
                }
            } else streets.paint(canvas, request.window, bitmap.width, StreetTilePlan(request.tiles.toList(), 0))
            if (wash != null) canvas.restoreToCount(wash)
            val strokes=mutableListOf<Stroke>()
            with(request.window) { streets.geo?.draw(canvas,x,y,span,span,strokes=strokes) }
            return MapAtlas(request, bitmap, base!!,strokes,surfaces())
        } catch (e: Throwable) { recycle(bitmap); throw e }
    }

    fun recycle(bitmap: Bitmap) = synchronized(pool) {
        if (closed || pool.size >= 1) bitmap.recycle() else pool.addLast(bitmap)
    }

    override fun close() {
        reference?.recycle(); reference = null; base = null
        synchronized(pool) { closed = true; pool.forEach { it.recycle() }; pool.clear() }
    }

    private fun buildBase(w: OfflineMapDrape.Window): FloatBuffer {
        val buffer = ByteBuffer.allocateDirect(65 * 65 * 9 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        // Each grid vertex belongs to as many as six triangles. Project it once.
        val nodes=FloatArray(65*65*9)
        for (r in 0..64) for (c in 0..64) {
            val x=w.x+w.span*c/64
            val y=(w.y+w.span*r/64).coerceIn(0.0,1.0)
            val p=EarthGeometry.position(WebMercator.unproject(WorldPoint(x-floor(x),y)),-2.0)
            val i=(r*65+c)*9
            nodes[i]=p.x.toFloat();nodes[i+1]=p.y.toFloat();nodes[i+2]=p.z.toFloat()
            for(k in 3..6) nodes[i+k]=1f
            nodes[i+7]=(x-floor(x)).toFloat();nodes[i+8]=y.toFloat()
        }
        buffer.put(nodes)
        buffer.position(0)
        return buffer
    }
}

/** Visible work wins. At most one speculative atlas, produced only while idle. */
internal class MapAtlasWorker(
    private val build: (AtlasRequest) -> MapAtlas,
    private val recycle: (MapAtlas) -> Unit,
    private val cleanup: () -> Unit,
    private val ready: () -> Unit,
    private val intervalMs: Long = 200
) : AutoCloseable {
    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "journey-map-atlas").apply { isDaemon = true } }
    private var wanted: AtlasRequest? = null
    private var pending: AtlasRequest? = null
    private var completed: MapAtlas? = null
    private var prediction: AtlasRequest? = null
    private var preview: MapAtlas? = null
    private var running = false
    private var closed = false
    private var retried = false
    @Volatile var fallback = false
        private set

    fun anticipate(request: AtlasRequest?) = synchronized(lock) {
        if (closed || prediction == request) return@synchronized
        prediction=request
        preview?.let(recycle); preview=null
        if (request!=null && !running) { running=true;executor.execute { drain() } }
    }

    fun request(request: AtlasRequest) = synchronized(lock) {
        if (closed || wanted == request) return@synchronized
        wanted = request; pending = request
        retried = false
        fallback = false
        if (request.matches(preview?.request)) {
            completed?.let(recycle)
            completed=preview;preview=null;prediction=null
            if (request.tiles.isEmpty()) {
                completed=completed!!.copy(request=request)
                pending=null
            }
        }
        if (!running) { running = true; executor.execute { drain() } }
    }

    fun take(window: OfflineMapDrape.Window, ecology: com.traveler.feature.map.environment.Ecology? = null): MapAtlas? = synchronized(lock) {
        val result = completed ?: return@synchronized null
        completed = null
        if (result.request.window == window && result.request.ecology === ecology) result else { recycle(result); null }
    }

    private fun drain() {
        var lastBuild = 0L
        while (true) {
            val wait = intervalMs - (System.nanoTime()/1_000_000 - lastBuild)
            if (wait > 0) Thread.sleep(wait)
            val (request,speculative) = synchronized(lock) {
                if (closed) { running=false;return }
                val visible=pending
                val next=prediction
                when {
                    visible!=null -> { pending=null; visible to false }
                    next!=null && preview==null && next.window!=wanted?.window -> next to true
                    else -> { running=false;return }
                }
            }
            lastBuild = System.nanoTime()/1_000_000
            val result = try { build(request) } catch (e: Throwable) {
                if (speculative) { synchronized(lock) { if (prediction==request) prediction=null }; continue }
                // Keep the last complete surface while retrying a transient raster failure.
                // A seek owns the newer request. Never resurrect a superseded one.
                if (e !is Exception && e !is OutOfMemoryError) throw e
                val notify = synchronized(lock) {
                    if (closed || wanted != request) false
                    else if (!retried && e !is OutOfMemoryError) {
                        retried = true
                        pending = request
                        false
                    } else {
                        fallback = true
                        true
                    }
                }
                if (notify) ready()
                continue
            }
            val publish = synchronized(lock) {
                if (closed) { recycle(result); false }
                else if (speculative && request.matches(pending) && pending?.tiles?.isEmpty()==true) {
                    // The camera arrived while the worker was still painting the forecast.
                    completed?.let(recycle)
                    completed=result.copy(request=checkNotNull(pending))
                    pending=null;prediction=null
                    true
                } else if (speculative && prediction==request && wanted?.window!=request.window) {
                    preview?.let(recycle);preview=result;false
                } else if (!request.matches(wanted)) { recycle(result); false }
                else { completed?.let(recycle); completed = result; true }
            }
            if (publish) ready()
        }
    }

    override fun close() = synchronized(lock) {
        if (closed) return@synchronized
        closed = true; prediction=null;preview?.let(recycle);preview=null; pending = null; completed?.let(recycle); completed = null
        // Cleanup follows any in-flight build; never recycle a bitmap while Canvas is using it.
        executor.execute(cleanup)
        executor.shutdown()
    }
}
