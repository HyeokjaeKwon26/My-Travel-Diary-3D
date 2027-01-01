package com.traveler.feature.map.renderer

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.*

/**
 * Immutable grid for the second Natural Earth layer. Feature ids occupy one compact
 * array, with no per-cell collections. Negative and unwrapped x values map to the
 * same bucket on either side of the antimeridian.
 */
internal class NetworkGrid(private val detail: PreparedBasemap) {
    private val polygons = detail.polygons.size
    private val start = IntArray(SIDE * SIDE + 1)
    private val ids: IntArray

    companion object {
        private const val SIDE = 256
        private fun cell(v: Double) = floor(v * SIDE).toInt()
        private fun row(v: Double) = cell(v).coerceIn(0, SIDE - 1)
        private fun bucket(x: Int, y: Int) = y * SIDE + (x and (SIDE - 1))

        @Volatile private var shared: NetworkGrid? = null
        fun of(map: PreparedBasemap): NetworkGrid = shared?.takeIf { it.detail === map }
            ?: synchronized(this) {
                shared?.takeIf { it.detail === map } ?: NetworkGrid(map).also { shared = it }
            }
    }

    init {
        populate { bucket, _ -> start[bucket + 1]++ }
        for (i in 1 until start.size) start[i] += start[i - 1]
        ids = IntArray(start.last())
        val next = start.copyOf()
        populate { bucket, id -> ids[next[bucket]++] = id }
    }

    private inline fun populate(put: (Int, Int) -> Unit) {
        for (id in 0 until polygons + detail.boundaries.size) {
            val west: Float
            val east: Float
            val north: Float
            val south: Float
            if (id < polygons) {
                val p = detail.polygons[id]
                if (p.isLake) continue
                west = p.minWx; east = p.maxWx; north = p.minWy; south = p.maxWy
            } else {
                val p = detail.boundaries[id - polygons]
                if (p.boundaryType != "RIVER" && (p.boundaryType != "ROAD" || p.name == "Ferry")) continue
                west = p.minWx; east = p.maxWx; north = p.minWy; south = p.maxWy
            }
            val first = cell(west.toDouble())
            val last = cell(east.toDouble())
            for (y in row(north.toDouble())..row(south.toDouble())) {
                for (x in first..last) put(bucket(x, y), id)
            }
        }
    }

    /** Per-renderer scratch space. A long river can touch many buckets, but is projected only once. */
    inner class Window {
        private val seen = IntArray(polygons + detail.boundaries.size)
        private var stamp = 0
        fun visit(left: Double, top: Double, right: Double, bottom: Double,
                  accept: (id: Int, shift: Double) -> Unit) {
            if (++stamp == 0) { seen.fill(0); stamp = 1 }
            val center = (left + right) * .5
            val first = cell(left)
            val last = cell(right)
            for (y in row(top)..row(bottom)) for (x in first..last) {
                val key = bucket(x, y)
                for (i in start[key] until start[key + 1]) {
                    val id = ids[i]
                    if (seen[id] == stamp) continue
                    seen[id] = stamp
                    val west: Float
                    val east: Float
                    if (id < polygons) {
                        val p = detail.polygons[id]
                        if (p.minWy > bottom || p.maxWy < top) continue
                        west = p.minWx; east = p.maxWx
                    } else {
                        val p = detail.boundaries[id - polygons]
                        if (p.minWy > bottom || p.maxWy < top) continue
                        west = p.minWx; east = p.maxWx
                    }
                    val shift = round(center - (west.toDouble() + east) * .5)
                    if (west + shift <= right && east + shift >= left) accept(id, shift)
                }
            }
        }
    }
}

/** Draw the real built-up areas, rivers and roads under the route. Keep one instance per renderer. */
internal class MapNetworks(private val detail: PreparedBasemap) {
    private val window = NetworkGrid.of(detail).Window()
    private val projection = WorldPathIndex()
    private val urban = Path().apply { fillType = Path.FillType.EVEN_ODD }
    private val water = Path()
    private val roads = Path()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private var x0 = 0.0
    private var y0 = 0.0
    private var scaleX = 0.0
    private var scaleY = 0.0
    private var extentX = 0.0
    private var extentY = 0.0

    /** Project into local pixel space once. The margin covers pans and small continuous zooms. */
    private fun prepare(left: Double, top: Double, sx: Double, sy: Double, w: Int, h: Int) {
        val padX = w / 5 + 12
        val padY = h / 5 + 12
        val width = w + padX * 2
        val height = h + padY * 2
        x0 = left - padX / sx
        y0 = top - padY / sy
        scaleX = sx
        scaleY = sy
        extentX = width / sx
        extentY = height / sy
        urban.rewind()
        water.rewind()
        roads.rewind()
        window.visit(x0, y0, x0 + extentX, y0 + extentY) { id, shift ->
            val origin = x0 - shift
            if (id < detail.polygons.size) {
                for (ring in detail.polygons[id].rings) {
                    projection.append(urban, ring.worldCoords, origin, y0, sx, sy, width, height, true)
                }
            } else {
                val line = detail.boundaries[id - detail.polygons.size]
                val path = if (line.boundaryType == "ROAD") roads else water
                projection.append(path, line.worldCoords, origin, y0, sx, sy, width, height, false)
            }
        }
    }

    private val tint = UrbanTint()

    private fun prepareWindow(canvas: Canvas, left: Double, top: Double, sx: Double, sy: Double,
                              visibleFraction: Double): Double? {
        val w = canvas.width
        val h = canvas.height
        if (w <= 0 || h <= 0 || sx <= 0 || sy <= 0 || !left.isFinite() || !top.isFinite() ||
            !sx.isFinite() || !sy.isFinite()) return null
        val dx = w / sx
        val dy = h / sy
        val span = max(dx, dy * .56) * visibleFraction
        if (span >= .115 || top >= 1.0 || top + dy <= 0.0) return null
        // Anchor the next view in the same world as the cached paths, even if the caller wrapped x.
        val x = left + round(x0 - left)
        if (scaleX == 0.0 || x < x0 + 6 / sx || top < y0 + 6 / sy ||
            x + dx > x0 + extentX - 6 / sx || top + dy > y0 + extentY - 6 / sy ||
            extentX > dx * 2.2 || extentY > dy * 2.2) {
            prepare(x, top, sx, sy, w, h)
        }
        return x
    }

    /** The caller applies this only while drawing land. Keep the frame's paths local to the renderer. */
    @Synchronized
    fun cities(canvas: Canvas, left: Double, top: Double, sx: Double, sy: Double,
               style: com.traveler.feature.map.JourneyTheme, visibleFraction: Double = 1.0): UrbanTint? {
        if (!style.streets || style.imagery || style.styled) return null
        val x = prepareWindow(canvas, left, top, sx, sy, visibleFraction) ?: return null
        val span = max(canvas.width / sx, canvas.height / sy * .56) * visibleFraction
        // At neighborhood scales the precision of the regional urban outline
        // is visible. Soften it continuously to avoid a second inland contour.
        val cityWeight = 1f - .82f * fade(span, .00065, .003)
        val alpha = (fade(span, .013, .095) * cityWeight * 161).roundToInt()
        if (alpha == 0 || urban.isEmpty) return null
        return tint.project(urban, ((x0-x)*sx).toFloat(), ((y0-top)*sy).toFloat(),
            (sx/scaleX).toFloat(), (sy/scaleY).toFloat(), alpha)
    }

    @Synchronized
    fun draw(canvas: Canvas, left: Double, top: Double, sx: Double, sy: Double, rivers: Float = 1f,
             style: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL,
             visibleFraction: Double = 1.0) {
        val x = prepareWindow(canvas, left, top, sx, sy, visibleFraction) ?: return
        val w = canvas.width
        val h = canvas.height
        val span = max(w / sx, h / sy * .56) * visibleFraction
        val rx = sx / scaleX
        val ry = sy / scaleY
        // On the GLES atlas a local cutout can fill the screen. Scale the stroke
        // to its visible fraction so a river is never as wide as the route ribbon.
        val unit = (min(w, h) / 720f).coerceIn(.65f, 3.5f) * visibleFraction.toFloat() / sqrt(rx * ry).toFloat()
        val close = fade(span, .001, .032)
        // Reduce the emphasis of generalized roads at close range. Do not
        // clip crossings or change the geometry of detailed streets or trips.
        val roadWeight = 1f - .56f * fade(span, .00065, .003)
        val streets = if (style.streets) fade(span, .012, .078) * roadWeight else 0f
        val stream = fade(span, .016, .115) * rivers.coerceIn(0f, 1f)
        val save = canvas.save()
        try {
            canvas.translate(((x0 - x) * sx).toFloat(), ((y0 - top) * sy).toFloat())
            canvas.scale(rx.toFloat(), ry.toFloat())
            ink.style = Paint.Style.STROKE
            if (stream > 0f && !water.isEmpty) {
                ink.color = 0xff91c4d8.toInt()
                ink.alpha = (stream * 240).roundToInt()
                ink.strokeWidth = unit * (1.5f + close * 1.1f)
                canvas.drawPath(water, ink)
            }
            if (streets > 0f && !roads.isEmpty) {
                // One casing pass for the whole network keeps junctions open.
                ink.color = 0xffc59b58.toInt()
                ink.alpha = (streets * 148).roundToInt()
                ink.strokeWidth = unit * (1.78f + close * 2.1f)
                canvas.drawPath(roads, ink)
                ink.color = 0xfffff9e9.toInt()
                ink.alpha = (streets * 235).roundToInt()
                ink.strokeWidth = unit * (.89f + close * 1.55f)
                canvas.drawPath(roads, ink)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun fade(span: Double, full: Double, hidden: Double): Float {
        val t = ((hidden - span) / (hidden - full)).coerceIn(0.0, 1.0)
        return (t * t * (3 - 2 * t)).toFloat()
    }
}
