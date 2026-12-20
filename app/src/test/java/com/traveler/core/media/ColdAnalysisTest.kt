package com.traveler.core.media

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ColdAnalysisTest {
    @Test fun extraSlotRequiresEnoughMemoryAndPreservesPowerLimits() {
        val available = 128L * 1024 * 1024
        assertEquals(FramePolicy.PREFETCH,FramePolicy.PIPELINE.forBursts(72,4,available))
        assertEquals(FramePolicy.SERIAL,FramePolicy.SERIAL.forBursts(72,4,available))
        assertEquals(FramePolicy.PIPELINE,FramePolicy.PIPELINE.forBursts(72,4,available / 2))
        assertEquals(FramePolicy.PIPELINE,FramePolicy.PIPELINE.forBursts(4,4,available))
        assertEquals(FramePolicy.PIPELINE,FramePolicy.PIPELINE.forBursts(72,1,available))
    }

    @Test fun nextDistinctPhotoCanStartBeforeCurrentInferenceAndCancellationReleasesEveryFrame() = runBlocking<Unit> {
        val processing = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        val duplicate = java.util.concurrent.atomic.AtomicInteger(0)
        val ahead = CompletableDeferred<Unit>()
        try {
            analyzeWindow((0..71).toList(), { index ->
                processing.add(index)
                if (index == 2) ahead.complete(Unit)
                index
            }, { frame -> if (!processing.remove(frame)) duplicate.incrementAndGet() }, FramePolicy.PREFETCH) { index, _ ->
                assertEquals(0,index)
                withTimeout(5000) { ahead.await() }
                throw CancellationException("stop")
            }
            fail("Expected cancellation")
        } catch (_: TimeoutCancellationException) { fail("Next photo was blocked by duplicate") }
        catch (_: CancellationException) { }
        assertEquals(0,duplicate.get())
        assertTrue(processing.isEmpty())
    }

    @Test fun topClassIsIdenticalIncludingTiesAndThresholds() {
        val random = kotlin.random.Random(43551)
        val probes = listOf(floatArrayOf(),floatArrayOf(.55f,.55f),floatArrayOf(-0f,0f),
            floatArrayOf(.95f,.8f,.95f),floatArrayOf(.64f,Float.NaN)) +
            List(48) { FloatArray(20000) { random.nextFloat() } }
        for (scores in probes) assertEquals(scores.indices.maxByOrNull { scores[it] } ?: -1,
            bestLandmarkIndex(scores))
    }
}
