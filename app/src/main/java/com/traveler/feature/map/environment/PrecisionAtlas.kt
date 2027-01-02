package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.common.geo.WorldPoint
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.GeoDetail.Key
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Local, bounded viewport cache. Live callers only read a finished bitmap.
 * Misses always leave the lower resolution renderer available. Export is synchronous
 * and receives a read-only snapshot, so its result never depends on wall clock time. */
internal class PrecisionAtlas(
    private val files:File, private val pinned:File?, private val theme:JourneyTheme,
    private val live:Boolean, private val scope:CoroutineScope, private val shelf:RasterShelf?,
    private val library:StreetLibrary?, private val visibleFraction:Double, private val changed:()->Unit
) {
    internal data class Surface(val image:Bitmap, val grid:DetailGrid, val id:Long)
    private data class Page(val key:Key, val image:Bitmap, val cells:BooleanArray,
                            val labels:List<GeoDetail.PublicName>, val id:Long, val since:Long, val wide:Surface?) {
        private val width=image.width/384
        val surface=Surface(image,DetailGrid(13,key.x-width/2,key.y-width/2,width,cells),id)
    }
    val mainSurface get()=page?.surface
    val parentSurface get()=page?.wide
    private val n=8192
    private val radius=if (Runtime.getRuntime().maxMemory() < 160L*1024*1024) 1 else 2
    private val side=radius*2+1
    private val paint=Paint(if(theme==JourneyTheme.PIXEL) 0 else Paint.FILTER_BITMAP_FLAG)
    @Volatile private var page:Page?=null
    @Volatile private var requested:Key?=null
    @Volatile private var available=true
    private val pending=Channel<Key>(Channel.CONFLATED)
    @Volatile private var known:Set<String>?=null
    val hasClose get()=close
    @Volatile private var close=false
    private var cachedVersion=-1L
    @Volatile private var sourceVersion=0L
    private var indexedSource=-1L
    fun invalidateIndex() {
        sourceVersion++
        available=true
        requested=null
    }
    val ready get()=page!=null
    fun contains(key:Key):Boolean {
        val p=page ?: return false
        if(key.z!=13) return false
        val col=Math.floorMod(key.x-p.key.x+radius,n)
        val row=key.y-p.key.y+radius
        return col<side && row in 0 until side && p.cells[row*side+col]
    }
    val labels get()=page?.labels.orEmpty()
    private fun distance(a:Int,b:Int):Int = abs(Math.IEEEremainder((a-b).toDouble(),n.toDouble())).toInt()
    private fun near(a:Key,b:Key)=max(distance(a.x,b.x),abs(a.y-b.y))<radius
    init {
        if (live && pinned!=null) scope.launch {
            var seen=ChartStore.revision.value
            ChartStore.revision.collect { revision ->
                if(revision!=seen) {
                    seen=revision
                    val center=requested
                    reset()
                    if(center!=null) focus((center.x+.5)/n,(center.y+.5)/n)
                    changed()
                }
            }
        }
        if (live) scope.launch {
            for (key in pending) {
                val next=compile(key) ?: continue
                if (isActive && requested?.let { near(it,key) }==true) {
                    // A moving window keeps the previous zoom stable in the overlap.
                    page=if(page==null) next.copy(since=android.os.SystemClock.uptimeMillis()) else next.copy(since=0L)
                    changed()
                }
            }
        }
    }

    /** Invalidate the index on publication or removal, including an initially empty pack. */
    private fun reset() {
        available=true
        requested=null
        page=null
    }

    private fun compile(center:Key):Page? {
        val version=if(live) ChartStore.revision.value else 0L
        val source=sourceVersion
        if(known==null || version!=cachedVersion || source!=indexedSource) {
            indexedSource=source
            known=(pinned?.list().orEmpty().asSequence()+files.list().orEmpty().asSequence())
                .filter { it.endsWith(".mvt") }.toSet() + library?.names.orEmpty()
            close=known.orEmpty().any { it.startsWith("14-") }
            cachedVersion=version
        }
        val index=known.orEmpty()
        if(index.none { it.startsWith("13-") || it.startsWith("12-") }) { available=false;return null }
        val keys=CameraTiles.around(center,radius).filter { it.name in index }
        if(keys.isEmpty() && CameraTiles.around(center.parent(),1).none { it.name in index })return null
        fun decode(key:Key,anchors:MutableList<VectorInk.Anchor>):Bitmap? {
            val file=pinned?.let { File(it,key.name) }?.takeIf { it.isFile } ?: File(files,key.name)
            return try {
                streetBitmap(file,key,library,theme,shelf,anchors)
            } catch (_:Exception) { null }
        }
        val image=Bitmap.createBitmap(side*384,side*384,Bitmap.Config.ARGB_8888)
        val target=Canvas(image)
        val cells=BooleanArray(side*side)
        val names=mutableListOf<GeoDetail.PublicName>()
        for (key in keys) {
            if(live && (!scope.isActive || requested?.let { near(it,center) }!=true)) {
                image.recycle()
                return null
            }
            val anchors=mutableListOf<VectorInk.Anchor>()
            val bitmap=decode(key,anchors) ?: continue
            val col=Math.floorMod(key.x-center.x+radius,n)
            val row=key.y-center.y+radius
            if(!theme.imagery && !theme.styled) target.drawRect(col*384f,row*384f,(col+1)*384f,(row+1)*384f,Paint().apply { color=theme.land })
            target.drawBitmap(bitmap,col*384f,row*384f,null)
            bitmap.recycle()
            cells[row*side+col]=true
            for(a in anchors) names+=GeoDetail.PublicName(WebMercator.unproject(
                WorldPoint((key.x+a.x.toDouble())/n,(key.y+a.y.toDouble())/n)),a.text,a.kind)
        }

        val solid=!theme.imagery && !theme.styled
        if(solid && cells.all { it }) image.setHasAlpha(false)
        // A parent is a separate, independently checked surface. Never paste
        // pieces of the finer page onto it to cover just part of the view.
        val id=-ids.addAndGet(2)
        fun margins():Surface? {
            val p=center.parent()
            // A tilted camera sees farther forward than behind the subject.
            // Allow the parent layer to reach the far corners as well.
            val r=if(visibleFraction<1 && radius==2)2 else 1
            val width=2*r+1
            val area=CameraTiles.around(p,r)
            if(area.none { it.name in index })return null
            val present=BooleanArray(width*width)
            val wide=Bitmap.createBitmap(384*width,384*width,Bitmap.Config.ARGB_8888)
            val c=Canvas(wide)
            if(solid)c.drawColor(theme.land)
            for(key in area) {
                if(live && (!scope.isActive || requested?.let { near(it,center) }!=true)) { wide.recycle(); return null }
                if(key.name !in index)continue
                val b=decode(key,mutableListOf()) ?: continue
                val row=key.y-p.y+r
                val col=Math.floorMod(key.x-p.x+r,n/2)
                present[row*width+col]=true
                c.drawBitmap(b,col*384f,row*384f,null)
                b.recycle()
            }
            if(present.none { it }) { wide.recycle();return null }
            if(solid)wide.setHasAlpha(false)
            return Surface(wide,DetailGrid(12,p.x-r,p.y-r,width,present),id+1)
        }
        val parent=margins()
        if(cells.none { it } && parent==null) { image.recycle();return null }
        // Nearest cells are decoded first. Limit labels independently of the map geometry.
        return Page(center,image,cells,names.filterNot { it.text.all(Char::isDigit) }.distinctBy { it.text }.groupBy { it.layer }.values.flatMap { it.take(16) },
            id,android.os.SystemClock.uptimeMillis(),parent)
    }

    fun focus(x:Double,y:Double) {
        if(!available || !x.isFinite() || !y.isFinite() || y !in 0.0..1.0) return
        val key=Key(13, Math.floorMod(floor(x*n).toInt(),n),floor(y*n).toInt().coerceIn(0,n-1))
        if(requested?.let { near(it,key) }==true) return
        requested=key
        if(live) pending.trySend(key) else page=compile(key)
    }

    /** Either the entire view is drawn from one page or the destination is untouched. */
    fun draw(canvas:Canvas,x:Double,y:Double,w:Double,h:Double,complete:Boolean,
             invalidate:(()->Unit)?=null,strokes:MutableList<GeoDetail.Stroke>?=null):Boolean {
        val extent=max(w,h)*visibleFraction
        val blend=DetailZoom.city(extent)
        if(!available || w<=0 || h<=0 || !extent.isFinite() || blend<=0f)return false
        focus(x+w*.5,y+h*.5)
        val p=page ?: return false
        val surface=when {
            p.surface.grid.clearance(x,y,w,h)>=0 -> p.surface
            p.wide!=null && p.wide.grid.clearance(x,y,w,h)>=0 -> p.wide
            else -> return false
        }
        val fade=if(live && invalidate!=null) DetailZoom.smooth((android.os.SystemClock.uptimeMillis()-p.since)/240.0) else 1f
        if(complete && (blend<1f || fade<1f || theme.imagery || theme.styled))return false
        val grid=surface.grid
        val l=grid.offset(x)
        val t=y*grid.scale-grid.top
        val sx=canvas.width/(w*grid.scale)
        val sy=canvas.height/(h*grid.scale)
        val rect=RectF((-l*sx).toFloat(),(-t*sy).toFloat(),((grid.side-l)*sx).toFloat(),((grid.side-t)*sy).toFloat())
        paint.alpha=(255*fade*blend).roundToInt()
        canvas.drawBitmap(surface.image,null,rect,paint)
        strokes?.add(GeoDetail.Stroke(surface.id,rect,paint.alpha,null))
        if(fade<1f)invalidate?.invoke()
        return true
    }
    private companion object { val ids=AtomicLong() }
}
