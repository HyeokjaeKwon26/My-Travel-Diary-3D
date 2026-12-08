package com.traveler.feature.map.environment

import android.content.Context
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelPlaybackState
import java.io.DataInputStream
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream
import kotlin.math.*

internal enum class Season { SPRING, SUMMER, AUTUMN, WINTER, WET, DRY }
internal data class Habitat(val cover: Int, val season: Season, val elevation: Int,
    val tropical: Boolean, val dry: Boolean, val snowy: Boolean)

/** Northern meteorological seasons, shifted by six months south of the equator.
 * Tropical foliage uses regional rainfall normals. Snow is a climate cue, never a weather report. */
internal fun habitat(cover: Int, latitude: Double, month: Int, zone: Int, metres: Int,
                     temperature: Double?, rain: Int?, meanRain: Int?): Habitat {
    val south = latitude < 0
    val local = if (south) (month+5)%12+1 else month
    val dry = zone in 4..7 || (zone==0 && cover==10)
    val tropical = zone in 1..3 || (zone==0 && abs(latitude)<23.5 && !dry && metres<1700)
    val season = when {
        tropical -> {
            val aridMonth = when {
                rain!=null && meanRain!=null -> rain < max(60,meanRain*2/3) && rain < 120
                zone==1 -> false
                else -> local in 11..12 || local in 1..3
            }
            if (aridMonth) Season.DRY else Season.WET
        }
        local in 3..5 -> Season.SPRING
        local in 6..8 -> Season.SUMMER
        local in 9..11 -> Season.AUTUMN
        else -> Season.WINTER
    }
    val snowy = cover==11 || zone==30 || (cover!=1 && !dry && !tropical &&
        (temperature?.let { it < -1.5 || (it < 1.0 && metres>1200) }
            ?: (local in listOf(12,1,2) && (abs(latitude)>54 || metres>2000))))
    return Habitat(cover,season,metres,tropical,dry,snowy)
}

/** Independent 0.1° climate/elevation and 0.5° monthly grids. No allocation on disk per journey. */
internal class Climate private constructor(private val zones: ByteArray, private val normals: ByteArray) {
    fun sample(cover: Int, lat: Double, lon: Double, month: Int): Habitat {
        val x = ((lon+180.0)%360.0+360.0)%360.0
        val y = 90.0-lat.coerceIn(-90.0,90.0)
        val i = (y*10).toInt().coerceIn(0,1799)*3600 + (x*10).toInt().coerceIn(0,3599)
        val zone = zones[i].toInt() and 255
        val elevation = (zones[6480000+i].toInt() and 255)*32
        val cell = (y*2).toInt().coerceIn(0,359)*720+(x*2).toInt().coerceIn(0,719)
        val j = (month-1)*CELLS+cell
        val temp = normals[j].toInt() and 255
        val rain = normals[12*CELLS+j].toInt() and 255
        var sum = 0
        var n = 0
        if (zone in 1..3 || (zone==0 && abs(lat)<23.5)) {
            for (m in 12 until 24) {
                val amount = normals[m*CELLS+cell].toInt() and 255
                if (amount!=255) { sum+=amount*2; n++ }
            }
        }
        return habitat(cover,lat,month,zone,elevation,if (temp==255) null else (temp-150)*.5,
            if (rain==255) null else rain*2,if (n==0) null else sum/n)
    }
    companion object {
        private const val CELLS = 720*360
        @Volatile private var shared: Climate? = null
        fun load(context: Context): Climate = shared ?: synchronized(this) {
            fun read(file: String, size: Int) = ByteArray(size).also { bytes ->
                DataInputStream(GZIPInputStream(context.assets.open("environment/$file.bin"))).use {
                    it.readFully(bytes)
                    check(it.read()==-1)
                }
            }
            shared ?: Climate(read("zones",12960000),read("normals",24*CELLS)).also { shared=it }
        }
    }
}

internal class Ecology(private val cover: LandCover, private val climate: Climate, val month: Int) {
    fun at(latitude: Double, longitude: Double) =
        climate.sample(cover.at(latitude,longitude),latitude,longitude,month)
}

internal fun journeyMonth(ms: Long, timezone: String?, longitude: Double): Int {
    val zone = timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: ZoneOffset.ofHours((longitude.coerceIn(-180.0,180.0)/15).roundToInt())
    return Instant.ofEpochMilli(ms).atZone(zone).monthValue
}

/** A single snapshot shared by the entire video. Cache identity changes when the local month changes. */
internal class TripEnvironment(val cover: LandCover, climate: Climate, model: TravelMapRenderModel) {
    private val layers = Array(12) { Ecology(cover,climate,it+1) }
    private val visit = model.visits.minByOrNull { it.startTimestampEpochMs }
    private val leg = model.segments.minByOrNull { it.startTimestampEpochMs }
    private val initial = if (visit!=null && (leg==null || visit.startTimestampEpochMs<=leg.startTimestampEpochMs))
        journeyMonth(visit.startTimestampEpochMs,visit.timezoneId,visit.location.longitude)
        else if (leg!=null) journeyMonth(leg.startTimestampEpochMs,leg.startTimezoneId,leg.startPoint.longitude)
        else 1

    fun frame(state: TravelPlaybackState?): Ecology {
        if (state==null || state.isTitleCardActive) return layers[initial-1]
        val seg = state.currentSegment
        val zone = state.currentVisit?.timezoneId ?: seg?.let {
            if ((state.routeFraction ?: 0.0)<.5) it.startTimezoneId ?: it.endTimezoneId
            else it.endTimezoneId ?: it.startTimezoneId
        }
        return layers[journeyMonth(state.storyTimeMs,zone,state.currentPosition.longitude)-1]
    }
}
