package com.traveler.feature.trip

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.map.Atlas
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class RouteEditorAndroidTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val c=instrument.targetContext
    private val date="2026-07-01"
    private val start=Instant.parse("2026-07-01T03:00:00Z").toEpochMilli()
    private val id=UUID.randomUUID().toString()
    private val trip=Trip(id,"서울 산책",date,date,0.0,days=listOf(TripDay(1,date,"UTC",items=
        listOf("경복궁","광화문").mapIndexed { i,name ->
            TripDayItem.VisitItem(Visit(id+i,name,location=GeoPoint(37.5796-i*.003,126.977),
                startTimestampEpochMs=start+i*1200000L,endTimestampEpochMs=start+i*1200000L+900000L,timezoneId="UTC"))
        })))

    @Test fun editPreviewIsDiscardable() {
        var applied:RouteEdits?=null
        compose.activityRule.scenario.onActivity { a -> a.setContent {
            MaterialTheme(colorScheme=Atlas.palette) { RouteEditor(trip,{}) { applied=it } }
        } }
        val rows=compose.onNode(hasScrollToIndexAction())
        rows.performScrollToNode(hasText("앞과 합치기"))
        compose.onNodeWithText("앞과 합치기").performClick()
        compose.onNodeWithText("방문지 1곳 적용").assertIsEnabled()
        compose.waitForIdle()
        check(applied==null)
        UiDevice.getInstance(instrument).takeScreenshot(File(c.cacheDir,"editor13.png"))
        rows.performScrollToIndex(0)
        compose.onNodeWithText("원본 경로로 되돌리기").performClick()
        compose.onNodeWithText("적용").assertIsNotEnabled()
        rows.performScrollToNode(hasText("숨김"))
        compose.onAllNodesWithText("숨김")[0].performClick()
        compose.onNodeWithText("방문지 1곳 적용").performClick()
        compose.waitForIdle()
        check(applied?.hidden==setOf(id+"0") && applied?.merged?.isEmpty()==true)
    }

    @Test fun inspectStorageDoesNotStartDownloads() {
        val repo=TripRepositoryImpl(TravelerDatabase.getDatabase(c))
        runBlocking { repo.saveTrip(trip) }
        try {
            compose.activityRule.scenario.onActivity { a -> a.setContent {
                MaterialTheme(colorScheme=Atlas.palette) { OfflineDialog(id) {} }
            } }
            compose.waitUntil(30000) {
                compose.onAllNodesWithText("저장 상태 다시 확인").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("경로 상세 지도").fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()
            UiDevice.getInstance(instrument).takeScreenshot(File(c.cacheDir,"offline13.png"))
            check(com.traveler.core.tasks.TravelTasks.state.value.none { id in it.trips })
        } finally { runBlocking { repo.deleteTrip(id) } }
    }
}
