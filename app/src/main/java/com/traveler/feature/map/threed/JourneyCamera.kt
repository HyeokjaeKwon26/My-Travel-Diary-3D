package com.traveler.feature.map.threed

import com.traveler.core.model.TransportMode
import com.traveler.feature.map.renderer.TravelPlaybackState
import kotlin.math.*

data class JourneyFrame(val focus: Vec3, val distance: Double)

/** Pure random-access camera: seeking, frame rate and video encoding cannot change framing. */
class JourneyCamera(private val scene: SceneGeometry) {
    private val episodeStarts = scene.timeline.episodes.runningFold(scene.timeline.titleCard?.durationSeconds ?: 0f) { sum, e -> sum + e.durationStorySeconds }
    private val routeRadius = scene.routes.associate { route ->
        val extent = route.xyz.maxOfOrNull { (it-route.xyz.first()).length() } ?: 0.0
        val wide = route.mode == TransportMode.AIRPLANE || route.id.startsWith("bridge_")
        val minimum = if (route.mode == TransportMode.WALK || route.mode == TransportMode.RUN) 650.0 else 2200.0
        route.episodeIndex to if(wide) max(extent, 12_000.0/EarthGeometry.R)
            else {
                // A compressed motorway leg needs regional context: a fixed 9 km window
                // can leave the viewport in a fraction of a story second.
                val horizon = max(9000.0, route.distances.lastOrNull().orEmptyDistance()*.12)
                (extent*1.2).coerceIn(minimum/EarthGeometry.R,horizon/EarthGeometry.R)
            }
    }

    private fun Double?.orEmptyDistance() = this ?: 0.0

    private fun smooth(t:Double)=com.traveler.feature.video.CameraRail.ease(t)
    private fun blend(a:JourneyFrame,b:JourneyFrame,f:Double):JourneyFrame {
        val position=CameraTransition.focus(a.focus,b.focus,f)
        return JourneyFrame(position,exp(ln(a.distance)*(1-f)+ln(b.distance)*f))
    }

    private val spline = com.traveler.feature.video.LiveCamera<JourneyFrame>()
    internal fun live(state: TravelPlaybackState?, width: Int, height: Int, position: Vec3? = null): JourneyFrame {
        val raw = frameAt(state, width, height, position)
        if (state == null || state.isTitleCardActive || state.isEndCardActive) return raw
        val timeline = scene.timeline
        val start = timeline.titleCard?.durationSeconds ?: 0f
        val end = max(start,timeline.totalStoryDurationSeconds-(timeline.endCard?.durationSeconds ?: 0f)-.001f)
        var pos = Vec3(0.0,0.0,0.0)
        var scale = 0.0
        spline.sample(width,height,state.progress*timeline.totalStoryDurationSeconds,{ t ->
            frame(timeline.evaluateAtStoryTime(t.coerceIn(start,end)),width,height)
        }) { knot,weight ->
            pos += knot.focus*weight
            scale += ln(knot.distance)*weight
        }
        val delta = pos-raw.focus
        val distance = exp(scale)
        val length = delta.length()
        val shift = com.traveler.feature.video.CameraRail.correction(length,distance*.075)
        val center = (raw.focus+delta*(shift/max(1e-14,length))).unit()*raw.focus.length()
        return JourneyFrame(center,distance)
    }

    fun frame(state: TravelPlaybackState?, width: Int, height: Int): JourneyFrame =
        frameAt(state, width, height, null)

    internal fun frameAt(state: TravelPlaybackState?, width: Int, height: Int, position: Vec3?): JourneyFrame {
        // Reserve top/bottom space for transport, photos and playback controls.
        val aspect = max(1,width).toDouble()/max(1,height)
        val fit = max(1.0,1.0/aspect) / .68
        val overview=JourneyFrame(scene.overviewCenter, (scene.overviewDistance*fit).coerceIn(.002,4.0))
        if(state == null) return overview
        if(state.isTitleCardActive) {
            val duration=scene.timeline.titleCard?.durationSeconds ?: return overview
            val seconds=state.progress*scene.timeline.totalStoryDurationSeconds
            val next=frame(scene.timeline.evaluateAtStoryTime(duration+.001f),width,height)
            return blend(overview,next,smooth((seconds-duration+1.2)/1.2))
        }
        if(state.isEndCardActive) {
            val start=scene.timeline.totalStoryDurationSeconds-(scene.timeline.endCard?.durationSeconds ?: return overview)
            val seconds=state.progress*scene.timeline.totalStoryDurationSeconds
            val previous=frame(scene.timeline.evaluateAtStoryTime((start-.001f).coerceAtLeast(0f)),width,height)
            return blend(previous,overview,smooth((seconds-start)/1.2))
        }
        val index = state.episodeIndex
        fun radiusAt(i:Int)=routeRadius[i] ?: routeRadius.entries.minByOrNull { abs(it.key-i) }?.value ?: .001
        val radius=radiusAt(index)
        // A through chapter has no camera of its own. Share the wider
        // framing across the seam instead of zooming into a stationary point.
        fun through(i: Int) = (scene.timeline.episodes.getOrNull(i) as?
            com.traveler.feature.map.story.StoryEpisode.VisitEpisode)?.passThrough == true
        val prior=radiusAt(if (through(index-1)) index-2 else index-1)
        val next=radiusAt(if (through(index+1)) index+2 else index+1)
        val ep = scene.timeline.episodes.getOrNull(index)
        val t = if(ep==null) 1.0 else ((state.storyTimeMs-ep.startTimestampEpochMs).toDouble() /
            max(1,ep.endTimestampEpochMs-ep.startTimestampEpochMs)).coerceIn(0.0,1.0)
        // Start at the wider of adjacent legs, settle once, never oscillate at corners.
        val duration = ep?.durationStorySeconds?.toDouble() ?: 0.0
        val ramp = (1.35 / max(1.0,duration)).coerceIn(.24,.5)
        val settle=smooth(t/ramp)
        val departing=smooth((t-1+ramp)/ramp)
        // Interpolate zoom ratios, avoiding a rapid scale change near the narrow end.
        val floor = max(radius, max(prior,next) * exp(-.65*duration))
        val blended=exp((ln(max(prior,floor))*(1-settle)+ln(floor)*settle)*(1-departing)+ln(max(floor,next))*departing)
        var focus = position ?: scene.position(state)
        val seconds = state.progress * scene.timeline.totalStoryDurationSeconds
        // Only the camera bridges discontinuous episodes; the recorded route and vehicle are untouched.
        for (boundary in listOf(index, index + 1).filter { it in 1 until scene.timeline.episodes.size }) {
            val at = episodeStarts[boundary]
            val window = minOf(.65f, scene.timeline.episodes[boundary - 1].durationStorySeconds * .2f, scene.timeline.episodes[boundary].durationStorySeconds * .2f)
            if (window > 0 && seconds >= at - window && seconds <= at + window) {
                val before = scene.position(scene.timeline.evaluateAtStoryTime(at - window))
                val after = scene.position(scene.timeline.evaluateAtStoryTime(at + window))
                focus = CameraTransition.focus(before, after, smooth(((seconds - at + window) / (2 * window)).toDouble()))
            }
        }
        return JourneyFrame(focus, (blended*2.7*fit).coerceIn(.00035,4.0))
    }
}

/** C1 transition onto the safety floor, always maintaining at least 200 metres. */
internal fun cameraClearance(height: Double, ground: Double): Double {
    val floor = ground + 200.0
    val delta = height - floor
    return when {
        delta >= 50 -> height
        delta <= -50 -> floor
        else -> floor + (delta + 50) * (delta + 50) / 200.0
    }
}
