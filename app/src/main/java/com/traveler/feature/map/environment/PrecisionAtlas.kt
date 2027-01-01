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
    private val live:Boolean, private val scope:CoroutineScope, private val shelf:RasterShelf?, private val changed:()->Unit
) {
    private data class Page(val key:Key, val image:Bitmap, val cells:BooleanArray,
                            val labels:List<GeoDetail.PublicName>, val id:Long, val since:Long, val wide:Bitmap?)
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
                .filter { it.endsWith(".mvt") }.toSet()
            close=known.orEmpty().any { it.startsWith("14-") }
            cachedVersion=version
        }
        val index=known.orEmpty()
        if(index.none { it.startsWith("13-") }) { available=false;return null }
        val keys=CameraTiles.around(center,radius).filter { it.name in index }
        if(keys.isEmpty())return null
        fun decode(key:Key,anchors:MutableList<VectorInk.Anchor>):Bitmap? {
            val file=pinned?.let { File(it,key.name) }?.takeIf { it.isFile } ?: File(files,key.name)
            if(file.length() !in 1L..GeoDetail.LIMIT.toLong())return null
            return try {
                val bytes=file.readBytes()
                val cached=if(theme==JourneyTheme.ORIGINAL) shelf?.get(bytes,anchors) else null
                cached ?: VectorInk.draw(bytes,theme,anchors)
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
        if(cells.none { it }) { image.recycle();return null }
        val solid=!theme.imagery && !theme.styled
        if(solid && cells.all { it }) image.setHasAlpha(false)
        // Only allocate the extra 5 MiB when a full parent sheet is available.
        // It backs the margins of a tilted or zoomed-out view, never the interior.
        fun margins():Bitmap? {
            if(!solid || radius<2)return null
            val p=center.parent()
            val area=CameraTiles.around(p,1)
            if(area.size!=9 || area.any { it.name !in index })return null
            val wide=Bitmap.createBitmap(1152,1152,Bitmap.Config.ARGB_8888)
            val c=Canvas(wide)
            c.drawColor(theme.land)
            for(key in area) {
                if(live && (!scope.isActive || requested?.let { near(it,center) }!=true)) { wide.recycle(); return null }
                val b=decode(key,mutableListOf()) ?: run { wide.recycle();return null }
                c.drawBitmap(b,Math.floorMod(key.x-p.x+1,n/2)*384f,(key.y-p.y+1)*384f,null)
                b.recycle()
            }
            wide.setHasAlpha(false)
            return wide
        }
        // Nearest cells are decoded first. Limit labels independently of the map geometry.
        return Page(center,image,cells,names.filterNot { it.text.all(Char::isDigit) }.distinctBy { it.text }.groupBy { it.layer }.values.flatMap { it.take(16) },
            -ids.addAndGet(2),android.os.SystemClock.uptimeMillis(),margins())
    }

    fun focus(x:Double,y:Double) {
        if(!available || !x.isFinite() || !y.isFinite() || y !in 0.0..1.0) return
        val key=Key(13, Math.floorMod(floor(x*n).toInt(),n),floor(y*n).toInt().coerceIn(0,n-1))
        if(requested?.let { near(it,key) }==true) return
        requested=key
        if(live) pending.trySend(key) else page=compile(key)
    }

    /** Fast path only when every pixel is covered. Otherwise overlay valid cells
     * after drawing the ordinary parent levels. Never erase a missing cell. */
    fun draw(canvas:Canvas,x:Double,y:Double,w:Double,h:Double,complete:Boolean,
             invalidate:(()->Unit)?=null,strokes:MutableList<GeoDetail.Stroke>?=null):Boolean {
        val span=max(w,h)*n
        if(!available || w<=0 || h<=0 || !span.isFinite() || span>=24) return false
        val cx=x+w/2
        focus(cx,y+h/2)
        val p=page ?: return false
        val cxCell=p.key.x+round(cx-p.key.x.toDouble()/n)*n
        val l=x*n-cxCell+radius
        val t=y*n-p.key.y+radius
        val r=l+w*n
        val b=t+h*n
        if(l>=side || t>=side || r<=0 || b<=0) return false
        val zoomBlend=DetailZoom.smooth((24-span)/10.0)
        var margins=false
        val x0=l-radius+(p.key.x and 1)+2
        val y0=t-radius+(p.key.y and 1)+2
        if(complete) {
            if(zoomBlend<1f || theme.imagery || theme.styled) return false
            margins=l<0 || t<0 || r>side || b>side
            if(!margins && p.image.hasAlpha()) {
                for(row in floor(t).toInt() until ceil(b).toInt())
                    for(col in floor(l).toInt() until ceil(r).toInt())
                        if(!p.cells[row*side+col])margins=true
            }
            if(margins && (p.wide==null || x0<0 || y0<0 || x0+w*n>6 || y0+h*n>6))return false
        }
        val fade=if(live && invalidate!=null) DetailZoom.smooth((android.os.SystemClock.uptimeMillis()-p.since)/240.0) else 1f
        if(complete && fade<1f)return false
        val sx=canvas.width/(w*n)
        val sy=canvas.height/(h*n)
        val rect=RectF((-l*sx).toFloat(),(-t*sy).toFloat(),((side-l)*sx).toFloat(),((side-t)*sy).toFloat())
        paint.alpha=(255*fade*zoomBlend).roundToInt()
        if(margins && p.wide!=null) {
            val area=RectF((-x0*sx).toFloat(),(-y0*sy).toFloat(),((6-x0)*sx).toFloat(),((6-y0)*sy).toFloat())
            canvas.drawBitmap(p.wide,null,area,paint)
            strokes?.add(GeoDetail.Stroke(p.id+1,area,paint.alpha,null))
        }
        canvas.drawBitmap(p.image,null,rect,paint)
        strokes?.add(GeoDetail.Stroke(p.id,rect,paint.alpha,null))
        if(fade<1f) invalidate?.invoke()
        return true
    }
    private companion object { val ids=AtomicLong() }
}
