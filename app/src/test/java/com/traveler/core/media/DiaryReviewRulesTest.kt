package com.traveler.core.media

import com.traveler.core.model.MediaItem
import com.traveler.feature.map.environment.DaylightInk
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class DiaryReviewRulesTest {
    @Test fun visitDayUsesTheSameLocalCalendarAsTheDiary() {
        val time = Instant.parse("2026-12-28T01:00:00Z").toEpochMilli()
        fun day(zone: String?, epoch: Long = time) =
            DiaryReviewRules.visitDay(epoch, zone, "2026-12-26", "2026-12-29")
        assertEquals("2026-12-27", day("America/New_York"))
        assertEquals("2026-12-28", day("Asia/Seoul"))
        assertEquals("2026-12-26", day(null))
        assertEquals("2026-12-26", day("invalid-zone"))
        assertEquals("2026-12-29", day("UTC", time + 86400000L * 3))
    }

    @Test fun onlySelectedAdditionsIncreaseTheCount() {
        val new = setOf("a", "b", "c")
        assertEquals(7, DiaryReviewRules.resultingCount(4, new, emptySet()))
        assertEquals(5, DiaryReviewRules.resultingCount(4, new, setOf("b", "c", "existing")))
        assertEquals(4, DiaryReviewRules.resultingCount(4, new, new))
    }

    @Test fun restoreMayChangeUrisButUnknownTimesDoNotMatchByFilenameAlone() {
        val a = MediaItem("1", "content://a", "first.jpg", "image/jpeg", 100L)
        val b = a.copy(id = "2", contentUriString = "content://b")
        assertEquals(a.suggestionIdentity(), b.suggestionIdentity())
        assertNotEquals(a.suggestionIdentity(), b.copy(timestampEpochMs = 101L).suggestionIdentity())
        assertNotEquals(a.copy(timestampEpochMs = null).suggestionIdentity(),
            b.copy(timestampEpochMs = null).suggestionIdentity())
    }

    @Test fun inlandWaterDoesNotResetAnEntireTile() {
        listOf("lake", "river", "canal").forEach { assertFalse(DaylightInk.coastal(it)) }
        listOf("sea", "ocean").forEach { assertTrue(DaylightInk.coastal(it)) }
    }
}
