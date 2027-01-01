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
                         scope: CoroutineScope, private val pinned:File?=null, private val shelf:RasterShelf?=null, private val changed: () -> Unit) {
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
        val cached=if(key.z in 12..13 && theme==JourneyTheme.ORIGINAL) shelf?.get(data,anchors) else null
        val image=cached ?: VectorInk.draw(data,theme,anchors)
        val n=(1 shl key.z).toDouble()
        return Ink(image,anchors.map {
            PublicName(com.traveler.core.common.geo.WebMercator.unproject(
                com.traveler.core.common.geo.WorldPoint((key.x+it.x.toDouble())/n,(key.y+it.y.toDouble())/n)),it.text,it.kind)
        })
    }
    val atlas=PrecisionAtlas(directory,pinned,theme,live,scope,shelf) { publish() }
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
    private val disk = Channel<Unit>(Channel.CONFLATED)
    private val frozen = if (live) null else
        (directory.list().orEmpty().asSequence()+pinned?.list().orEmpty().asSequence()).filter { it.endsWith(".mvt") }.toSet()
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
                    val plan = DetailDemand.plan(keys,forecast) { key ->
                        key in resident || pinned?.let { File(it,key.name).isFile } == true ||
                            File(directory,key.name).isFile
                    }
                    if (keys !== visible || !isActive) continue
                    // Touch chosen residents before admitting another bitmap: otherwise
                    // the first successful read could evict the last visible parent.
                    for (key in plan) if (key in resident) cache.get(key)
                    var dirty = false
                    for (key in plan) {
                        if (atlas.contains(key)) continue
                        if (keys !== visible || !isActive) break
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
        if (file.length() !in 1L..LIMIT.toLong()) return false
        return try {
            cache.put(key,render(key,file.readBytes()))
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

    /** A z13 sheet is a base, not a ceiling. Keep close street-level observations
     * on top when the source contains finer z14 cells. */
    fun sheet(c:Canvas,left:Double,top:Double,span:Double,height:Double,complete:Boolean,
              invalidate:(()->Unit)?=null,strokes:MutableList<Stroke>?=null):Boolean {
        if(!atlas.draw(c,left,top,span,height,complete,invalidate,strokes))return false
        if(!atlas.hasClose)return true
        val detail=DetailZoom.at(max(span,height),max(c.width,c.height))
        if(detail.level!=14 || detail.mix<=0f)return true
        val n=16384
        val w=c.width/(span*n)
        val h=c.height/(height*n)
        for(j in max(0,floor(top*n).toInt()) until min(n,ceil((top+height)*n).toInt()))
            for(i in floor(left*n).toInt() until ceil((left+span)*n).toInt()) {
                val key=Key(14,Math.floorMod(i,n),j)
                val tile=cache.get(key) ?: if(!live && read(key))cache.get(key) ?: continue else continue
                val x=(i-left*n)*w
                val y=(j-top*n)*h
                val rect=RectF(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat())
                val fade=if(!live || invalidate==null)1f else DetailZoom.smooth((android.os.SystemClock.uptimeMillis()-tile.arrived)/380.0)
                filter.alpha=(255*detail.mix*fade).roundToInt()
                c.drawBitmap(tile.image,null,rect,filter)
                strokes?.add(Stroke(tile.id,rect,filter.alpha,null))
                if(fade<1f)invalidate?.invoke()
            }
        return true
    }

    /** Draw the best available ancestor once per patch. Pin the whole export to its snapshot. */
    fun draw(c: Canvas, left: Double, top: Double, span: Double, height: Double,
             invalidate: (() -> Unit)? = null, strokes:MutableList<Stroke>? = null): Boolean {
        if (sheet(c,left,top,span,height,true,invalidate,strokes)) return true
        if (live && cache.size()==0) return sheet(c,left,top,span,height,false,invalidate,strokes)
        if (frozen?.isEmpty()==true || span<=0 || height<=0) return false
        val detail=DetailZoom.at(max(span,height),max(c.width,c.height))
        val zoom=detail.level
        if(detail.strength<=0f) return false
        val n=1 shl zoom
        val w=c.width / (span*n)
        val h=c.height / (height*n)
        val now = android.os.SystemClock.uptimeMillis()
        var painted = false
        var fading = false
        fun lookup(key: Key): Ink? {
            if(atlas.contains(key))return null
            cache.get(key)?.let { return it }
            if (live || !read(key)) return null
            return cache.get(key)
        }
        fun paint(tile:Ink, crop:Rect?, destination:RectF) {
            if (filter.alpha==0) return
            c.drawBitmap(tile.image,crop,destination,filter)
            strokes?.add(Stroke(tile.id,destination,filter.alpha,crop))
        }
        for (j in max(0,floor(top*n).toInt()) until min(n,ceil((top+height)*n).toInt())) {
            for (i in floor(left*n).toInt() until ceil((left+span)*n).toInt()) {
                val key = Key(zoom,Math.floorMod(i,n),j)
                val x=(i-left*n)*w
                val y=(j-top*n)*h
                val target = RectF(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat())
                val exact = lookup(key)
                // 3D dissolves the entire atlas. Live Canvas can also fade individual arrivals.
                val arrival = if (exact==null) 0f else if (invalidate==null || !live) 1f
                    else DetailZoom.smooth((now-exact.arrived)/380.0)
                var mix=arrival
                if (arrival < 1f || detail.mix<1f) {
                    fading = fading || exact!=null && arrival<1f
                    filter.alpha=(255*detail.strength*(1f-arrival)).roundToInt()
                    var ancestor = key.parent()
                    var found = false
                    while (ancestor.z >= max(6,zoom-4)) {
                        val ink = lookup(ancestor)
                        if (ink != null) {
                            // Never fade to a missing parent. Carry the closest available
                            // ancestor across consecutive missing levels.
                            mix=arrival*detail.mix
                            filter.alpha=(255*detail.strength*(1f-mix*mix)).roundToInt()
                            val step=ink.image.width shr (zoom-ancestor.z)
                            val sx=(key.x*step)%ink.image.width
                            val sy=(key.y*step)%ink.image.height
                            paint(ink,Rect(sx,sy,sx+step,sy+step),target)
                            painted=true
                            found=true
                            break
                        }
                        ancestor=ancestor.parent()
                    }
                    if (!found && zoom<14 && arrival<1f) {
                        for (dx in 0..1) for (dy in 0..1) {
                            val child=lookup(Key(zoom+1,key.x*2+dx,key.y*2+dy)) ?: continue
                            val ax=x+dx*w/2
                            val ay=y+dy*h/2
                            paint(child,null,RectF(ax.toFloat(),ay.toFloat(),
                                (ax+w/2).toFloat(),(ay+h/2).toFloat()))
                            painted=true
                        }
                    }
                }
                if (exact != null) {
                    filter.alpha=(255*mix*detail.strength).roundToInt()
                    paint(exact,null,target)
                    painted=true
                }
            }
        }
        if (fading) invalidate?.invoke()
        return sheet(c,left,top,span,height,false,invalidate,strokes) || painted
    }

    companion object {
        private val versions=java.util.concurrent.atomic.AtomicLong()
        const val LIMIT = 3_145_728
    }
}
