package com.traveler.feature.map.threed

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class AtlasDisposalTest {
    @Test fun repeatedTeardownHasOneCleanupEvenBeforeFirstTile() {
        val calls = AtomicInteger()
        val done = CountDownLatch(1)
        val worker = MapAtlasWorker({ error("closed") }, {}, { calls.incrementAndGet(); done.countDown() }, {})
        repeat(10) { worker.close() }
        assertTrue(done.await(5,TimeUnit.SECONDS))
        assertEquals(1,calls.get())
    }
}
