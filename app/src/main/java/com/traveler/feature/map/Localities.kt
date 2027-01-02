package com.traveler.feature.map

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import java.nio.ByteBuffer
import kotlin.math.*

/** GeoNames CC BY 4.0. The three spatial indexes are ordered by prominence within each cell.
 * One immutable byte array per process. No parsing a global list of place objects per frame. */
internal class Localities(private val bytes: ByteArray) {
    data class Place(val point: GeoPoint, val text: String, val rank: Int, val peak: Boolean)
    private class Level(val size: Int, val offsets: IntArray)
    private val levels: List<Level>
    init {
        val data = ByteBuffer.wrap(bytes)
        require(data.int == 0x4c4f4332)
        levels = listOf(1,5,30).map { size ->
            val n = 64800/(size*size)+1
            val base = data.position()+4*n
            val offsets = IntArray(n) { base+data.int }
            data.position(offsets.last())
            Level(size,offsets)
        }
        require(!data.hasRemaining())
    }

    /** Cache a margin around the viewport. Panning within it only reprojects the candidates. */
    inner class Window {
        private val candidates = ArrayList<Place>()
        private var lat = -1000.0
        private var lon = 0.0
        private var ry = 0.0
        private var rx = 0.0
        private fun longitudeDelta(a: Double, b: Double) = abs(Math.IEEEremainder(a-b,360.0))

        fun around(center: GeoPoint, latitudeRadius: Double, longitudeRadius: Double): List<Place> {
            val y = latitudeRadius.coerceIn(.012,180.0)
            val x = longitudeRadius.coerceIn(.012,180.0)
            if (abs(center.latitude-lat)+y<=ry && longitudeDelta(center.longitude,lon)+x<=rx &&
                y>=ry*.31 && x>=rx*.31) return candidates
            lat = center.latitude
            lon = center.longitude
            ry = y*1.45
            rx = x*1.45
            val extent = max(x,y)
            val level = levels[if (extent<2.4) 0 else if (extent<14) 1 else 2]
            val side = level.size
            val columns = 360/side
            val west = floor((lon+180-rx)/side).toInt()
            val east = min(west+columns-1,floor((lon+180+rx)/side).toInt())
            val south = max(0,floor((lat+90-ry)/side).toInt())
            val north = min(180/side-1,floor((lat+90+ry)/side).toInt())
            val data = ByteBuffer.wrap(bytes)
            candidates.clear()
            val limit = if (extent < .6) 140 else if (extent < 3) 24 else 10
            for (j in south..north) for (i in west..east) {
                val k = j*columns+Math.floorMod(i,columns)
                data.position(level.offsets[k])
                var used = 0
                while (data.position()<level.offsets[k+1] && used<limit) {
                    val rank = data.get().toInt() and 255
                    val cell = data.short.toInt() and 65535
                    val px = cell%360-180+(data.short.toInt() and 65535)/65536.0
                    val py = cell/360-90+(data.short.toInt() and 65535)/65536.0
                    val flags = data.get().toInt() and 255
                    val n = flags and 127
                    if (abs(py-lat)<=ry && longitudeDelta(px,lon)<=rx) {
                        val name = String(bytes,data.position(),n,Charsets.UTF_8)
                        candidates += Place(GeoPoint(py,px), name, rank, flags>=128)
                        used++
                    }
                    data.position(data.position()+n)
                }
            }
            candidates.sortWith(compareByDescending<Place> { it.rank }.thenBy { it.text })
            return candidates
        }
    }

    companion object {
        @Volatile private var instance: Localities? = null
        fun load(context: Context): Localities = instance ?: synchronized(this) {
            instance ?: Localities(context.assets.open("places/localities.bin").use { it.readBytes() })
                .also { instance = it }
        }
    }
}

/** Window.around orders by decreasing rank. Restrict each pass to its own band,
 * preserving the previous frame's priority only inside that band. */
internal inline fun visitTowns(sorted: List<Localities.Place>, retained: Set<String>,
                              visit: (Localities.Place) -> Unit) {
    if (retained.isEmpty()) {
        for (i in sorted.indices) visit(sorted[i])
        return
    }
    var start = 0
    for (band in 2 downTo 0) {
        val minimum = when (band) { 2 -> 165; 1 -> 110; else -> 0 }
        var end = start
        while (end < sorted.size) {
            val town = sorted[end]
            if (town.rank < minimum) break
            if (town.text in retained) visit(town)
            end++
        }
        for (i in start until end) {
            val town = sorted[i]
            if (town.text !in retained) visit(town)
        }
        start = end
        if (start == sorted.size) return
    }
}
