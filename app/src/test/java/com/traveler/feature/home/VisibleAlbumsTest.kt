package com.traveler.feature.home

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class VisibleAlbumsTest {
    @Test fun coalescesOnscreenCardsAndDropsCancelledOnes() = runTest {
        val calls = mutableListOf<List<String>>()
        val albums = VisibleAlbums(backgroundScope, 8) { ids ->
            calls.add(ids)
            ids.associateWith { it.uppercase() }
        }
        val results = listOf("a","b","a","gone").map { async { albums.get(it) } }
        yield()
        results.last().cancel()
        assertEquals(listOf("A","B","A"),results.dropLast(1).awaitAll())
        assertEquals(listOf(listOf("a","b")),calls)
    }

    @Test fun damagedCardDoesNotSuppressNeighboursOrLaterPages() = runTest {
        val albums = VisibleAlbums(backgroundScope, 3) { ids ->
            check("broken" !in ids)
            ids.associateWith { it }
        }
        val keys = listOf("a","broken","b","c","d","e","f","g","h")
        assertEquals(keys.map { it.takeUnless { id -> id == "broken" } },keys.map { async { albums.get(it) } }.awaitAll())
    }
}
