package com.traveler.feature.map.environment

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.terrain.SharedRouteGeometry
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.ceil

/** A render owns this snapshot. Lookup does no I/O, allocation or locking. */
internal class LandCover(
    private val world: CoverGrid?,
    detail: Map<Int, CoverGrid> = emptyMap()
) {
    private val tiles = Array(18 * 36) { detail[it] }
    val count = tiles.count { it != null }

    fun at(latitude: Double, longitude: Double): Int {
        if (latitude !in -90.0..90.0 || !longitude.isFinite()) return 0
        val x = westOffset(longitude)
        val y = 90.0 - latitude
        val row = (y / 10).toInt().coerceAtMost(17)
        val col = (x / 10).toInt().coerceAtMost(35)
        val grid = tiles[row * 36 + col]
        if (grid != null) {
            val value = grid.at(x - col * 10, y - row * 10)
            if (value != 0) return value
        }
        return world?.at(x, y) ?: 0
    }

    fun withTiles(detail: Map<Int, CoverGrid>) = LandCover(world, detail)
}

internal class CoverGrid private constructor(
    private val cells: ByteArray, private val width: Int, private val height: Int,
    private val pixelsPerDegree: Int
) {
    val size get() = cells.size

    fun at(x: Double, y: Double): Int {
        val column = (x * pixelsPerDegree).toInt().coerceIn(0, width - 1)
        val row = (y * pixelsPerDegree).toInt().coerceIn(0, height - 1)
        return cells[row * width + column].toInt()
    }

    companion object {
        fun world(input: InputStream) = read(input, 3600, 1800, 10)

        fun tile(input: InputStream, resolution: Int): CoverGrid {
            require(resolution in 11..240)
            return read(input, resolution * 10, resolution * 10, resolution)
        }

        private fun read(input: InputStream, width: Int, height: Int, resolution: Int): CoverGrid {
            val bytes = ByteArray(width * height)
            DataInputStream(GZIPInputStream(input)).use {
                it.readFully(bytes)
                require(it.read() == -1) // validate gzip trailer and reject expansion beyond the grid
            }
            require(bytes.all { it.toInt() in 0..14 })
            return CoverGrid(bytes, width, height, resolution)
        }
    }
}

private fun westOffset(lon: Double): Double {
    if (lon >= -180 && lon < 180) return lon + 180
    val x = (lon + 180) % 360
    return if (x < 0) x + 360 else x
}

internal fun tileName(index: Int): String {
    require(index in 0 until 18 * 36)
    return "t" + (index / 36).toString().padStart(2, '0') + "_" +
        (index % 36).toString().padStart(2, '0')
}

internal const val MAX_TILES = 24

/** Prefer stops over through-traffic. Never infer a route between unrelated segments.
 * Sample sparse ground arcs on the sphere, including the short crossing of the date line. */
internal fun planEnvironment(model: TravelMapRenderModel): List<Int> {
    val result = linkedSetOf<Int>()
    fun add(point: GeoPoint) {
        val row = ((90 - point.latitude) / 10).toInt().coerceAtMost(17)
        val col = (westOffset(point.longitude) / 10).toInt().coerceAtMost(35)
        result.add(row * 36 + col)
    }
    model.focusedLocation?.let(::add)
    for (visit in model.visits) {
        add(visit.location)
        if (result.size == MAX_TILES) return result.toList()
    }
    for (segment in model.segments) {
        if (segment.effectiveMode == TransportMode.AIRPLANE || segment.isRecordingGap) continue
        val path = SharedRouteGeometry.path(segment)
        for ((index, point) in path.withIndex()) {
            if (index > 0) {
                val from = path[index - 1]
                val steps = ceil(GeodesicUtils.distanceMeters(from, point) / 10_000).toInt().coerceIn(1, 2048)
                for (step in 1 until steps) {
                    add(GeodesicUtils.interpolate(from, point, step.toDouble() / steps))
                    if (result.size == MAX_TILES) return result.toList()
                }
            }
            add(point)
            if (result.size == MAX_TILES) return result.toList()
        }
    }
    return result.toList()
}
