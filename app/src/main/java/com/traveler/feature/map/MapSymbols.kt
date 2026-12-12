package com.traveler.feature.map

import android.content.Context
import android.graphics.*
import kotlin.math.*
import com.traveler.feature.map.environment.Ecology
import com.traveler.feature.map.environment.LandscapePainter

/** One immutable atlas per theme. Each drawing thread owns its own paint and destination. */
internal class MapSymbols private constructor(val bitmap: Bitmap, pixel: Boolean) {
    private val src = Array(4) { i ->
        val x = i % 2
        val y = i / 2
        Rect(x*bitmap.width/2, y*bitmap.height/2, (x+1)*bitmap.width/2, (y+1)*bitmap.height/2)
    }
    private val pen = Paint().apply { isFilterBitmap = !pixel }
    fun draw(c: Canvas, index: Int, cx: Float, cy: Float, size: Float) {
        val r = size*.5f
        c.drawBitmap(bitmap,src[index],RectF(cx-r,cy-r,cx+r,cy+r),pen)
    }
    companion object {
        private val cache = mutableMapOf<JourneyTheme, MapSymbols>()
        @Synchronized fun get(context: Context, theme: JourneyTheme) = cache.getOrPut(theme) {
            require(theme.styled)
            val options = BitmapFactory.Options().apply { inScaled = false; inSampleSize = 2 }
            val source = BitmapFactory.decodeResource(context.resources,theme.sheet,options)
            val sheet = if (theme == JourneyTheme.REALM) {
                val custom = source.copy(Bitmap.Config.ARGB_8888,true)
                com.traveler.feature.map.environment.RealmArt.landmark(custom)
                source.recycle()
                custom
            } else source
            MapSymbols(sheet, theme == JourneyTheme.PIXEL)
        }
    }
}

/** One artist per map surface. Terrain and route geometry keep their original projection. */
internal class MapArt(context: Context, val theme: JourneyTheme, private val groundOnly: Boolean = false) {
    private val app = context.applicationContext
    val symbols = MapSymbols.get(context,theme)
    val lettering by lazy { MapLettering(app,theme) }
    private val pixel = theme == JourneyTheme.PIXEL
    private var landscape: LandscapePainter? = null
    var ecology: Ecology? = null
        set(value) {
            if (field === value) return
            field = value
            landscape = value?.let { LandscapePainter(theme,it,groundOnly, com.traveler.feature.map.environment.ReliefLight.get(app).Sampler()) }
        }
    private val stroke = Paint().apply {
        isAntiAlias = !pixel
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var left = 0.0
    private var top = 0.0
    private var scale = 1.0
    private var unit = 1f
    fun prepare(x: Double, y: Double, pixels: Double, shortSide: Float) {
        left=x; top=y; scale=pixels; unit=shortSide/360f
        landscape?.prepare(x,y,pixels,shortSide)
    }
    fun paintLand(c: Canvas, path: Path) = landscape?.paintLand(c,path)
    fun relief(c: Canvas) = CanyonRelief.draw(c,app,theme,left,top,scale)
    fun river(c: Canvas, path: Path, name: String, opacity: Float = 1f) {
        fun band(width: Float, color: Int, a: Float) {
            stroke.strokeWidth = width*unit
            stroke.color = color
            stroke.alpha = (a*opacity*255).roundToInt()
            c.drawPath(path,stroke)
        }
        // Restrict the sandstone illustration to the Colorado Plateau.
        val canyon = name.contains("Colorado",true) && left < .197 && left+c.width/scale > .181 &&
            top < .396 && top+c.height/scale > .384
        val width = if (canyon) 9f else 2.8f
        if (canyon) band(width+9f,theme.ink,.27f)
        band(width+3f,theme.land,.93f)
        band(width+1.6f,theme.ink,.86f)
        band(width,theme.water,1f)
        if (canyon) band(width*.47f,0xff8ae7cc.toInt(),.48f)
    }
}
