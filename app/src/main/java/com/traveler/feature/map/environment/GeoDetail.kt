package com.traveler.feature.map.environment

import android.graphics.*
import android.util.LruCache
import com.traveler.feature.map.JourneyTheme
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.*

/** Separate, optional geometry layer. Only the foreground viewport can initiate a request.
 * Export reads an immutable local snapshot. Local disk work never waits for a network transfer. */
internal class GeoDetail(private val directory: File, private val live: Boolean, private val theme: JourneyTheme,
                         scope: CoroutineScope, private val pinned:File?=null, private val shelf:RasterShelf?=null,
                         private val library:StreetLibrary?=null,
                         private val visibleFraction:Double=1.0, private val changed: () -> Unit) {
    data class Key(val z: Int, val x: Int, val y: Int) {
        fun parent() = Key(z-1,x shr 1,y shr 1)
        val name get() = "$z-$x-$y.mvt"
    }
    private class Ink(val image: Bitmap, val labels:List<PublicName>, val arrived: Long = android.os.SystemClock.uptimeMillis()) {
        val id=versions.incrementAndGet()
    }
    data class Stroke(val source:Long, val destination:RectF, val opacity:Int, val crop:Rect?)
    data class PublicName(val point:com.traveler.core.common.geo.GeoPoint, val text:String, val layer:String)
    private val cache = LruCache<Key,Ink>(if(Runtime.getRuntime().maxMemory() < 220L*1024*1024) 28 else DetailDemand.CAPACITY)
    private fun render(key:Key, data:ByteArray):Ink {
        val anchors=mutableListOf<VectorInk.Anchor>()
        return ink(key,VectorInk.draw(data,theme,anchors),anchors)
    }
    private fun ink(key:Key,image:Bitmap,anchors:List<VectorInk.Anchor>):Ink {
        val n=(1 shl key.z).toDouble()
        return Ink(image,anchors.map {
            PublicName(com.traveler.core.common.geo.WebMercator.unproject(
                com.traveler.core.common.geo.WorldPoint((key.x+it.x.toDouble())/n,(key.y+it.y.toDouble())/n)),it.text,it.kind)
        })
    }
    val atlas=PrecisionAtlas(directory,pinned,theme,live,scope,shelf,library,visibleFraction) { publish() }
    fun prime(model:com.traveler.feature.map.renderer.TravelMapRenderModel) {
        val first=model.segments.firstOrNull { !it.isRecordingGap }?.startPoint ?: model.visits.firstOrNull()?.location ?: model.focusedLocation ?: return
        val p=com.traveler.core.common.geo.WebMercator.project(first)
        atlas.focus(p.x,p.y)
    }
    private var lastIndex=-1L
    private var names=emptyList<PublicName>()
    /** Only decoded, local tiles. This operation cannot request data. */
    fun names():List<PublicName> {
        atlas.labels.takeIf { it.isNotEmpty() }?.let { return it }
        val stamp=versions.get()
        if (stamp!=lastIndex) {
            names=cache.snapshot().entries.sortedByDescending { it.key.z }.flatMap { it.value.labels }
            lastIndex=stamp
        }
        return names
    }
    @Volatile private var upcoming=emptyList<Key>()
    @Volatile private var nearby=emptyList<Key>()
    private var closeCenter:Key?=null
    // The animated view may request a coarse level while moving. Warm just the
    // local cells at the camera centre, without widening the network viewport.
    private fun streetWindow(x:Double,y:Double,span:Double) {
        if(!live) return
        val center=if(DetailZoom.streets(span)>0f && x.isFinite() && y in 0.0..1.0)
            Key(14, Math.floorMod(floor(x*16384).toInt(),16384),floor(y*16384).toInt().coerceAtMost(16383))
        else null
        if(center==closeCenter) return
        closeCenter=center
        nearby=center?.let { CameraTiles.around(it,2) }.orEmpty()
        disk.trySend(Unit)
    }
    private val disk = Channel<Unit>(Channel.CONFLATED)
    private val frozen = if (live) null else
        (directory.list().orEmpty().asSequence()+pinned?.list().orEmpty().asSequence()).filter { it.endsWith(".mvt") }.toSet() + library?.names.orEmpty()
    @Volatile private var visible = emptyList<Key>()
    @Volatile private var enabled = false
    @Volatile var revision = 0L
        private set
    private val filter = Paint(if (theme == JourneyTheme.PIXEL) 0 else Paint.FILTER_BITMAP_FLAG)
    private val remote = VisibleRequests { if (enabled) visible else emptyList() }
    private val source=MapSource { enabled && scope.isActive }
    private var template: String? = null

    init {
        if (live) {
            scope.launch {
                for (signal in disk) {
                    val keys = visible
                    val forecast = upcoming
                    val resident = cache.snapshot().keys
                    val close=nearby
                    val plan = DetailDemand.plan(if(close.isEmpty()) keys else close+keys,forecast,cache.maxSize()) { key ->
                        key in resident || pinned?.let { File(it,key.name).isFile } == true ||
                            File(directory,key.name).isFile || key.name in library?.names.orEmpty()
                    }
                    if (keys !== visible || close !== nearby || !isActive) continue
                    // Touch chosen residents before admitting another bitmap: otherwise
                    // the first successful read could evict the last visible parent.
                    for (key in plan) if (key in resident) cache.get(key)
                    var dirty = false
                    for (key in plan) {
                        if (atlas.contains(key)) continue
                        if (keys !== visible || close !== nearby || !isActive) break
                        if (cache.get(key)==null && read(key)) dirty = true
                    }
                    if (dirty) publish()
                }
            }
            scope.launch { remote.run(::loadVisible) }
        }
    }

    private suspend fun loadVisible(key: Key) {
        val file = File(directory, key.name)
        if (key.name in library?.names.orEmpty()) return
        if (pinned?.let { File(it, key.name).isFile } == true) return
        if (file.isFile && System.currentTimeMillis() - file.lastModified() < 7L * 86400000) return
        val base = template ?: source.directoryUrl().also { template = it }
        if (!enabled || key !in visible) return
        val data = source.get(base.replace("{z}", key.z.toString()).replace("{x}", key.x.toString())
            .replace("{y}", key.y.toString()), LIMIT)
        currentCoroutineContext().ensureActive()
        if (!enabled || key !in visible) return
        require(data.isNotEmpty())
        val ink = render(key, data)
        val tmp = File.createTempFile("geo", ".tmp", directory)
        try {
            tmp.writeBytes(data)
            currentCoroutineContext().ensureActive()
            if (!enabled || key !in visible) return
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
        cache.put(key, ink)
        if(key.z>=12) atlas.invalidateIndex()
        publish()
        trim()
    }

    @Synchronized private fun publish() { revision++; changed() }

    private fun read(key: Key): Boolean {
        if (frozen != null && key.name !in frozen) return false
        val file = pinned?.let { File(it,key.name) }?.takeIf { it.isFile } ?: File(directory,key.name)
        return try {
            val anchors=mutableListOf<VectorInk.Anchor>()
            val image=streetBitmap(file,key,library,theme,shelf,anchors) ?: return false
            cache.put(key,ink(key,image,anchors))
            true
        } catch (_: Exception) { false }
    }

    private fun trim() {
        val files = directory.listFiles().orEmpty().filter { it.extension=="mvt" }.sortedBy { it.lastModified() }
        var size=files.sumOf { it.length() }
        for (file in files) {
            if (size <= 64L*1024*1024) break
            size -= file.length()
            file.delete()
        }
    }

    fun allow(active: Boolean) {
        if (!live || active==enabled) return
        enabled=active
        remote.changed()
    }

    // Warming never feeds the HTTP channel.
    fun warm(keys:List<Key>) {
        if (!live || keys==upcoming) return
        upcoming=keys
        disk.trySend(Unit)
    }

    fun viewport(keys: List<Key>) {
        if (!live || keys==visible) return
        visible=keys
        disk.trySend(Unit)
        if (enabled) remote.changed()
    }

    // A level commits in one draw pass. No pixel of a missing tile may be
    // replaced with a different zoom while its neighbours stay sharp.
    private fun local(key:Key):Ink? {
        cache.get(key)?.let { return it }
        if(live || !read(key))return null
        return cache.get(key)
    }

    private fun layer(c:Canvas,x:Double,y:Double,w:Double,h:Double,z:Int,opacity:Float,
                      invalidate:(()->Unit)?,strokes:MutableList<Stroke>?):Boolean {
        if(opacity<=0f)return false
        val range=TileRange.covering(z,x,y,w,h,cache.maxSize()) ?: return false
        val count=range.cols*range.rows
        val tiles=ArrayList<Ink>(count)
        var newest=0L
        for(i in 0 until count) {
            val tile=local(range.key(i)) ?: return false
            newest=max(newest,tile.arrived)
            tiles.add(tile)
        }
        val fade=if(live && invalidate!=null)
            DetailZoom.smooth((android.os.SystemClock.uptimeMillis()-newest)/380.0) else 1f
        if(fade<1f)invalidate?.invoke()
        filter.alpha=(255*opacity*fade).roundToInt()
        val n=1 shl z
        val sx=c.width/(w*n)
        val sy=c.height/(h*n)
        for(i in 0 until count) {
            val dx=range.x0+i%range.cols-x*n
            val dy=range.y0+i/range.cols-y*n
            val dst=RectF((dx*sx).toFloat(),(dy*sy).toFloat(),((dx+1)*sx).toFloat(),((dy+1)*sy).toFloat())
            val tile=tiles[i]
            c.drawBitmap(tile.image,null,dst,filter)
            strokes?.add(Stroke(tile.id,dst,filter.alpha,null))
        }
        return true
    }

    // The 3D atlas includes considerable offscreen padding. Keep local levels
    // separate until the GL thread has the exact projected screen corners.
    private var closeLayer:PrecisionAtlas.Surface?=null
    private var closeIds=LongArray(0)
    fun surfaces(x:Double,y:Double,span:Double):List<PrecisionAtlas.Surface> {
        val extent=span*visibleFraction
        if(DetailZoom.city(extent)<=0f)return emptyList()
        val layers=ArrayList<PrecisionAtlas.Surface>(3)
        if(DetailZoom.streets(extent)>0f && atlas.hasClose) {
            val cx=floor((x+span*.5)*16384).toInt()
            val cy=floor((y+span*.5)*16384).toInt()
            val side=if(cache.maxSize()<40)3 else 5
            val left=cx-side/2
            val top=cy-side/2
            val tiles=Array(side*side) { i ->
                local(Key(14,Math.floorMod(left+i%side,16384),top+i/side))
            }
            if(tiles[tiles.size/2]!=null) {
                val ids=LongArray(tiles.size) { tiles[it]?.id ?: 0 }
                val prior=closeLayer?.grid
                if(prior==null || prior.left!=left || prior.top!=top || !ids.contentEquals(closeIds)) {
                    val image=Bitmap.createBitmap(side*384,side*384,Bitmap.Config.ARGB_8888)
                    val canvas=Canvas(image)
                    if(!theme.styled && !theme.imagery)canvas.drawColor(theme.land)
                    tiles.forEachIndexed { i,tile ->
                        if(tile!=null)canvas.drawBitmap(tile.image,i%side*384f,i/side*384f,null)
                    }
                    val grid=DetailGrid(14,left,top,side,BooleanArray(tiles.size) { tiles[it]!=null })
                    closeLayer=PrecisionAtlas.Surface(image,grid,versions.incrementAndGet())
                    closeIds=ids
                }
                closeLayer?.let(layers::add)
            }
        } else closeLayer=null
        atlas.mainSurface?.let(layers::add)
        atlas.parentSurface?.let(layers::add)
        return layers
    }

    fun sheet(c:Canvas,left:Double,top:Double,span:Double,height:Double,complete:Boolean,
              invalidate:(()->Unit)?=null,strokes:MutableList<Stroke>?=null):Boolean {
        val extent=max(span,height)*visibleFraction
        streetWindow(left+span*.5,top+height*.5,extent)
        if(!atlas.draw(c,left,top,span,height,complete,invalidate,strokes))return false
        if(atlas.hasClose && visibleFraction==1.0)
            layer(c,left,top,span,height,14,DetailZoom.streets(extent),invalidate,strokes)
        return true
    }

    fun draw(c:Canvas,left:Double,top:Double,span:Double,height:Double,
             invalidate:(()->Unit)?=null,strokes:MutableList<Stroke>?=null):Boolean {
        if(span<=0 || height<=0 || !span.isFinite() || !height.isFinite())return false
        if(sheet(c,left,top,span,height,true,invalidate,strokes))return true
        if(frozen?.isEmpty()==true)return false
        val extent=max(span,height)
        val detail=DetailZoom.at(extent,max(c.width,c.height))
        val street=DetailZoom.streets(extent)
        val zoom=if(street>0f)14 else detail.level
        var painted=false
        // Atlas pages and ordinary cache entries obey the same all-cells rule.
        // Prefer one complete parent over a mosaic of ancestors and children.
        if(detail.strength>0f && (!live || cache.size()>0)) {
            val ceiling=if(visibleFraction<1.0)min(zoom,12) else zoom
            for(z in ceiling downTo max(6,ceiling-4)) {
                if(z==13 && atlas.ready)continue
                val alpha=if(z==14)street else detail.strength
                if(layer(c,left,top,span,height,z,alpha,invalidate,strokes)) {
                    painted=true
                    break
                }
            }
        }
        return sheet(c,left,top,span,height,false,invalidate,strokes) || painted
    }

    companion object {
        private val versions=java.util.concurrent.atomic.AtomicLong()
        const val LIMIT = 3_145_728
    }
}
