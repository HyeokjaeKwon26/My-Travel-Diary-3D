package com.traveler.feature.map.environment

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VisibleRequestsTest {
    private val url = "https://tiles.openfreemap.org/planet/fixture/6/12/30.pbf"
    private class Response(url: String, val status: Int, val payload: ByteArray = byteArrayOf(1)) :
        HttpURLConnection(URL(url)) {
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream(): java.io.InputStream = java.io.ByteArrayInputStream(payload)
        override fun getHeaderField(name: String) = if (name == "Retry-After" && status == 429) "5" else null
    }

    @Test fun stationaryViewportWakesOnceAndSharesCooldownOnlyWithThisHost() = runTest {
        val host = TileServer({ testScheduler.currentTime }, { 0 })
        val calls = mutableListOf<Response>()
        val source = MapSource(host, { location ->
            Response(location, if (calls.isEmpty()) 429 else 200).also { calls.add(it) }
        }, StandardTestDispatcher(testScheduler)) { true }
        val requests = VisibleRequests { listOf("visible") }
        var received = 0
        backgroundScope.launch {
            requests.run { source.get(url, 50); received++ }
        }
        requests.changed()
        runCurrent()
        assertEquals(1, calls.size)
        assertTrue(calls.single().closed)
        advanceTimeBy(1_000)
        repeat(8) { requests.changed() }
        runCurrent()
        assertEquals(1, calls.size)
        assertEquals(1, TileServer().request { 1 })
        advanceTimeBy(3_999)
        runCurrent()
        assertEquals(0, received)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, received)
        assertEquals(2, calls.size)
        advanceTimeBy(25_000)
        runCurrent()
        assertEquals(2, calls.size)
    }

    @Test fun hiddenOrDisallowedViewportStopsTimerAndRechecksOnResume() = runTest {
        var enabled = true
        var count = 0
        val requests = VisibleRequests { if (enabled) listOf("a") else emptyList() }
        backgroundScope.launch {
            requests.run { if (++count == 1) throw MapWait(2_000) }
        }
        requests.changed()
        runCurrent()
        enabled = false
        requests.changed()
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, count)
        enabled = true
        requests.changed()
        runCurrent()
        assertEquals(2, count)
    }

    @Test fun leavingViewportCancelsOnlyTheOldTileAndClosingStopsWorkers() = runTest {
        var keys = listOf("a")
        val requests = VisibleRequests { keys }
        val cancelled = mutableListOf<String>()
        val worker = backgroundScope.launch {
            requests.run { key ->
                try { awaitCancellation() } finally { cancelled.add(key) }
            }
        }
        requests.changed()
        runCurrent()
        keys = listOf("a", "b")
        requests.changed()
        runCurrent()
        assertTrue(cancelled.isEmpty())
        keys = listOf("b")
        requests.changed()
        runCurrent()
        assertEquals(listOf("a"), cancelled)
        worker.cancelAndJoin()
        assertEquals(listOf("a", "b"), cancelled)
    }

    @Test fun oneMalformedOversizedOrAbsentTileDoesNotBlockItsNeighbors() = runTest {
        val zipped = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(ByteArray(1000)) }
        }.toByteArray()
        val bodies = listOf(Response(url, 404), Response(url, 200, zipped),
            Response(url, 200, byteArrayOf(31, -117, 0)), Response(url, 200))
        var count = 0
        val source = MapSource(TileServer(), { bodies[count++] }, StandardTestDispatcher(testScheduler)) { true }
        val requests = VisibleRequests { listOf(1, 2, 3, 4) }
        val finished = mutableListOf<Int>()
        backgroundScope.launch {
            requests.run { key -> source.get(url, 50); finished.add(key) }
        }
        requests.changed()
        runCurrent()
        assertEquals(listOf(4), finished)
        assertTrue(bodies.all { it.closed })
    }

    @Test fun totalDeadlineAndProgressiveBackoffResetAfterSuccess() = runTest {
        val server = TileServer({ testScheduler.currentTime }, { 0 })
        suspend fun pause(block: suspend () -> Unit): Long {
            try { server.request(block) } catch (wait: MapWait) { return wait.millis }
            error("Expected a cooldown")
        }
        assertEquals(1_000L, pause { delay(90_000) })
        assertEquals(15_000L, testScheduler.currentTime)
        advanceTimeBy(1_000)
        assertEquals(2_000L, pause { throw IOException() })
        advanceTimeBy(2_000)
        server.request { true }
        assertEquals(1_000L, pause { throw IOException() })
        assertEquals(20_000L, retryAfterMillis("20", -1, 1_000))
        assertEquals(4_000L, retryAfterMillis("date", 5_000, 1_000))
        assertEquals(0L, retryAfterMillis(null, -1, 1_000))
    }

    @Test fun missingDirectoryBlocksOneHostWhileAForbiddenViewportNeverOpensTheTransport() = runTest {
        var calls = 0
        var enabled = false
        val host = TileServer({ testScheduler.currentTime }, { 0 })
        val source = MapSource(host, { location ->
            calls++
            Response(location, 404)
        }, StandardTestDispatcher(testScheduler)) { enabled }
        try {
            source.directoryUrl()
            fail("Permission is off")
        } catch (_: CancellationException) { }
        assertEquals(0, calls)
        enabled = true
        repeat(3) {
            try {
                source.directoryUrl()
                fail("Unavailable TileJSON directory")
            } catch (wait: MapWait) {
                assertEquals(1_000L, wait.millis)
            }
        }
        assertEquals(1, calls)
        advanceTimeBy(1_000)
        try {
            host.request<Unit> { throw MapStatus(503, 45_000) }
            fail("Expected Retry-After to win over local backoff")
        } catch (wait: MapWait) {
            assertEquals(45_000L, wait.millis)
        }
    }
}
