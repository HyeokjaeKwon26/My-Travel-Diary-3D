package com.traveler.feature.map

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MapSourceButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun baseMapUsesInfoOnlyButStreetAttributionAlwaysSurvivesClosingTheDialog() {
        val sources = MapSources()
        var paused = false
        compose.setContent {
            MaterialTheme {
                MapSourceButton(sources, androidx.compose.ui.Modifier, { paused = true }, { paused = false })
            }
        }
        compose.onNodeWithTag("osm-visible").assertDoesNotExist()
        compose.onNodeWithContentDescription("지도 정보").assertIsDisplayed().performClick()
        compose.onNodeWithText("ODbL", substring = true).assertExists()
        compose.runOnIdle { assertTrue(paused) }
        compose.onNodeWithText("닫기").performClick()
        compose.runOnIdle { assertFalse(paused); sources.streets.value = true }
        compose.onNodeWithText("© OpenStreetMap").assertIsDisplayed()
        compose.onNodeWithTag("map-sources").performClick()
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithText("© OpenStreetMap").assertIsDisplayed()
        compose.runOnIdle { sources.streets.value = false }
        compose.onNodeWithTag("osm-visible").assertDoesNotExist()
    }

    @Test fun exitResetsPlayerButKeepsResumeUntilCompleted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "test-position-" + java.util.UUID.randomUUID()
        val prefs = ReadingPosition(context)
        try {
            prefs.save(id, .42f)
            prefs.save(id, 0f)
            assertEquals(.42f, ReadingPosition(context).read(id), .001f)
            assertEquals(0f, prefs.read(id + "another"), .001f)
        } finally { prefs.save(id, 1f) }
        assertEquals(0f, prefs.read(id), .001f)
    }
}
