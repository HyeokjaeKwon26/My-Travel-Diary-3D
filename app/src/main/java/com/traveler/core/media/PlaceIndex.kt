package com.traveler.core.media

import com.traveler.core.common.geo.*
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.*

internal data class Sight(val point: GeoPoint, val kind: String, val name: String,
                          val alias: String, val salience: Int, val distance: Double = 0.0)

/** Read only tiles intersecting a camera's neighbourhood. No directory of user positions. */
internal class PlaceIndex(private val open: () -> InputStream) {
    private val offsets by lazy {
        DataInputStream(open().buffered()).use { data ->
            check(data.readInt() == 0x4d544431)
            IntArray(64801) { data.readInt() }
        }
    }
    // Empty tiles and repeated lookups in a long journey must not evict large cities.
    // Both the total number of retained sites and the number of open cells are bounded.
    private val cache = LinkedHashMap<Int,List<Sight>>(32,.75f,true)
    private var rows = 0

    @Synchronized fun trim() {
        cache.clear()
        rows = 0
    }

    @Synchronized private fun tile(id: Int): List<Sight> {
        cache[id]?.let { return it }
        val length = offsets[id+1] - offsets[id]
        if (length == 0) return emptyList()
        val bytes = ByteArray(length)
        DataInputStream(open()).use { data ->
            var skip = offsets[id]
            while (skip > 0) {
                val n = data.skipBytes(skip)
                check(n > 0)
                skip -= n
            }
            data.readFully(bytes)
        }
        val decoded = GZIPInputStream(bytes.inputStream()).bufferedReader().useLines { rows ->
            rows.map { row ->
                val v = row.split('\t')
                Sight(GeoPoint(v[0].toDouble(),v[1].toDouble()),v[2],v[3],v[4],v[5].toInt())
            }.toList()
        }
        if (decoded.size <= 18000) {
            val oldest = cache.entries.iterator()
            while ((cache.size >= 64 || rows + decoded.size > 18000) && oldest.hasNext()) {
                rows -= oldest.next().value.size
                oldest.remove()
            }
            cache[id] = decoded
            rows += decoded.size
        }
        return decoded
    }

    fun near(p: GeoPoint, metres: Double): List<Sight> {
        val dy = metres / 110000
        val dx = min(180.0,dy / cos(Math.toRadians(abs(p.latitude)+dy)).coerceAtLeast(.000001))
        val ys = floor(p.latitude-dy).toInt().coerceAtLeast(-90)..floor(p.latitude+dy).toInt().coerceAtMost(89)
        val xs = floor(p.longitude-dx).toInt()..floor(p.longitude+dx).toInt()
        return buildList {
            for (y in ys) for (x in xs) {
                for (sight in tile((y+90)*360 + Math.floorMod(x+180,360))) {
                    if (abs(sight.point.latitude-p.latitude) > dy) continue
                    // Avoid a trig calculation for every entry in the latitude strip.
                    val longitudeGap = abs(sight.point.longitude-p.longitude)
                    if (longitudeGap>dx && 360.0-longitudeGap>dx) continue
                    val distance = GeodesicUtils.distanceMeters(sight.point,p)
                    if (distance <= metres) add(sight.copy(distance=distance))
                }
            }
        }.sortedBy { it.distance - min(120,it.salience*3) }
    }
}

internal object WorldPlaces {
    @Volatile var index: PlaceIndex? = null
    // Additional buildings are only evidence for visual matches. Never name a visit from them.
    @Volatile var architecture: PlaceIndex? = null
    fun buildings(p: GeoPoint, radius: Double) =
        runCatching { architecture?.near(p, radius) }.getOrNull().orEmpty()
    fun trim() { index?.trim(); architecture?.trim() }
    fun nearby(p: GeoPoint, radius: Double) = runCatching { index?.near(p,radius) }.getOrNull().orEmpty()

    fun visitName(p: GeoPoint): String? =
        nearby(p,350.0).firstOrNull { it.distance < 95 || it.salience >= 8 }?.name
            ?: OfflineCityResolver.resolveNearestLandmark(p,1.5)?.name
}
