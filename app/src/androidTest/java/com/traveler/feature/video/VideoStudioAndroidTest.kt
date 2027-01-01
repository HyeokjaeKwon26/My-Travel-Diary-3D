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

    @Test fun reviewAndDirectPreview() {
        val trip = CanyonDemo.trip().copy(id="qa-integrated-studio")
        val source = movieModel(trip)
        val road = source.segments.first { !it.isRecordingGap }
        val still = com.traveler.core.model.MediaItem("snap",
            "android.resource://"+compose.activity.packageName+"/drawable/demo_boston","test.jpg","image/jpeg",
            road.startTimestampEpochMs + road.durationMillis/2,
            com.traveler.core.model.TimestampConfidence.EXIF_EXACT, matchedSegmentId=road.id)
        val model=source.copy(photos=listOf(still))
        val saved = java.util.concurrent.atomic.AtomicBoolean(false)
        compose.runOnUiThread { compose.activity.setContent { MaterialTheme {
            com.traveler.feature.video.ui.FilmStudio(trip,model,com.traveler.core.media.StoryDurationProfile.STANDARD,
                com.traveler.feature.map.JourneyTheme.ORIGINAL,true,false,null,close={}) { edit, ids ->
                saved.set(ids==listOf("snap") && edit?.holds?.get("snap")==4)
            }
        } } }
        fun waitFor(tag:String) = compose.waitUntil(45000) {
            compose.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        waitFor("film.frame")
        compose.onNodeWithTag("review.toggle").performScrollTo().performClick()
        compose.onNodeWithTag("review.pace").performScrollTo().performClick()
        waitFor("film.apply")
        // Replanning after a pace change must leave the review section expanded.
        compose.onNodeWithTag("review.book").assertExists().performScrollTo().performClick().assertIsOn()
        compose.onNodeWithTag("film.apply").performClick()
        compose.waitUntil(6000) { saved.get() }
    }

    @Test fun openingFollowsOrientationAndSettingsRemainReachable() {
        val trip = CanyonDemo.trip().copy(id = "studio-layout")
        val items = trip.days.flatMap { it.items }
        val model = TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        compose.runOnUiThread { compose.activity.setContent { MaterialTheme { ExportVideoDialog(trip, model, {}, { error("unexpected book edit") }) } } }
        // The button must stay under the user's finger as the map scan and size estimate arrive.
        val orientation = compose.onNodeWithText("가로 16:9")
        compose.waitUntil(15000) { compose.onAllNodesWithText("가로 16:9").fetchSemanticsNodes().isNotEmpty() }
        val firstTop = orientation.performScrollTo().fetchSemanticsNode().boundsInWindow.top
        compose.waitUntil(15000) { compose.onAllNodesWithTag("studio.action").fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodes(hasTestTag("studio.action") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(firstTop, orientation.fetchSemanticsNode().boundsInWindow.top, 1f)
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
        compose.onNodeWithText("집·직장과 주소 가리기").assertDoesNotExist()
        compose.onNodeWithText("보호 구역 설정 · 위치 없는 사진 상영본").assertDoesNotExist()
        compose.onNodeWithText("위치 없이 공유 · 사진만 선택").assertDoesNotExist()
        val action = compose.onNodeWithTag("studio.action").assertIsDisplayed().assertIsEnabled()
        val metrics = compose.activity.resources.displayMetrics
        val bottom = action.fetchSemanticsNode().boundsInWindow.bottom
        org.junit.Assert.assertTrue("Leave room for the navigation gesture", bottom <= metrics.heightPixels - 20 * metrics.density)
    }
}
