package com.traveler.feature.video

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.MediaItem
import com.traveler.feature.map.renderer.PlaybackOverlayContent
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.story.StoryEpisode
import com.traveler.feature.map.story.TravelStoryTimeline
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

/** Linear interpolation in display space, independent of Android so it is testable on the JVM. */
internal fun mixInk(a: Int, b: Int, amount: Float): Int {
    val t = amount.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val x = (a ushr shift) and 255
        return (x + (((b ushr shift) and 255) - x) * t).roundToInt() shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

internal fun easeFilm(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal data class FilmLight(val night: Float, val warmth: Float, val morning: Boolean = false) {
    private fun color(day: Long, dawn: Long, dusk: Long, dark: Long): Int {
        val base = mixInk(day.toInt(), dark.toInt(), night)
        return mixInk(base, (if (morning) dawn else dusk).toInt(), warmth)
    }

    val land = color(0xffefe8dc, 0xffeadcd2, 0xff313347, 0xff1b2233)
    val water = color(0xffb9cad6, 0xffb4c0ce, 0xff1e2538, 0xff111726)
    val road = color(0xffd6cbb8, 0xffd1beb1, 0xff454860, 0xff2c354c)
    val dark = ((land shr 8) and 255) < 142
    val ink = if (dark) 0xfff5efe6.toInt() else 0xff2b2638.toInt()
    val gold = if (dark) 0xfff3b76b.toInt() else 0xffbb682c.toInt()
    val coast = mixInk(water, ink, .26f)

    companion object {
        val PAPER = FilmLight(0f, 0f)

        // Approximate solar elevation at the recorded location. UTC and longitude keep
        // this continuous across time zone borders, even when the zone name is missing.
        fun at(time: Long, latitude: Double, longitude: Double): FilmLight {
            if (time <= 0L || !latitude.isFinite() || !longitude.isFinite()) return PAPER
            val utc = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC)
            val hour = utc.toLocalTime().toSecondOfDay() / 3600.0 + longitude / 15.0
            val angle = Math.toRadians(15 * (hour - 12))
            val decl = Math.toRadians(23.44) * sin(2 * PI * (utc.dayOfYear - 81) / 365.2422)
            val lat = Math.toRadians(latitude)
            val sine = sin(lat)*sin(decl) + cos(lat)*cos(decl)*cos(angle)
            val altitude = Math.toDegrees(asin(sine.coerceIn(-1.0, 1.0))).toFloat()
            val morning = sin(angle) < 0
            val twilight = easeFilm(1f - abs(altitude - (if (morning) 3f else -1f)) / 10f)
            return FilmLight(1f - easeFilm((altitude+9)/20), twilight, morning)
        }
    }
}

internal data class FilmShot(
    val light: FilmLight, val date: String, val title: String, val detail: String,
    val elapsed: Float, val phase: Float, val progress: Float, val media: Float, val mediaPhase: Float,
    val photo: MediaItem? = null, val previousPhoto: MediaItem? = null, val crossfade: Float = 1f
)

internal class FilmDirection(private val timeline: TravelStoryTimeline, private val startDate: String?) {
    private val date = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
    private val starts = FloatArray(timeline.episodes.size)
    private val moments = timeline.photoMoments.sortedBy { it.displayStartStorySeconds }
    private val momentsByEpisode = moments.groupBy { it.parentEpisodeIndex }
    private val captions = timeline.episodes.mapIndexed { index, episode ->
        when (episode) {
            is StoryEpisode.VisitEpisode -> episode.visit.placeName.orEmpty()
            is StoryEpisode.MovementEpisode -> {
                val before = timeline.episodes.getOrNull(index - 1) as? StoryEpisode.VisitEpisode
                val after = timeline.episodes.getOrNull(index + 1) as? StoryEpisode.VisitEpisode
                val a = before?.visit?.takeIf {
                    GeodesicUtils.distanceMeters(it.location, episode.pathPoints.first()) < 1500
                }?.placeName
                val b = after?.visit?.takeIf {
                    GeodesicUtils.distanceMeters(it.location, episode.pathPoints.last()) < 1500
                }?.placeName
                if (!a.isNullOrBlank() && !b.isNullOrBlank() && a != b && !episode.segment.isRecordingGap)
                    "$a  –  $b" else ""
            }
        }.replace(Regex("\\s+"), " ").trim()
    }

    init {
        var cursor = timeline.titleCard?.durationSeconds ?: 0f
        timeline.episodes.forEachIndexed { i, ep ->
            starts[i] = cursor
            cursor += ep.durationStorySeconds
        }
    }

    fun shot(state: TravelPlaybackState, seconds: Float): FilmShot {
        val index = state.episodeIndex
        val episode = timeline.episodes.getOrNull(index)
        val zone = episode?.let { timeline.zoneAt(it, state.storyTimeMs) }
        val local = Instant.ofEpochMilli(state.storyTimeMs).atZone(zone ?: ZoneOffset.UTC)
        val location = if (state.isRecordingGap) state.cameraCenter else state.currentPosition
        val light = FilmLight.at(state.storyTimeMs, location.latitude, location.longitude)
        val day = PlaybackOverlayContent.day(state, timeline, startDate).uppercase(Locale.US)
        val stamp = if (episode == null) "" else day + "   /   " + date.format(local).uppercase(Locale.US) +
            if (zone == null) " UTC" else ""
        val mode = PlaybackOverlayContent.mode(state)
        val name = captions.getOrNull(index).orEmpty()
        val title = when {
            state.isRecordingGap -> mode
            name.isNotBlank() -> name
            state.currentVisit != null -> "Stop"
            else -> mode
        }
        val detail = buildList {
            if (state.currentSegment != null && !state.isRecordingGap && name.isNotBlank()) add(mode)
            if (state.totalTripDistanceMeters > 0) add(PlaybackOverlayContent.distance(state))
        }.joinToString("   ·   ").uppercase(Locale.US)
        val elapsed = seconds - (starts.getOrNull(index) ?: seconds)
        val fraction = state.currentTraveledDistanceMeters / max(1.0, state.totalTripDistanceMeters)
        val group = momentsByEpisode[index].orEmpty()
        val moment = state.activePhoto?.let { photo -> group.firstOrNull {
            it.mediaId == photo.id && it.parentEpisodeIndex == index &&
                seconds >= it.displayStartStorySeconds && seconds < it.displayEndStorySeconds
        } } ?: if (state.currentVisit != null) {
            // The scheduler reserves a 50 ms separator. Keep the outgoing print on its
            // mat for that separator instead of flashing the bare map for one frame.
            val i = group.indexOfLast { it.displayEndStorySeconds <= seconds }
            val prior = group.getOrNull(i)
            val next = group.getOrNull(i+1)
            prior?.takeIf {
                next != null && !it.photo.isVideo && !next.photo.isVideo &&
                    next.displayStartStorySeconds - it.displayEndStorySeconds in 0f..0.08f &&
                    seconds < next.displayStartStorySeconds
            }
        } else null
        val mediaPhase = if (moment == null) 0f else
            ((seconds - moment.displayStartStorySeconds) / max(.001f,moment.durationStorySeconds)).coerceIn(0f,1f)
        // Adjacent prints use the same mat and camera position. Video timing stays
        // anchored to its audio, so never seek ahead or hold a decoded video frame.
        var previous: MediaItem? = null
        var crossfade = 1f
        var media = 0f
        if (moment != null) {
            val i = group.indexOfFirst { it === moment }
            val prior = group.getOrNull(i-1)
            val next = group.getOrNull(i+1)
            val still = state.currentVisit != null && !moment.photo.isVideo
            if (still && prior != null && !prior.photo.isVideo &&
                abs(moment.displayStartStorySeconds - prior.displayEndStorySeconds) <= .08f) {
                previous = prior.photo
                crossfade = easeFilm(mediaPhase * max(2.5f,moment.durationStorySeconds/.30f))
            }
            val contiguous = still && next != null && !next.photo.isVideo &&
                abs(next.displayStartStorySeconds - moment.displayEndStorySeconds) <= .08f
            val enter = if (previous == null) mediaPhase else 1f
            val leave = if (contiguous) 1f else 1f-mediaPhase
            media = easeFilm(min(enter,leave) * max(2.5f,moment.durationStorySeconds/.30f))
        }
        return FilmShot(light, stamp, title, detail, elapsed,
            (elapsed / max(.001f, episode?.durationStorySeconds ?: 1f)).coerceIn(0f, 1f),
            fraction.toFloat().coerceIn(0f, 1f), media, mediaPhase, moment?.photo ?: state.activePhoto, previous, crossfade)
    }
}
