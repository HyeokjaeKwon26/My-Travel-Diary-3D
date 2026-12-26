package com.traveler.core.diagnostics

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class SessionMetricsTest {
    @Test fun boundedWindowNearestRankAndIsolatedOutcomes() {
        SessionMetrics.clear()
        try {
            repeat(228) { SessionMetrics.record(Timing(Operation.MAP_TILE, it.toLong(), Outcome.OK)) }
            runCatching { SessionMetrics.measure(Operation.UPDATE) { error("private") } }
            runCatching { SessionMetrics.measure(Operation.UPDATE) { throw CancellationException() } }
            val sample = SessionMetrics.snapshot().associateBy { it.op }
            val map = sample.getValue(Operation.MAP_TILE)
            assertEquals(128, map.successes)
            assertEquals(163L, map.median)
            assertEquals(221L, map.p95)
            val update = sample.getValue(Operation.UPDATE)
            assertNull(update.p95)
            assertEquals(1,update.cancelled)
            assertEquals(1,update.errors)
            assertFalse(sample.toString().contains("private"))
        } finally { SessionMetrics.clear() }
    }
}
