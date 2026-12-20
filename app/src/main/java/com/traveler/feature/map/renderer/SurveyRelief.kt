package com.traveler.feature.map.renderer

import android.content.res.AssetManager
import android.graphics.*
import kotlin.math.*
import org.json.JSONObject

/** Extra shading only where a bundled elevation survey really exists. Work in
 * Web Mercator and blend into the regional surface at the four survey edges. */
internal class SurveyRelief(private val assets:AssetManager) {
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect=RectF()
    private class Grid(source:JSONObject) {
        val left=(source.getDouble("west")+180)/360
        val right=(source.getDouble("east")+180)/360
        fun y(lat:Double)=(1-asinh(tan(Math.toRadians(lat)))/PI)*.5
        val top=y(source.getDouble("north"))
        val bottom=y(source.getDouble("south"))
        val cols=source.getInt("columns")
        val rows=source.getInt("rows")
        val values=source.getJSONArray("heights").let { a -> FloatArray(rows*cols) { a.getDouble(it).toFloat() } }
        val image by lazy { relief() }
        private fun relief():Bitmap {
            val w=(cols-1)*3
            val h=(rows-1)*3
            val pixels=IntArray(w*h)
            fun cubic(a:Float,b:Float,c:Float,d:Float,t:Float):Float =
                b+.5f*t*(c-a+t*(2*a-5*b+4*c-d+t*(3*(b-c)+d-a)))
            fun sample(x:Int,y:Int)=values[y.coerceIn(0,rows-1)*cols+x.coerceIn(0,cols-1)]
            val dem=FloatArray(w*h)
            for(j in 0 until h) for(i in 0 until w) {
                val x=i/3;val y=j/3;val t=(i%3+.5f)/3
                fun line(r:Int)=cubic(sample(x-1,r),sample(x,r),sample(x+1,r),sample(x+2,r),t)
                dem[j*w+i]=cubic(line(y-1),line(y),line(y+1),line(y+2),(j%3+.5f)/3)
            }
            val high=values.maxOrNull()?:0f
            val low=values.minOrNull()?:0f
            val metres=(40075017*cos(atan(sinh(PI*(1-top-bottom))))).toFloat()
            val east=(2*metres*(right-left)/w).toFloat()
            val south=(2*metres*(bottom-top)/h).toFloat()
            for(j in 1 until h-1) for(i in 1 until w-1) {
                val k=j*w+i
                val dx=(dem[k+1]-dem[k-1])/east
                val dy=(dem[k+w]-dem[k-w])/south
                val light=((.75f+1.25f*dx+.92f*dy)/sqrt(1f+3.8f*(dx*dx+dy*dy))-.75f)
                val gain=(light*116).coerceIn(-117f,62f)
                val elevation=((dem[k]-low)/max(1f,high-low)).coerceIn(0f,1f)
                val edge=min(min(i,w-1-i),min(j,h-1-j))
                val alpha=(min(1f,edge/35f)*min(1f,.29f+abs(light)*1.75f)*238).toInt()
                fun channel(v:Float)=(v+gain).toInt().coerceIn(0,255)
                pixels[k]=Color.argb(alpha,channel(177+43*elevation),channel(119+84*elevation),channel(82+94*elevation))
            }
            return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
        }
    }
    private fun load():List<Grid> = shared ?: synchronized(SurveyRelief::class.java) {
        shared ?: assets.list("terrain").orEmpty().filter { it.endsWith(".terrain.json") }.map {
            Grid(assets.open("terrain/"+it).bufferedReader().use { src -> JSONObject(src.readText()) })
        }.also { shared=it }
    }
    fun draw(canvas:Canvas,x:Double,y:Double,sx:Double,sy:Double,imagery:Boolean) {
        if (sx<64000.0) return
        val weight=((sx-64000.0)/150000.0).coerceIn(0.0,1.0)
        for(grid in load()) {
            val start=x+round((grid.left+grid.right)*.5-x)
            rect.set(((grid.left-start)*sx).toFloat(),((grid.top-y)*sy).toFloat(),
                ((grid.right-start)*sx).toFloat(),((grid.bottom-y)*sy).toFloat())
            if(!rect.intersects(0f,0f,canvas.width.toFloat(),canvas.height.toFloat())) continue
            paint.alpha=(weight*if(imagery) 126 else 255).roundToInt()
            canvas.drawBitmap(grid.image,null,rect,paint)
        }
    }
    companion object { @Volatile private var shared:List<Grid>?=null }
}
