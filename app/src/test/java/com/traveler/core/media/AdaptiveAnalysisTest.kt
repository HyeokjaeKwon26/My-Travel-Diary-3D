package com.traveler.core.media
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AdaptiveAnalysisTest {
    @Test fun slowsImmediatelyAndRecoversOneStepAtATime() = runBlocking {
        val modes=mutableListOf<FramePolicy>()
        val frames=mutableListOf<Int>()
        val released=mutableListOf<Int>()
        val input=(0..125).toList()
        adaptiveAnalysis(input,{ it },{ released.add(it) },FramePolicy.PREFETCH,
            { if(modes.size==1) FramePolicy.SERIAL else FramePolicy.PREFETCH },
            { assertEquals(frames.size,released.size); modes.add(it) }) { i,frame ->
                assertEquals(i,frame); frames.add(i)
            }
        assertEquals(input,frames)
        assertEquals(input,released)
        assertEquals(listOf(FramePolicy.PREFETCH,FramePolicy.SERIAL,FramePolicy.SERIAL,FramePolicy.PIPELINE),modes)
    }
}
