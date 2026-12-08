package com.traveler.feature.map

import android.content.Context
import android.graphics.*
import org.json.JSONObject
import kotlin.math.*
import kotlin.random.Random

/** Illustrated hillshade, georeferenced to the bundled Mapzen/USGS elevation grid.
 * Never modifies trip coordinates, the road network, or the height of the 3D mesh. */
internal object CanyonRelief {
    private val cache = mutableMapOf<JourneyTheme,Bitmap>()
    private fun mercator(lat: Double) = (1.0-asinh(tan(Math.toRadians(lat)))/PI)*.5
    private val north = mercator(36.23)
    private val south = mercator(35.96)
    private const val WEST = (180.0-112.25)/360.0
    private const val EAST = (180.0-111.75)/360.0

    fun draw(c: Canvas, context: Context, theme: JourneyTheme, left: Double, top: Double, scale: Double) {
        val box = RectF(((WEST-left)*scale).toFloat(),((north-top)*scale).toFloat(),
            ((EAST-left)*scale).toFloat(),((south-top)*scale).toFloat())
        if (box.width()<36f || !box.intersects(0f,0f,c.width.toFloat(),c.height.toFloat())) return
        val b = synchronized(cache) { cache.getOrPut(theme) { build(context,theme) } }
        c.drawBitmap(b,null,box,Paint().apply { isFilterBitmap=theme!=JourneyTheme.PIXEL })
    }

    private fun build(context: Context, theme: JourneyTheme): Bitmap {
        val json = context.assets.open("terrain/grand_canyon.terrain.json").bufferedReader().use { JSONObject(it.readText()) }
        val rows = json.getInt("rows")
        val cols = json.getInt("columns")
        val heights = json.getJSONArray("heights")
        val dem = FloatArray(rows*cols) { heights.getDouble(it).toFloat() }
        val pixel = theme==JourneyTheme.PIXEL
        val w = if (pixel) 384 else 896
        val h = w*2/3
        val field=FloatArray(w*h)
        val rand=Random(7021)
        val rock = when(theme) {
            JourneyTheme.SCROLL -> intArrayOf(0x543121,0x82402a,0xb05930,0xd57b48,0xc69a65,0xead4a6,0xffeac0)
            JourneyTheme.PIXEL -> intArrayOf(0x392350,0x712c59,0xaf394f,0xdc5143,0xff8047,0xffb053,0xffe28c)
            JourneyTheme.MINI -> intArrayOf(0x632c2a,0xa03924,0xc45328,0xed7433,0xf69947,0xffbc6b,0xffdf92)
            else -> intArrayOf(0x673c35,0x9d4e3a,0xb85636,0xca7449,0xe8925e,0xfbb378,0xffda9f)
        }
        for (y in 0 until h) {
            val gy=y*(rows-1f)/h
            val iy=gy.toInt()
            val fy=gy-iy
            for (x in 0 until w) {
                val gx=x*(cols-1f)/w
                val i=iy*cols+gx.toInt()
                val fx=gx-gx.toInt()
                val a=dem[i]*(1-fx)+dem[i+1]*fx
                val b=dem[i+cols]*(1-fx)+dem[i+cols+1]*fx
                field[y*w+x]=a*(1-fy)+b*fy
            }
        }
        val out=IntArray(w*h)
        val step=if (pixel) 1 else 2
        for (y in step until h-step) for(x in step until w-step) {
            val i=y*w+x
            val z=field[i]
            val dx=field[i+step]-field[i-step]
            val dy=field[i+step*w]-field[i-step*w]
            val edge=min(min(x,w-x),min(y,h-y))/(w*.047f)
            val slope=(abs(dx)+abs(dy))/94f
            val alpha=min(1f,edge)*max(((2110-z)/360f).coerceIn(0f,1f),slope.coerceIn(0f,.88f))
            if (alpha<.03f) continue
            val grain=rand.nextFloat()-.5f
            val light=((dx+dy*.62f)/115f).coerceIn(-1f,1f)
            val terrace=(z/137f)%1f
            val band=if (terrace<.12f) -.86f else if (terrace>.80f) .77f else 0f
            val shade=(3.2f+light*2.45f+(z-1550)/630f+band+grain*.31f).roundToInt().coerceIn(0,6)
            val color=rock[shade]
            val gain=if (pixel) 1f else 1f+grain*.094f
            fun channel(shift: Int) = (((color shr shift) and 255)*gain).toInt().coerceAtMost(255)
            out[i]=((alpha*250).toInt() shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
        val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        b.setPixels(out,0,w,0,0,w,h)
        val c=Canvas(b)
        val symbols=MapSymbols.get(context,theme)
        for (row in 0..10) for(col in 0..15) {
            val x=((col+.45f+rand.nextFloat()*.54f)*w/16).toInt()
            val y=((row+.25f+rand.nextFloat()*.64f)*h/11).toInt()
            val z=field[y*w+x]
            if (x<w*.075f || x>w*.925f || y<h*.09f || y>h*.92f) continue
            if (z in 1220f..1850f && rand.nextFloat()<.69f) {
                val s=w*(.065f+rand.nextFloat()*.105f)
                symbols.draw(c,2,x.toFloat(),y-s*.15f,s)
            } else if (z>2050f && rand.nextFloat()<.5f) {
                val s=w*(.023f+rand.nextFloat()*.044f)
                symbols.draw(c,0,x.toFloat(),y.toFloat(),s)
            }
        }
        return b
    }
}
