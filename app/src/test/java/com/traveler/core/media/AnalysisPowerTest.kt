package com.traveler.core.media

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*

class AnalysisPowerTest {
    @Test fun pressureAndTemperatureTakePriorityOverCores() {
        val free=256L*1024*1024
        assertEquals(FramePolicy.PREFETCH,FramePolicy.choose(1000,8,free,false,false,false))
        assertEquals(FramePolicy.PIPELINE,FramePolicy.choose(80,2,free,false,false,false))
        assertEquals(FramePolicy.SERIAL,FramePolicy.choose(1000,8,free,true,false,false))
        assertEquals(FramePolicy.SERIAL,FramePolicy.choose(1000,8,free,false,true,false))
        assertEquals(FramePolicy.SERIAL,FramePolicy.choose(1000,8,free,false,false,true))
        assertEquals(FramePolicy.SERIAL,FramePolicy.choose(1000,8,10000,false,false,false))
    }
    @Test fun allPoliciesReleaseFramesAndPreserveOrder() = runBlocking {
        for(policy in FramePolicy.entries) {
            val originals=(0..150).toList()
            val order=mutableListOf<Int>()
            val released=mutableListOf<Int>()
            analyzeWindow(originals,{it},{released.add(it)},policy) { index,frame ->
                assertEquals(frame,index)
                order.add(frame)
            }
            assertEquals(originals,order)
            assertEquals(originals,released)
        }
    }
}
