package com.traveler.feature.video

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class PendingFramesTest {
    @Test fun delayedAudioOrVideoRetainsLastFrameAndBufferOffsets() {
        for (first in listOf(true, false)) {
            val q = PendingFrames(4)
            val source = ByteBuffer.wrap(byteArrayOf(0, 3, 4, 0))
            source.position(1); source.limit(3)
            q.add(first,source,10,1)
            source.put(1, 9.toByte())
            q.add(!first,source,99,4)
            assertThrows(IllegalStateException::class.java) { q.add(first,source,100,0) }
            val received = mutableListOf<Boolean>()
            q.flush { audio,bytes,t,f ->
                received += audio
                assertArrayEquals(byteArrayOf(if (audio == first) 3 else 9, 4), bytes)
                assertEquals(if (audio == first) 10L else 99L, t)
                assertEquals(if (audio == first) 1 else 4, f)
            }
            assertEquals(listOf(first,!first),received)
            q.flush { _,_,_,_ -> fail("duplicate") }
        }
    }
}
