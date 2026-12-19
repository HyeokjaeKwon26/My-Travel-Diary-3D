package com.traveler.feature.atlas

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.core.media.PhotoStoryEligibility
import com.traveler.core.media.PhotoStoryMoment
import com.traveler.core.media.TripMemorySnapshot
import com.traveler.feature.map.Atlas
import com.traveler.feature.trip.DiaryPhotoReview
import org.junit.Rule
import org.junit.Test
import java.io.File

class JourneyReviewAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val context = instrument.targetContext
    private val one = MediaItem("a", "android.resource://${context.packageName}/drawable/demo_boston",
        "Boston.jpg", "image/jpeg", 1000L, location = GeoPoint(42.35,-71.06),
        locationConfidence = LocationConfidenceLevel.TIMELINE_INTERPOLATED, assignedDayIso = "2026-06-01")
    private val two = one.copy(id = "b", contentUriString = one.contentUriString.replace("demo_boston","demo_niagara"),
        fileName = "Falls.jpg", isUserLocationOverride = true, isRepresentative = true)

    private fun snapshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("qaV5") != "isolated") return
        compose.waitForIdle()
        instrument.waitForIdleSync()
        Thread.sleep(450)
        val img = checkNotNull(instrument.uiAutomation.takeScreenshot())
        try {
            File(context.cacheDir, "qa-$name.png").outputStream().use { check(img.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { img.recycle() }
    }

    @Test fun isolateUncertainAndOpenOriginal() {
        fun moment(p: MediaItem, reason: String) = PhotoStoryMoment(p.id, p, 1000L, 1000L,
            "MOVEMENT", "m", checkNotNull(p.location), p.location, p.id, 1, PhotoStoryEligibility.ELIGIBLE,
            reasons = listOf(reason))
        val snapshot = TripMemorySnapshot(2,"fixture",emptyMap(), mapOf(
            "SHORT" to listOf(moment(one, "view")), "STANDARD" to listOf(moment(two, "manual"))))
        val trip = Trip("test","여행","2026-06-01","2026-06-01",10.0, uncertainDateMedia = listOf(one,two),
            memorySnapshot = snapshot)
        var opened: MediaItem? = null
        compose.setContent { MaterialTheme(colorScheme=Atlas.palette) { DiaryPhotoReview(trip) { opened = it } } }
        compose.onNodeWithText("사진 위치와 선정 근거").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("확인 필요 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("직접 지정한 위치").assertDoesNotExist()
        compose.onNodeWithText("전체 2").performClick()
        compose.onNodeWithText("하이라이트 · 장소를 보여주는 풍경").assertIsDisplayed()
        compose.onNodeWithText("기본 · 직접 지정한 대표 사진").performScrollTo().assertIsDisplayed()
        snapshot("review")
        compose.onNodeWithText("직접 지정한 위치").performClick()
        compose.runOnIdle { check(opened?.id == two.id) }
    }

    @Test fun approveOnlyTheSelectedOrder() {
        val plates = listOf(one,two).map { Plate("test","",it,0) }
        compose.setContent { MaterialTheme(colorScheme=Atlas.palette) { CollectionEditor(plates,plates,null,{},strict=true) } }
        compose.onNodeWithText("음악 영상").performClick()
        compose.onNodeWithText("MP4 · 사진 2장").assertIsDisplayed()
        snapshot("share")
        compose.onNodeWithContentDescription("2번째 사진 검토").performClick()
        compose.onNodeWithText("제외하기").performClick()
        compose.onNodeWithText("화보 PDF").performClick()
        compose.onNodeWithText("PDF · 사진 1장").assertIsDisplayed()
        compose.onNodeWithText("편집으로").performClick()
        compose.onNodeWithText("확인 후 저장").assertDoesNotExist()
    }
}
