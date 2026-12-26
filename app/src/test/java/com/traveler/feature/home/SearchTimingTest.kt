package com.traveler.feature.home

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchTimingTest {
    @Test fun rapidKoreanCompositionOnlyPublishesLastInput() = runTest {
        var pending: Job? = null
        val states=mutableListOf<String>()
        for (query in listOf("ㄴ","나","나ㅇ","나이","나이아","나이아ㄱ","나이아가","나이아갈","나이아가라","나이아가라 폭포")) {
            pending?.cancel()
            pending=launch { states += settleSearch(query,1000,false) }
            advanceTimeBy(32)
        }
        assertTrue(states.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf("나이아가라 폭포"),states)
    }
    @Test fun clearSmallListAndSubmitAreInstant() = runTest {
        assertEquals("",settleSearch("",500,false))
        assertEquals("a",settleSearch("a",5,false))
        assertEquals("a",settleSearch("a",500,true))
        assertEquals(0L,currentTime)
    }
}
