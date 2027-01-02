package com.traveler.feature.map

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.GeometryProvenance
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.renderer.VehicleHeadingCalculator
import com.traveler.feature.map.story.StoryEpisode
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.*

/** Read-only, cell-indexed Natural Earth polygons. Never move a route point to a label. */
internal class ReplayAtlas(private val bytes: ByteBuffer) {
    private fun u(at: Int) = bytes.getShort(at).toInt() and 65535
    private val labels: Array<String>
    private val cells: Int
    private val refs: Int
    private val data: Int
    init {
        require(bytes.getInt(0) == 0x41524331)
        val input = bytes.duplicate()
        input.position(6)
        labels = Array(u(4)) {
            val text = ByteArray(input.short.toInt() and 65535)
            input.get(text)
            text.toString(Charsets.UTF_8)
        }
        cells = input.position()
        refs = cells + 64801 * 4
        data = refs + bytes.getInt(refs - 4) * 4
        require(data in refs until bytes.limit())
    }

    private fun inside(offset: Int, x: Double, y: Double): Boolean {
        var at = offset + 2
        var odd = false
        repeat(u(offset)) {
            val count = u(at)
            at += 2
            var px = u(at + count * 4 - 4)
            var py = u(at + count * 4 - 2)
            repeat(count) {
                val nx = u(at)
                val ny = u(at + 2)
                if ((ny > y) != (py > y) && x < nx + (px - nx) * (y - ny) / (py - ny)) odd = !odd
                px = nx
                py = ny
                at += 4
            }
        }
        return odd
    }

    fun region(point: GeoPoint) = query(point, false)?.toIntOrNull()
    fun water(point: GeoPoint) = query(point, true)
    private fun query(point: GeoPoint, water: Boolean): String? {
        val lat = point.latitude
        val lon = point.longitude
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val key = (floor(lat + 90).toInt().coerceAtMost(179) * 360 +
            floor(lon + 180).toInt().coerceAtMost(359)) * 4 + cells
        val x = lon * 100000
        val y = lat * 100000
        var port: String? = null
        var radius = 5.0
        var sea: String? = null
        for (i in bytes.getInt(key) until bytes.getInt(key + 4)) {
            val a = data + bytes.getInt(refs + i * 4)
            val kind = bytes.get(a).toInt()
            if ((kind != 0) != water || kind == 2 && sea != null) continue
            val l = bytes.getInt(a + 3)
            val b = bytes.getInt(a + 7)
            val r = bytes.getInt(a + 11)
            val t = bytes.getInt(a + 15)
            if (x < l || x > r || y < b || y > t) continue
            val name = labels[u(a + 1)]
            if (kind == 3) {
                val km = hypot((x - (l+r)*.5) * cos(Math.toRadians(lat)), y - (t+b)*.5) * .00111195
                if (km < radius) {
                    radius = km
                    port = name
                }
            } else if (inside(a + 19, (x-l)*65535/(r-l), (y-b)*65535/(t-b))) {
                if (kind != 2) return name
                sea = name
            }
        }
        return port?.let { if (it.last() in '가'..'힣') it + "항" else "$it 항구 인근" } ?: sea
    }

    companion object {
        @Volatile private var instance: ReplayAtlas? = null
        fun load(context: Context): ReplayAtlas = instance ?: synchronized(this) {
            instance ?: context.assets.openFd("places/replay.atlas").use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use {
                    ReplayAtlas(it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
                }
            }.also { instance = it }
        }
    }
}

/** Precompute at spatial intervals. Rendering, seeking and changing speed are O(1) and stateless. */
internal class RouteCaptions(
    private val areas: JourneyPlaces, towns: Localities, chapters: PlaceChapters,
    private val geo: ReplayAtlas
) {
    data class Area(val headline: String, val country: String?)
    private val local = towns.Window()
    private fun land(p: GeoPoint, detailed: Boolean): Area? {
        val id = geo.region(p) ?: return null
        val area = areas.regionName(id) ?: return null
        val country = areas.nation(id)
        if (detailed) {
            val scale = cos(Math.toRadians(p.latitude)).coerceAtLeast(.08)
            var best = 3.0
            var name: String? = null
            for (town in local.around(p, .032, .032/scale)) {
                if (town.peak) continue
                val dist = hypot(Math.IEEEremainder(p.longitude-town.point.longitude,360.0)*scale,
                    p.latitude-town.point.latitude)*111.195
                if (dist < best && geo.region(town.point) == id) {
                    name = town.text
                    best = dist
                }
            }
            if (name != null && name != area) return Area("$name 인근",country)
        }
        return Area(area,country)
    }

    private val episodes = chapters.timeline.episodes
    private val tracks = Array(episodes.size) { index ->
        val ep = episodes[index] as? StoryEpisode.MovementEpisode
        if (ep == null || ep.segment.isRecordingGap || ep.segment.effectiveMode == TransportMode.AIRPLANE ||
            ep.segment.geometryProvenance !in observed || ep.pathPoints.isEmpty()) null
        else prepare(ep)
    }
    private fun prepare(ep: StoryEpisode.MovementEpisode): Array<Area?> {
        val ferry = ep.segment.effectiveMode == TransportMode.FERRY
        val length = ep.totalDistanceMeters
        val count = ceil(length / if (ferry) 150.0 else 400.0).toInt().coerceIn(5,256)
        val detailed = length <= 16000
        val samples = Array(count) { i ->
            val p = VehicleHeadingCalculator.interpolatePointAtDistance(ep.pathPoints,
                ep.cumulativeDistances, length*(i+.5)/count)
            if (ferry) geo.water(p)?.let { Area(it,null) } else land(p,detailed)
        }
        // Close small holes bracketed by the same area. Never cross a segment boundary.
        val threshold = (count / 12).coerceIn(2,8)
        var i = 0
        while (i < count) {
            val start = i++
            while (i < count && samples[start] == samples[i]) i++
            if (i-start < threshold && start > 0 && i < count && samples[start-1] == samples[i]) {
                samples.fill(samples[i],start,i)
            }
        }
        // On a short urban trip many equally close centres may trade places.
        // Choose the containing region when no centre has a meaningful run.
        if (!ferry && detailed && (1 until count).count { samples[it] != samples[it-1] } > 3) {
            for (k in samples.indices) {
                val p = VehicleHeadingCalculator.interpolatePointAtDistance(ep.pathPoints,
                    ep.cumulativeDistances,length*(k+.5)/count)
                samples[k] = land(p,false)
            }
        }
        // The coastline is generalised. Bridge or tunnel samples can briefly fall outside
        // the polygons. Interpolate only the shared context, never the recorded geometry.
        if (!ferry) {
            i = 0
            while (i < count) {
                if (samples[i] != null) { i++; continue }
                val start = i
                while (i < count && samples[i] == null) i++
                val gap = length * (i-start)/count
                val left = samples.getOrNull(start-1)
                val right = samples.getOrNull(i)
                val neighbour = left ?: right
                val shared = when {
                    gap > 5000 -> null
                    left == right -> left
                    left != null && right != null && left.country != null && left.country == right.country ->
                        Area(left.country,null)
                    gap <= 1000 && (left == null || right == null) &&
                        neighbour?.headline?.endsWith(" 인근") == true -> neighbour
                    else -> null
                }
                if (shared != null) samples.fill(shared,start,i)
            }
        }
        return samples
    }
    fun at(index: Int, fraction: Double): Area? {
        val track = tracks.getOrNull(index) ?: return null
        return track[(fraction * track.size).toInt().coerceIn(track.indices)]
    }
    companion object {
        private val observed = setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED)
    }
}
