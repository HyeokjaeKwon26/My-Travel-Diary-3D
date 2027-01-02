package com.traveler.feature.map.threed

import android.content.Context
import android.graphics.*
import com.traveler.core.common.geo.WebMercator
import com.traveler.feature.map.renderer.*
import kotlin.math.*

/** One bounded, reusable local atlas, shared by the screen and video renderer.
 * Geometry comes from bundled cartography; elevation availability never gates the map. */
class OfflineMapDrape(context: Context, private val theme: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL) {
    internal val art = if (theme.styled) com.traveler.feature.map.MapArt(context,theme,groundOnly=true) else null
    private val maps = BundledBasemapCache.load(context)
    private val chart by lazy { com.traveler.feature.map.environment.ChartStore.layer(context) }
    private val base = maps.first
    private val detail = maps.second
    private val surface = if (theme.styled) null else EarthSurface(context,theme)
    private val networks by lazy { MapNetworks(detail) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val geoPaths = WorldPathIndex()
    data class Window(val x: Double, val y: Double, val span: Double) {
        fun visibilityAt(wantedSpan: Double): Float {
            val t=((span/wantedSpan-.34)/.41).coerceIn(0.0,1.0)
            return (t*t*(3-2*t)).toFloat()
        }
        fun overlaps(other: Window): Boolean {
            val dx=x+span*.5-other.x-other.span*.5
            val dy=y+span*.5-other.y-other.span*.5
            return abs(dx-round(dx)) < (span+other.span)*.5 && abs(dy) < (span+other.span)*.5
        }
        fun containsCenter(wx: Double, wy: Double, wantedSpan: Double): Boolean {
            val dx = wx - (x + span / 2)
            val wrapped = dx - round(dx)
            return abs(wrapped) < span * .18 && abs(wy - (y + span / 2)) < span * .18 &&
                wantedSpan / span in .63..1.48
        }
    }

    fun window(latitude: Double, longitude: Double, distance: Double, aspect: Double): Window =
        frameWindow(latitude,longitude,distance,aspect)

    fun rasterize(w: Window, size: Int = 2048, film: Boolean = false): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(theme.water)
        val scale = size / w.span
        val texture = surface?.shader(size,size,w.x,w.y,scale,scale)
        val cityFill = if (theme.styled) null else networks.cities(canvas,w.x,w.y,scale,scale,theme,.55)
        art?.prepare(w.x,w.y,scale,size*.36f)
        fun intersects(minX: Float, maxX: Float, minY: Float, maxY: Float, shift: Int) =
            maxX + shift >= w.x && minX + shift <= w.x + w.span &&
                maxY >= w.y && minY <= w.y + w.span
        fun line(coords: FloatArray, shift: Int, close: Boolean) {
            geoPaths.append(path,coords,w.x-shift,w.y,scale,scale,size,size,close)
        }
        fun polygons(polygons: List<PreparedBasemapPolygon>, urban: Boolean = false) {
            paint.style = Paint.Style.FILL
            for (p in polygons) for (shift in -1..1) {
                if (!intersects(p.minWx,p.maxWx,p.minWy,p.maxWy,shift)) continue
                path.reset(); path.fillType = Path.FillType.EVEN_ODD
                for (ring in p.rings) {
                    if (intersects(ring.minWx,ring.maxWx,ring.minWy,ring.maxWy,shift))
                        line(ring.worldCoords,shift,true)
                }
                paint.color = when {
                    urban -> if (art == null) URBAN else 0x38895931
                    p.isLake -> theme.water
                    else -> theme.land
                }
                paint.shader=if (!urban && !p.isLake) texture else null
                paint.isFilterBitmap=texture!=null
                canvas.drawPath(path,paint)
                paint.shader=null
                if (!urban && !p.isLake) {
                    cityFill?.onLand(canvas,path)
                    art?.paintLand(canvas,path)
                }
                if (!urban) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = art?.theme?.ink ?: 0x75618383
                    canvas.drawPath(path,paint); paint.style = Paint.Style.FILL
                }
            }
        }
        if (!chart.covers(w.x,w.y,w.span,w.span)) {
            polygons(base.polygons)
            if (theme.styled) polygons(detail.polygons,true)
            polygons(base.polygons.filter { it.isLake })
        }
        val coastMix=chart.draw(canvas,w.x,w.y,scale,scale,theme.land,theme.water,art,texture,cityFill)
        art?.relief(canvas)
        fun lines(lines: List<PreparedBasemapBoundary>) {
            paint.style = Paint.Style.STROKE; paint.strokeJoin = Paint.Join.ROUND
            for (b in lines) for (shift in -1..1) {
                if (!intersects(b.minWx,b.maxWx,b.minWy,b.maxWy,shift)) continue
                path.reset(); line(b.worldCoords,shift,false)
                if (b.boundaryType=="RIVER" && coastMix>=1f) continue
                if (b.boundaryType == "RIVER" && art != null) {
                    art.river(canvas,path,b.name,1f-coastMix)
                    continue
                }
                when(b.boundaryType) {
                    "ROAD" -> {
                        paint.color = if (film) Color.rgb(203,199,179) else ROAD_EDGE; paint.strokeWidth = if (film) 4.5f else 6f; canvas.drawPath(path,paint)
                        paint.color = ROAD; paint.strokeWidth = if (film) 2.7f else 3.5f
                    }
                    "RIVER" -> { paint.color = WATER_LINE; paint.alpha=(255*(1f-coastMix)).toInt(); paint.strokeWidth = 3f }
                    else -> { paint.color = BORDER; paint.strokeWidth = 1.7f }
                }
                canvas.drawPath(path,paint)
            }
        }
        surface?.survey?.draw(canvas,w.x,w.y,scale,scale,theme.imagery)
        if (!theme.imagery) lines(base.boundaries)
        if (theme.styled) lines(detail.boundaries)
        else if (theme != com.traveler.feature.map.JourneyTheme.SATELLITE)
            networks.draw(canvas,w.x,w.y,scale,scale,1f-coastMix,theme,.55)
        // All names are projected once in GlLettering, never baked into the terrain.
        return bitmap
    }

    companion object {
        private const val OVERSCAN = 3.5
        internal const val FOV = 42f
        // A square drape includes extra terrain beyond the frustum. Its centre
        // projects to the same screen scale as the flat renderer, across aspects.
        internal val screenFraction = 2.0 * kotlin.math.tan(Math.toRadians(FOV / 2.0)) / OVERSCAN
        internal fun frameWindow(latitude: Double, longitude: Double, distance: Double, aspect: Double): Window {
            val p = WebMercator.project(latitude, longitude)
            // The oblique chase camera sees farther ahead and to the side than a
            // straight rear view. Cover that frustum before falling back to the globe.
            val span = (distance * OVERSCAN * max(1.0, aspect) /
                (2 * PI * cos(Math.toRadians(latitude)).coerceAtLeast(.08))).coerceIn(.0002, .45)
            return Window(p.x - span / 2, p.y - span / 2, span)
        }

        val LAND = Color.rgb(221,229,201)
        val WATER = Color.rgb(123,184,207)
        val URBAN = Color.rgb(228,226,213)
        val COAST = Color.rgb(110,158,163)
        val ROAD = Color.rgb(255,248,220)
        val ROAD_EDGE = Color.rgb(198,165,104)
        val WATER_LINE = Color.rgb(81,152,190)
        val BORDER = Color.rgb(149,154,137)
        val TEXT = Color.rgb(44,62,66)
        val WATER_TEXT = Color.rgb(35,102,139)
    }
}
