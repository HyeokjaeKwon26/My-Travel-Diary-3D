package com.traveler.feature.video

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.traveler.MainActivity
import com.traveler.core.model.TripDayItem
import com.traveler.feature.map.threed.CanyonDemo
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.video.ui.ExportVideoDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VideoStudioAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun openingFollowsOrientationAndSettingsRemainReachable() {
        val trip = CanyonDemo.trip().copy(id = "studio-layout")
        val items = trip.days.flatMap { it.items }
        val model = TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        compose.runOnUiThread { compose.activity.setContent { MaterialTheme { ExportVideoDialog(trip, model) {} } } }
        compose.waitUntil(15000) { compose.onAllNodesWithTag("studio.action").fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodes(hasTestTag("studio.action") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        val supported = VideoResolution.values().filter { runCatching { it.supportedOrFallback() == it }.getOrDefault(false) }
        supported.groupBy { it.landscape }.forEach { (landscape, sizes) ->
            val name = if (landscape) "가로 16:9" else "세로 9:16"
            compose.onNodeWithText(name).performScrollTo().performClick().assertIsSelected()
            for (size in sizes) compose.onNodeWithText(size.label).performScrollTo().performClick().assertIsSelected()
            val bounds = compose.onNodeWithTag("studio.opening").fetchSemanticsNode().boundsInRoot
            assertEquals(if (landscape) 16f/9 else 9f/16, bounds.width / bounds.height, .025f)
        }
        if (supported.lastOrNull()?.encoder(60) != null) {
            compose.onNodeWithText("60 fps · 부드럽게").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithText("30 fps · 표준").performScrollTo().performClick().assertIsSelected()
        }
        compose.onNodeWithText("하이라이트").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("배경 음악").performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithText("집 주소 간략히 표시").performScrollTo().assertIsOn()
        val action = compose.onNodeWithTag("studio.action").assertIsDisplayed().assertIsEnabled()
        val metrics = compose.activity.resources.displayMetrics
        val bottom = action.fetchSemanticsNode().boundsInWindow.bottom
        org.junit.Assert.assertTrue("Leave room for the navigation gesture", bottom <= metrics.heightPixels - 20 * metrics.density)
    }
}
