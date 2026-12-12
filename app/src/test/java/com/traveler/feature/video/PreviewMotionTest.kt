package com.traveler.feature.video

import com.traveler.core.media.StoryDurationProfile
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PreviewMotionTest {
    @Test fun seekAndEndAreAbsoluteAndReplayReturnsToTheBeginning() {
        val normal = PreviewRun(4f, 20f, null, 1f, true, true)
        assertEquals(4f, normal.at(0.0), .001f)
        assertEquals(5.15f, normal.at(1.15), .001f)
        assertEquals(20f, normal.at(100.0), .001f)
        assertEquals(0f, PreviewRun(20f, 20f, null, 1f, false, false).start, .001f)
    }

    @Test fun halfOpenLoopContainsEveryFrameAndWrapsAfterAHiccup() {
        val loop = ReviewSpan(3f, 6f)
        val playback = PreviewRun(5f, 20f, loop, 2f, true, false)
        assertEquals(3f, playback.at(1.0), .001f)
        assertEquals(3.5f, playback.at(16.5), .001f)
        for (i in 0..3000) assertTrue(playback.at(i / 30.0) in loop)
        assertEquals(3f, PreviewRun(8f, 20f, loop, .5f, false, false).start, .001f)
    }

    @Test fun invalidTimeAndSpeedCannotReachARenderer() {
        assertTrue(runCatching { ReviewSpan(0f, 0f) }.isFailure)
        assertTrue(runCatching { ReviewSpan(-1f, 0f) }.isFailure)
        assertTrue(runCatching { PreviewRun(0f, 2f, ReviewSpan(1f, 3f), 1f, false, false) }.isFailure)
        assertTrue(runCatching { PreviewRun(Float.NaN, 2f, null, 1f, false, false) }.isFailure)
        assertTrue(runCatching { PreviewRun(0f, 2f, null, 0f, false, false) }.isFailure)
    }

    @Test fun noLoopCanOverflowTheOpeningOrEnd() {
        assertEquals(ReviewSpan(0f, 3.6f), ReviewSpan.around(FilmScene("opening","",1f), 8f))
        assertEquals(8f, ReviewSpan.around(FilmScene("closing","",7f), 8f).end, .001f)
    }

    @Test fun indexedSeekingMatchesTheLinearReference() {
        val list = List(300) { FilmScene("$it","", it * .8f + 1) }
        val index = SceneIndex(list)
        repeat(900) { i ->
            val time = i * .31f
            assertEquals(list.indices.minBy { kotlin.math.abs(list[it].seconds - time) }, index.nearest(time))
            assertEquals(-1, index.photo(time))
        }
    }

    @Test fun endFadeMatchesAcrossAudioChunkSizesInStereo() {
        fun block(n: Int): ByteArray {
            val raw = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
            repeat(n) { raw.putShort(20000).putShort(-20000) }
            return raw.array()
        }
        val total = FilmPcm.sample(8f)
        val a = block(2000)
        val b = block(500)
        val c = block(1500)
        FilmPcm.fade(a, total-2000, total)
        FilmPcm.fade(b, total-2000, total)
        FilmPcm.fade(c, total-1500, total)
        assertArrayEquals(a, b+c)
        val values = ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        assertEquals(-values[0].toInt(), values[1].toInt())
        assertEquals(0, values[3999].toInt())
    }

    @Test fun remappingChangesOnlyTheNewTripAndPreservesMapOnlyDrafts() {
        val full = FilmEdit(listOf("photo","clip"), mapOf("photo" to 6))
        val key = StoryDurationProfile.STANDARD.name
        val short = StoryDurationProfile.SHORT.name
        val source = mapOf(key to full, short to FilmEdit(emptyList()))
        val target = remapDrafts(source, "copy")
        assertEquals(listOf("copy:photo","copy:clip"), target.getValue(key).ids)
        assertEquals(mapOf("copy:photo" to 6), target.getValue(key).holds)
        assertTrue(target.getValue(short).ids.isEmpty())
        assertEquals(listOf("photo","clip"), source.getValue(key).ids)
        assertTrue(runCatching { remapDrafts(mapOf("unknown" to full), "bad") }.isFailure)
    }
}
