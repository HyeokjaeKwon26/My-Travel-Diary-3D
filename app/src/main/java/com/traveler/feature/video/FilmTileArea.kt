package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.terrain.SharedRouteGeometry
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlin.math.*

/** Conservative world-space mask for export. It includes context around each leg, zoom
 * transitions, polar limits and both sides of the antimeridian. No network requests. */
internal class FilmTileArea(model: TravelMapRenderModel) {
    private val mask = java.util.BitSet(256 * 256)
    private var global = false
    private fun region(points:List<GeoPoint>) {
        if (points.isEmpty() || global) return
        val start = WebMercator.project(points.first())
        var x = start.x
        var west=x; var east=x; var north=start.y; var south=start.y
        for (point in points) {
            val p = WebMercator.project(point)
            x = p.x + round(x-p.x)
            west=min(west,x); east=max(east,x)
            north=min(north,p.y); south=max(south,p.y)
        }
        val margin = max(.012, 3.25 * max(east-west,south-north))
        if (margin >= .5) { global = true; return }
        val left = floor((west-margin)*256).toInt()
        val right = floor((east+margin)*256).toInt()
        val top = floor((north-margin)*256).toInt().coerceIn(0,255)
        val bottom = floor((south+margin)*256).toInt().coerceIn(0,255)
        for (y in top..bottom) for (col in left..right) mask.set(y*256 + (col and 255))
    }
    init {
        model.visits.forEach { region(listOf(it.location)) }
        model.segments.forEach { region(SharedRouteGeometry.path(it)) }
        model.focusedLocation?.let { region(listOf(it)) }
        if (mask.isEmpty) model.photos.mapNotNull { it.location }.forEach { region(listOf(it)) }
    }
    fun contains(name:String):Boolean {
        if (global || mask.isEmpty) return true
        val parts=name.substringBefore('.').split('-')
        if (parts.size != 3) return false
        val z=parts[0].toIntOrNull() ?: return false
        val x=parts[1].toIntOrNull() ?: return false
        val y=parts[2].toIntOrNull() ?: return false
        if (z !in 0..24 || x !in 0 until (1 shl z) || y !in 0 until (1 shl z)) return false
        if (z>=8) return mask[(y shr (z-8))*256 + (x shr (z-8))]
        val size = 1 shl (8-z)
        for (row in y*size until (y+1)*size) {
            val begin=row*256+x*size
            if (mask.nextSetBit(begin) in begin until begin+size) return true
        }
        return false
    }
}
