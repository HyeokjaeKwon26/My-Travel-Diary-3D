package com.traveler.feature.map.environment

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class EcologyTest {
    @Test fun hemispheresAndSnow() {
        val pine = habitat(4,37.75,1,21,700,-3.0,20,80)
        assertEquals(Season.WINTER,pine.season)
        assertTrue(pine.snowy)
        val south = habitat(4,-33.9,1,14,40,23.0,80,100)
        assertEquals(Season.SUMMER,south.season)
        assertFalse(south.snowy)
        assertEquals(Season.SPRING,habitat(4,-38.0,10,14,30,14.0,30,100).season)
        assertEquals(Season.AUTUMN,habitat(4,38.0,10,14,30,14.0,30,100).season)
        assertFalse(habitat(10,27.0,1,4,1300,-2.0,0,10).snowy)
        assertTrue(habitat(11,-78.0,1,30,1600,null,null,null).snowy)
    }

    @Test fun localRainDefinesTropicalSeasons() {
        fun season(rain:Int) = habitat(3,-5.0,6,3,120,26.0,rain,140).season
        assertEquals(Season.DRY,season(40))
        assertEquals(Season.WET,season(230))
    }

    @Test fun newYearUsesJourneyTimeZone() {
        val time = Instant.parse("2025-12-31T16:30:00Z").toEpochMilli()
        assertEquals(1,journeyMonth(time,"Asia/Seoul",127.0))
        assertEquals(12,journeyMonth(time,"America/Los_Angeles",-118.0))
        assertEquals(1,journeyMonth(time,"invalid",140.0))
        assertEquals(12,journeyMonth(time,null,-175.0))
    }
}
