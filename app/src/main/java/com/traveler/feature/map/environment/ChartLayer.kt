package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.feature.map.MapArt
import java.nio.ByteBuffer
import kotlin.math.*

/** Frame-local precision with identical coastal masks for every palette and renderer.
 * Renderer-owned paths never cross threads. Input regions are immutable memory maps. */
internal class ChartLayer(private val regions:Map<Int,ChartRegion>, private val atlas:CoastAtlas?=null) {
    val installed = atlas!=null || regions.isNotEmpty()
    val generation = ChartStore.revision.value
    /** Skip the coarse substrate only if every visible cell will be fully replaced. */
    fun covers(left:Double,top:Double,sx:Double,sy:Double):Boolean {
        if (!installed || max(sx,sy)>.016 || top<0 || top+sy>1) return false
        if (atlas!=null) return true
        for (y in floor(top*16).toInt() until ceil((top+sy)*16).toInt())
            for (x in floor(left*16).toInt() until ceil((left+sx)*16).toInt())
                if (y*16+Math.floorMod(x,16) !in regions) return false
        return true
    }
    private class Shape(val level:Int,val path:Path) {
        val box=RectF().also { path.computeBounds(it,true) }
    }
    private val cache=android.util.LruCache<Int,List<Shape>>(24)
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin=Paint.Join.ROUND; strokeCap=Paint.Cap.ROUND }
    private val matrix=Matrix()
    private val current=Path()
    private fun decode(b:ByteBuffer):List<Shape> {
        val paths=mutableListOf<Shape>()
        while(b.hasRemaining()) {
            val level=b.get().toInt()
            val rings=b.short.toInt() and 65535
            val path=Path().apply { fillType=Path.FillType.EVEN_ODD }
            repeat(rings) {
                var x=0; var y=0
                repeat(b.int) { i ->
                    val x0=x
                    val y0=y
                    x+=b.int
                    y+=b.int
                    // Polygon cuts are not shorelines. Extend only the cut outside
                    // the scissor so antialiasing cannot expose the water below.
                    // Keep the shoreline endpoints and all river coordinates exact.
                    if (i>0 && level<10) {
                        if (x0==x && (x==0 || x==524288)) {
                            val outer=if(x==0) -32768f else 557056f
                            path.lineTo(outer,y0.toFloat())
                            path.lineTo(outer,y.toFloat())
                        } else if (y0==y && (y==0 || y==524288)) {
                            val outer=if(y==0) -32768f else 557056f
                            path.lineTo(x0.toFloat(),outer)
                            path.lineTo(x.toFloat(),outer)
                        }
                    }
                    if (i==0) path.moveTo(x.toFloat(),y.toFloat()) else path.lineTo(x.toFloat(),y.toFloat())
                }
                if(level<10) path.close()
            }
            paths.add(Shape(level,path))
        }
        return paths
    }

    /** Returns coverage for blending out the coarser river strokes. */
    fun draw(c:Canvas,left:Double,top:Double,sx:Double,sy:Double,land:Int,water:Int,art:MapArt?,earth:Shader?=null,
             cities:com.traveler.feature.map.renderer.UrbanTint?=null):Float {
        if (!installed || sx<=0 || sy<=0) return 0f
        val span=max(c.width/sx,c.height/sy)
        val t=((.032-span)/.016).coerceIn(0.0,1.0)
        if(t<=0) return 0f
        val mix=(t*t*t*(10+t*(6*t-15))).toFloat().coerceIn(0f,1f)
        val save=if(mix<1f) c.saveLayerAlpha(0f,0f,c.width.toFloat(),c.height.toFloat(),(255*mix).roundToInt()) else c.save()
        var painted=0.0
        var count=0.0
        val loX=floor(left*256).toInt()
        val loY=floor(top*256).toInt().coerceAtLeast(0)
        val highX=ceil((left+c.width/sx)*256).toInt()
        val highY=ceil((top+c.height/sy)*256).toInt().coerceAtMost(256)
        val unit=(min(c.width,c.height)/650f).coerceIn(.65f,2.4f)
        try {
            for (row in loY until highY) for (col in loX until highX) {
                // Weight by visible pixel area. A one-pixel sliver of a missing
                // neighbour must not change river opacity across the entire map.
                val area=(min(c.width.toDouble(),((col+1)/256.0-left)*sx)-max(0.0,(col/256.0-left)*sx))*
                    (min(c.height.toDouble(),((row+1)/256.0-top)*sy)-max(0.0,(row/256.0-top)*sy))
                if (area<=0) continue
                count+=area
                val x=Math.floorMod(col,256)
                val region=regions[(row shr 4)*16+(x shr 4)]
                val key=row*256+x
                val paths=cache.get(key) ?: decode(
                    region?.tile((row and 15)*16+(x and 15)) ?: atlas?.tile(x,row) ?: continue
                ).also { cache.put(key,it) }
                val l=((col/256.0-left)*sx).toFloat()
                val u=((row/256.0-top)*sy).toFloat()
                val r=(((col+1)/256.0-left)*sx).toFloat()
                val d=(((row+1)/256.0-top)*sy).toFloat()
                val saved=c.save()
                c.clipRect(l,u,r,d)
                c.drawColor(water)
                val scaleX=(sx/134217728).toFloat()
                val scaleY=(sy/134217728).toFloat()
                matrix.setScale(scaleX,scaleY)
                matrix.postTranslate(l,u)
                for (shape in paths) {
                    val b=shape.box
                    if (b.right*scaleX+l < -16 || b.left*scaleX+l > c.width+16 ||
                        b.bottom*scaleY+u < -16 || b.top*scaleY+u > c.height+16) continue
                    current.rewind()
                    shape.path.transform(matrix,current)
                    if(shape.level<10) {
                        val dry=shape.level%2==1
                        pen.style=Paint.Style.FILL
                        pen.color=if(dry) land else water
                        if (dry && earth!=null) {
                            pen.isFilterBitmap=true
                            pen.shader=earth
                        }
                        c.drawPath(current,pen)
                        pen.shader=null
                        if(dry) {
                            cities?.onLand(c,current)
                            art?.paintLand(c,current)
                        }
                        // Clipping edges are artificial. Never stroke the rectangular tile boundary.
                    } else {
                        pen.style=Paint.Style.STROKE
                        pen.strokeWidth=unit*when(shape.level) { 11,12 -> 1.8f;13,14 -> 1.25f;else -> .8f }
                        pen.color=water
                        pen.alpha=if(shape.level<=14) 240 else 174
                        c.drawPath(current,pen)
                    }
                }
                c.restoreToCount(saved)
                // The bundled mask has no river lines. Only an installed regional
                // layer replaces the base river strokes at this location.
                if (region!=null) painted+=area
            }
        } finally { c.restoreToCount(save) }
        return if (count>0) (mix*painted/count).toFloat() else 0f
    }
}
