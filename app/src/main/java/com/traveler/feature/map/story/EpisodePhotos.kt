package com.traveler.feature.map.story

import com.traveler.core.media.PhotoStoryMoment

/** Random access to a finished episode. Holds never advance the car or the camera.
 * A seek costs one binary search even on a return trip through thousands of photos.
 */
internal class EpisodePhotos(val windows: List<PhotoStoryMoment>) {
    private val held = DoubleArray(windows.size + 1).also { times ->
        windows.forEachIndexed { i, w -> times[i+1] = times[i] + (w.durationStorySeconds + w.pauseAfterSeconds) }
    }
    val total get() = held.last()

    fun atOrBefore(seconds: Float): Int {
        var low = 0
        var high = windows.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (windows[mid].displayStartStorySeconds <= seconds) low = mid + 1 else high = mid
        }
        return low - 1
    }

    fun elapsed(seconds: Float, slot: Int): Double {
        if (slot < 0) return 0.0
        val w = windows[slot]
        val clock = seconds.toDouble() - w.displayStartStorySeconds
        return held[slot] + clock.coerceIn(0.0, held[slot+1] - held[slot])
    }
}
