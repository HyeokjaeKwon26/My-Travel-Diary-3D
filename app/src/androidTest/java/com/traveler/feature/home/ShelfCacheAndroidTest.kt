package com.traveler.feature.home

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.model.*
import com.traveler.core.media.*
import com.traveler.feature.trip.PhotoBook
import com.traveler.feature.atlas.AtlasDay
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*

class ShelfCacheAndroidTest {
    @Test fun coldSearchSurvivesEvictionButNeverReusesAnEditedTrip() = runBlocking {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val photo=MediaItem("fish","content://fixture/fish","a.jpg","image/jpeg",null,
            visualFeatures=PhotoVisualFeatures(1L,15f,.5f,emptyList(),category="food",subjectCandidate="Kitchen"))
        val trip=Trip(UUID.randomUUID().toString(),"Trip","2026-01-02","2026-01-02",0.0,
            uncertainDateMedia=listOf(photo),totalMediaCount=1)
        val world=listOf(AtlasDay(trip.id,"Trip","2026-01-02","Day",emptyList(),emptyList(),0.0,0,1,emptyList(),false))
        try {
            val days=LibraryIndex.shelf(c,trip) { ShelfDay.from(PhotoBook.from(trip)) }
            assertEquals(1,ShelfIndex(days,0).search("음식 Kitchen",null,ShelfFilter.ALL).size)
            LibraryIndex.atlas(c,trip,emptyMap()) { world }
            LibraryIndex.trimMemory()
            assertEquals(days,LibraryIndex.shelf(c,trip) { error("expected warm disk cache") })
            assertEquals(world,LibraryIndex.atlas(c,trip,emptyMap()) { error("expected warm atlas") })
            assertTrue(LibraryIndex.atlas(c,trip,mapOf("places" to 1)) { emptyList() }.isEmpty())
            LibraryIndex.changed(trip.id)
            assertTrue(LibraryIndex.shelf(c,trip) { emptyList() }.isEmpty())
        } finally { LibraryIndex.changed(trip.id) }
    }
}
