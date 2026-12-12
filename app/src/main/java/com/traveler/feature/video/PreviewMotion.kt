package com.traveler.feature.video

import kotlin.math.*

/** Positions are absolute story seconds. Only audition playback wraps or changes rate. */
internal data class ReviewSpan(val start: Float, val end: Float) {
    init { require(start >= 0f && end.isFinite() && end > start) }
    val length get() = end - start
    operator fun contains(t: Float) = t >= start && t < end

    companion object {
        fun around(scene: FilmScene, duration: Float): ReviewSpan {
            val a = scene.moment?.displayStartStorySeconds?.minus(.85f) ?: (scene.seconds - 2.6f)
            val b = scene.moment?.displayEndStorySeconds?.plus(.85f) ?: (scene.seconds + 2.6f)
            return ReviewSpan(max(0f, a), min(duration, b))
        }
    }
}

internal class PreviewRun(
    requested: Float, duration: Float, val loop: ReviewSpan?, val rate: Float,
    val sound: Boolean, val music: Boolean
) {
    val span = loop ?: ReviewSpan(0f, duration)
    init {
        require(requested.isFinite() && span.end <= duration && rate in .5f..2f)
    }
    val start = requested.takeIf { it in span && span.end - it > .04f } ?: span.start
    fun at(elapsedStorySeconds: Double): Float {
        val offset = max(0.0, elapsedStorySeconds) + start - span.start
        if (loop == null) return min(span.end, (offset + span.start).toFloat())
        return (offset % span.length + span.start).toFloat().coerceAtMost(Math.nextDown(span.end))
    }
}

/** Locate the scene in O(log n) even during scrubbing of long, photo-heavy trips. */
internal class SceneIndex(private val scenes: List<FilmScene>) {
    private val photos = scenes.withIndex().filter { it.value.moment != null }
    fun photo(at: Float): Int {
        val index = photos.binarySearch { it.value.moment!!.displayStartStorySeconds.compareTo(at) }
        val item = photos.getOrNull(if (index >= 0) index else -index - 2) ?: return -1
        return if (at < item.value.moment!!.displayEndStorySeconds) item.index else -1
    }
    fun nearest(at: Float): Int {
        val index = scenes.binarySearch { it.seconds.compareTo(at) }
        if (index >= 0) return index
        val right = -index - 1
        if (right <= 0) return 0
        if (right == scenes.size) return right - 1
        return if (at - scenes[right-1].seconds <= scenes[right].seconds - at) right - 1 else right
    }
}

internal object FilmPcm {
    const val RATE = 44100
    const val FRAME = 4 // stereo, signed PCM16
    fun sample(seconds: Float) = (seconds.toDouble() * RATE).toLong()

    /** Both the live mixer and AAC encoder end the song at the same point. */
    fun fade(bytes: ByteArray, firstSample: Long, total: Long) {
        val fadeLength = minOf(2L * RATE, total)
        val from = total - fadeLength
        if (firstSample + bytes.size / FRAME <= from || fadeLength == 0L) return
        val values = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (i in 0 until bytes.size / FRAME) {
            val factor = ((total - firstSample - i).toFloat() / fadeLength).coerceIn(0f, 1f)
            for (j in i * 2..i * 2 + 1) values.put(j, (values.get(j) * factor).toInt().toShort())
        }
    }
}
