package com.traveler.core.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class UpdateWindowTest {
    @Test fun budgetSurvivesRedirectsAndRepeatedReads() {
        var now = 0L
        val window = UpdateWindow { now }
        assertEquals(15_000,window.timeout())
        now += 34_000_000_000L
        assertEquals(1_000,window.timeout())
        now += 1_000_000_000L
        assertTrue(runCatching { window.timeout() }.exceptionOrNull() is SocketTimeoutException)
    }
    @Test fun dataReleasesDoNotHideAnAppForever() = runBlocking {
        var reads=0
        assertEquals(listOf(14),UpdateWindow.firstAppPage { page ->
            reads++
            if (page==2) 1 to listOf(14) else 30 to emptyList()
        })
        assertEquals(2,reads)
        reads=0
        assertTrue(UpdateWindow.firstAppPage<Int> { reads++; 30 to emptyList() }.isEmpty())
        assertEquals(3, reads)
        reads=0
        assertTrue(UpdateWindow.firstAppPage<Int> { reads++; 2 to emptyList() }.isEmpty())
        assertEquals(1, reads)
    }
}
