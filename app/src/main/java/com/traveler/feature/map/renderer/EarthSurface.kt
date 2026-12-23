package com.traveler.feature.map.renderer

import android.content.Context
import com.traveler.core.common.geo.WebMercator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import android.graphics.*
import android.util.LruCache
import com.traveler.feature.map.JourneyTheme
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.*

/** Integer Web Mercator tiles, with an unwrapped X origin. Never allocate to match world size. */
internal data class SurfaceWindow(val z:Int,val x:Int,val y:Int,val cols:Int,val rows:Int) {
    val n = 1 shl z
    fun contains(view:SurfaceWindow) = view.z == z && view.x >= x && view.y >= y &&
        view.x + view.cols <= x + cols && view.y + view.rows <= y + rows
    fun key(col:Int,row:Int) = (n*n-1)/3 + (y+row)*n + Math.floorMod(x+col,n)
    companion object {
        fun covering(left:Double,top:Double,sx:Double,sy:Double,width:Int,height:Int):SurfaceWindow {
            var zoom=ceil(log2(max(sx,sy)/256.0)).toInt().coerceIn(0,6)
            while (true) {
                val n=1 shl zoom
                val x=floor(left*n-1.0/256).toInt()
                val y=floor(top*n-1.0/256).toInt().coerceIn(0,n-1)
                val cols=ceil((left+width/sx)*n+1.0/256).toInt()-x
                val rows=ceil((top+height/sy)*n+1.0/256).toInt().coerceIn(y+1,n)-y
                if ((cols<=8 && rows<=8) || zoom==0)
                    return SurfaceWindow(zoom,x,y,cols.coerceIn(1,8),rows)
                zoom--
            }
        }
    }
}

/** The same equirectangular source is projected offline for Canvas, GLES and encoded frames.
 * Use vector land polygons as the mask, including the detailed shoreline when installed. */
internal class EarthSurface(context:Context,val style:JourneyTheme) {
    private val assets=context.applicationContext.assets
    val survey=SurveyRelief(assets)
    private var region:SurfaceWindow?=null
    private var texture:BitmapShader?=null
    private val matrix=Matrix()
    private val brush=Paint().apply {
        fun tone(r:Float,g:Float,b:Float,red:Float,green:Float,blue:Float) =
            ColorMatrixColorFilter(floatArrayOf(r,0f,0f,0f,red, 0f,g,0f,0f,green,
                0f,0f,b,0f,blue, 0f,0f,0f,1f,0f))
        colorFilter=when(this@EarthSurface.style) {
            JourneyTheme.ORIGINAL -> tone(.79f,.76f,.71f,48f,55f,73f)
            JourneyTheme.CINEMA -> tone(.87f,.79f,.72f,40f,32f,33f)
            JourneyTheme.HYBRID -> tone(.94f,.94f,.96f,17f,21f,25f)
            else -> null
        }
    }

    fun shader(w:Int,h:Int,left:Double,top:Double,sx:Double,sy:Double):Shader? {
        if (sx<=0 || sy<=0 || !sx.isFinite() || !sy.isFinite() || !left.isFinite() || !top.isFinite()) return null
        val target=SurfaceWindow.covering(left,top,sx,sy,w,h)
        if (region?.contains(target)!=true) {
            val image=Bitmap.createBitmap(target.cols*256,target.rows*256,Bitmap.Config.RGB_565)
            val c=Canvas(image)
            c.drawColor(style.land)
            try {
                val index=directory(assets)
                assets.openFd(FILE).use { descriptor ->
                    descriptor.createInputStream().use { stream ->
                        for (j in 0 until target.rows) for (i in 0 until target.cols) {
                            val id=target.key(i,j)+if(style.imagery) 5461 else 0
                            val entry=index[id]
                            if (entry==0L) continue
                            val bitmap=cache.get(id) ?: run {
                                val bytes=ByteArray(entry.toInt())
                                val buffer=ByteBuffer.wrap(bytes)
                                while (buffer.hasRemaining()) {
                                    val pos=descriptor.startOffset+(entry ushr 32)+buffer.position()
                                    if(stream.channel.read(buffer,pos)<=0) throw IOException("Incomplete map texture")
                                }
                                val opts=BitmapFactory.Options().apply { inPreferredConfig=Bitmap.Config.RGB_565 }
                                val decoded=BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
                                    ?: throw IOException("Cannot read map texture")
                                cache.put(id,decoded)
                                decoded
                            }
                            c.drawBitmap(bitmap,i*256f,j*256f,brush)
                        }
                    }
                }
            } catch (_: IOException) { image.recycle();return null }
            texture=BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
            region=target
        }
        val tile=region ?: return null
        matrix.setScale((sx/(tile.n*256)).toFloat(),(sy/(tile.n*256)).toFloat())
        matrix.postTranslate(((tile.x.toDouble()/tile.n-left)*sx).toFloat(),((tile.y.toDouble()/tile.n-top)*sy).toFloat())
        texture?.setLocalMatrix(matrix)
        return texture
    }

    companion object {
        private const val FILE="environment/earth.atlas"
        private val cache=object:LruCache<Int,Bitmap>(12*1024*1024) {
            override fun sizeOf(key:Int,value:Bitmap)=value.allocationByteCount
        }
        fun trim()=cache.evictAll()

        // A private shader instance keeps the live camera untouched. At most four 256px tiles
        // enter the existing capped cache. No request, location or activity outlives the effect.
        suspend fun prime(context:Context,model:TravelMapRenderModel,theme:JourneyTheme) {
            if (theme.styled) return
            val origin = model.segments.firstOrNull()?.startPoint ?: model.visits.firstOrNull()?.location ?: return
            withContext(Dispatchers.IO) {
                val point = WebMercator.project(origin)
                val scratch = EarthSurface(context.applicationContext,theme)
                currentCoroutineContext().ensureActive()
                scratch.shader(128,128,point.x-.001,point.y-.001,64000.0,64000.0)
                currentCoroutineContext().ensureActive()
                scratch.survey.prime()
            }
        }
        @Volatile private var offsets:LongArray?=null
        private fun directory(assets:android.content.res.AssetManager)=offsets ?: synchronized(this) {
            offsets ?: DataInputStream(assets.open(FILE).buffered()).use { input ->
                if(input.readInt()!=0x45415231) throw IOException("Unknown map texture")
                val entries = LongArray(10922)
                val buffer = ByteArray(entries.size * 8)
                input.readFully(buffer)
                ByteBuffer.wrap(buffer).asLongBuffer().get(entries)
                entries
            }.also { offsets=it }
        }
    }
}
