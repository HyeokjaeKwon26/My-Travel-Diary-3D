package com.traveler.feature.map

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.renderer.TravelPlaybackState
import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.*

/** Offline Natural Earth Admin 1 + Populated Places. The dot on the route is never snapped to a city. */
internal class JourneyPlaces(input: InputStream, private val countries: List<String> = emptyList()) {
    private class Town(val lat: Double, val lon: Double, val name: String)
    private val names: Array<String>
    private val rows: Array<IntArray>
    private val towns = HashMap<Int, MutableList<Town>>()
    private fun key(lat: Int, lon: Int) = (lat + 90) * 360 + Math.floorMod(lon + 180, 360)

    init {
        val data = DataInputStream(input.buffered(65536))
        check(data.readInt() == 0x4c4f4331)
        fun name() = ByteArray(data.readUnsignedShort()).also { data.readFully(it) }.toString(Charsets.UTF_8)
        names = Array(data.readUnsignedShort()) { name() }
        rows = Array(9000) { IntArray(data.readUnsignedShort()) { data.readInt() } }
        repeat(data.readUnsignedShort()) {
            val town = Town(data.readFloat().toDouble(), data.readFloat().toDouble(), name())
            towns.getOrPut(key(floor(town.lat).toInt(),floor(town.lon).toInt())) { ArrayList() }.add(town)
        }
    }

    fun label(state: TravelPlaybackState): String? {
        if (state.isRecordingGap || state.isTitleCardActive || state.isEndCardActive ||
            state.currentVisit?.placeName == "Private place") return null
        return at(state.currentPosition)
    }

    private val displayCountries = countries.distinct().associateWith {
        if (it.length == 2 && it.all(Char::isLetter))
            java.util.Locale("", it).getDisplayCountry(java.util.Locale.KOREAN) else ""
    }

    private fun regionIndex(lat: Double, lon: Double): Int {
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return 0
        val row = rows[((90 - lat) * 50).toInt().coerceIn(0,8999)]
        val col = ((180 + lon) * 50).toInt().coerceIn(0,17999)
        val index = row.binarySearch((col shl 16) or 65535).let { if (it < 0) -it-2 else it }
        return row[index] and 65535
    }

    fun country(state: TravelPlaybackState): String? {
        if (state.isRecordingGap || state.isTitleCardActive || state.isEndCardActive ||
            state.currentVisit?.placeName == "Private place") return null
        val point = state.currentPosition
        val key = countries.getOrNull(regionIndex(point.latitude,point.longitude)) ?: return null
        return displayCountries[key]?.takeIf { it.isNotBlank() }
    }

    // Compare the actual atlas record, not two translated strings (which can coincide).
    fun sameRegion(a: GeoPoint, b: GeoPoint): Boolean {
        val id = regionIndex(a.latitude, a.longitude)
        return names[id].isNotBlank() && id == regionIndex(b.latitude, b.longitude)
    }

    fun travelRegion(point: GeoPoint): String? {
        return regionName(regionIndex(point.latitude, point.longitude))
    }

    fun nation(id: Int) = displayCountries[countries.getOrNull(id)]?.takeIf { it.isNotBlank() }

    fun regionName(id: Int): String? {
        val name = names.getOrNull(id)?.takeIf { it.isNotBlank() } ?: return null
        // Disambiguate e.g. New York State from the city in the travel caption.
        return if (countries.getOrNull(id) == "US" && !name.endsWith("주") &&
            name != "컬럼비아 특별구" && !name.contains("워싱턴 D")) name + "주" else name
    }

    fun area(point:GeoPoint):String? = names[regionIndex(point.latitude,point.longitude)].ifBlank { null }

    fun at(point: GeoPoint): String? {
        val lat = point.latitude
        val lon = point.longitude
        val region = names[regionIndex(lat,lon)]
        if (region.isBlank()) return null // Open water or unresolved small islands
        val scale = cos(Math.toRadians(lat))
        val x = floor(lon).toInt()
        val y = floor(lat).toInt()
        var best = .075 * .075 // Only add nearby city centres within ~8 km.
        var near: String? = null
        for (j in y-1..y+1) for (i in x-1..x+1) {
            val group = towns[key(j,i)] ?: continue
            for (town in group) {
                val dx = (town.lon-lon).let { if (it > 180) it-360 else if (it < -180) it+360 else it } * scale
                val dy = town.lat-lat
                val distance = dx*dx + dy*dy
                if (distance < best) { near = town.name; best = distance }
            }
        }
        val city = near ?: return region
        if (region.contains(city) || city.contains(region)) return region
        return "$region · $city 인근"
    }

    companion object {
        @Volatile private var cache: JourneyPlaces? = null
        fun load(context: Context): JourneyPlaces = cache ?: synchronized(this) {
            cache ?: run {
                val codes = context.assets.open("places/countries.txt").bufferedReader().use { it.readLines() }
                context.assets.open("places/regions.bin").use { JourneyPlaces(it,codes) }
            }.also { cache = it }
        }
    }
}
