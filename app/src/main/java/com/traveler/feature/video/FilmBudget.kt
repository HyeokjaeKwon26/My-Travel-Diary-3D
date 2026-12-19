package com.traveler.feature.video

import android.content.Context
import android.os.SystemClock
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class FilmBudget(val mib: Long, val short: Boolean, val etaSeconds: Float?) {
    companion object {
        fun estimate(size: VideoResolution, fps: Int, music: Boolean, seconds: Float, free: Long, ratio: Float): FilmBudget {
            val rate = (if (maxOf(size.width,size.height) == 1920) 12_000_000 else 6_000_000) * (fps / 30) +
                (if (music) 128_000 else 0)
            val bytes = (seconds.toDouble() * rate / 8).toLong()
            return FilmBudget((bytes + 1048575) / 1048576, free > 0 && free < bytes + bytes / 10 + 16777216,
                ratio.takeIf { it > 0 }?.let { seconds * it })
        }
        private fun key(size: VideoResolution, fps: Int) = "encode-${size.name}-$fps"
        fun read(c: Context, size: VideoResolution, fps: Int, music: Boolean, seconds: Float) =
            estimate(size, fps, music, seconds, c.cacheDir.usableSpace,
                c.getSharedPreferences("film-clock",0).getFloat(key(size,fps),0f))

        fun record(c: Context, size: VideoResolution, fps: Int, seconds: Float, start: Long) {
            if (seconds < 1f) return
            val ratio = (SystemClock.elapsedRealtime()-start)/1000f/seconds
            val p = c.getSharedPreferences("film-clock",0)
            val k = key(size,fps)
            p.edit().putFloat(k, .65f*ratio + .35f*p.getFloat(k,ratio)).apply()
        }
        suspend fun unavailable(c: Context, photos: List<MediaItem>): Int = photos.count { photo ->
            currentCoroutineContext().ensureActive()
            try { TripMediaFiles.openSource(c,photo)?.use { it.read() < 0 } ?: true }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { true }
        }
    }
}
