package com.traveler.feature.trip

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.core.terrain.TripArchive
import com.traveler.core.media.PortableTripArchive
import com.traveler.feature.importtrip.ImportTripScreen
import com.traveler.feature.importtrip.ImportTripViewModel
import com.traveler.feature.importtrip.ImportUiState
import java.time.LocalDate
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TripNamingAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val start = Instant.parse("2026-07-01T12:00:00Z").toEpochMilli()
    private val trip = Trip("naming", "여름 여행", "2026-07-01", "2026-07-03", 346000.0,
        days = listOf(TripDay(1, "2026-07-01", "UTC", items = listOf(
            TripDayItem.VisitItem(Visit("one", "Boston", location = GeoPoint(42.36, -71.06),
                startTimestampEpochMs = start, endTimestampEpochMs = start + 20000, timezoneId = "UTC")),
            TripDayItem.VisitItem(Visit("two", "New York", location = GeoPoint(40.71, -74.0),
                startTimestampEpochMs = start + 60000, endTimestampEpochMs = start + 70000, timezoneId = "UTC"))
        ))))
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun chooseEditHideAndSave() {
        var saved: Triple<String, String?, Boolean>? = null
        compose.activityRule.scenario.onActivity { a -> a.setContent { MaterialTheme {
            TripNamingDialog(trip, onClose = {}) { title, sub, english -> saved = Triple(title, sub, english) }
        } } }
        compose.waitUntil(10000) { compose.onAllNodesWithTag("idea0").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("idea0").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("tripTitle").assertTextContains("보스턴에서 뉴욕까지")
        assertNull(saved)
        UiDevice.getInstance(instrumentation).takeScreenshot(File(context.getExternalFilesDir(null), "names.png"))
        compose.onNodeWithText("English").performScrollTo().performClick()
        compose.onNodeWithText("다른 추천 보기   1 / 3").performScrollTo().performClick()
        compose.onNodeWithTag("idea0").performScrollTo().performClick()
        compose.onNodeWithTag("tripTitle").assertTextContains("Field Notes · Boston to New York")
        compose.onNodeWithText("부제 숨기기").performScrollTo().performClick()
        compose.onNodeWithText("자동 생성").performClick()
        compose.onNodeWithTag("tripSubtitle").performTextReplacement("First light")
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(Triple("Field Notes · Boston to New York", "First light", true), saved) }
    }

    @Test fun importOffersADraftAndBothBackupsKeepTheChosenName() {
        val date = LocalDate.parse("2026-07-01")
        val timeline = File.createTempFile("naming", ".json", context.cacheDir)
        timeline.writeText("""{"semanticSegments":[{"startTime":"2026-07-01T08:00:00-04:00",
            "endTime":"2026-07-01T08:45:00-04:00","visit":{"topCandidate":{"placeId":"test_boston",
            "placeName":"Boston","probability":0.95,"placeLocation":{"latLng":"42.3503°, -71.0810°"}}}}]}""")
        val vm = ImportTripViewModel(compose.activity.application)
        val repo = TripRepositoryImpl(TravelerDatabase.getDatabase(context))
        val navigated = java.util.concurrent.atomic.AtomicReference<String>()
        val created = mutableSetOf<String>()
        try {
            compose.activityRule.scenario.onActivity { a ->
                a.setContent { MaterialTheme { ImportTripScreen(vm, {}, navigated::set) } }
                vm.createTripFromUri(Uri.fromFile(timeline), date, date, null, suggestTitle = true)
            }
            compose.waitUntil(60000) { vm.uiState.value is ImportUiState.Success || vm.uiState.value is ImportUiState.Error }
            val done = vm.uiState.value
            assertTrue(done.toString(), done is ImportUiState.Success)
            val id = (done as ImportUiState.Success).tripId
            created += id
            compose.waitUntil(10000) { compose.onAllNodesWithTag("idea1").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("tripTitle").assertTextContains("보스턴에서 보낸 엽서")
            compose.onNodeWithTag("idea1").performScrollTo().performClick()
            compose.onNodeWithTag("tripSubtitle").performTextReplacement("그날의 산책")
            compose.onNodeWithText("저장").performClick()
            compose.waitUntil(10000) { navigated.get() == id }
            runBlocking {
                val saved = checkNotNull(repo.getTripById(id))
                assertEquals("보스턴의 여름", saved.title)
                assertEquals("그날의 산책", saved.resolvedSubtitle())
                for (packed in listOf(false, true)) {
                    val file = File.createTempFile("names", ".backup", context.cacheDir)
                    try {
                        val uri = Uri.fromFile(file)
                        if (packed) PortableTripArchive.export(context, saved, uri) else TripArchive.export(context, saved, uri)
                        val copyId = TripArchive.restore(context, uri)
                        created += copyId
                        val restored = checkNotNull(repo.getTripById(copyId))
                        assertEquals(saved.title, restored.title)
                        assertEquals(saved.resolvedSubtitle(), restored.resolvedSubtitle())
                    } finally { file.delete() }
                }
            }
        } finally {
            timeline.delete()
            runBlocking { created.forEach { repo.deleteTrip(it) } }
        }
    }

    @Test fun atomicRenamePreservesChaptersAndUpdatesShelfAndPdf() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TravelerDatabase::class.java).build()
        try {
            val repo = TripRepositoryImpl(db)
            val note = ChapterEdit(note = "남겨 둔 글")
            repo.saveTrip(trip.copy(bookEdits = BookEdits(chapters = mapOf(trip.startDateIso to note))))
            repo.renameTrip(trip.id, "보스턴에서 뉴욕까지", null, false)
            val loaded = checkNotNull(repo.getTripById(trip.id))
            assertEquals(loaded.title, repo.getAllTrips().first().single().title)
            assertEquals(2, loaded.days.flatMap { it.items }.filterIsInstance<TripDayItem.VisitItem>().size)
            val book = PhotoBook.from(loaded)
            assertEquals("보스턴에서 뉴욕까지", book.title)
            assertEquals(note, book.chapters.first().edit)
            assertTrue(book.subtitle.contains("3일"))
            val file = File(context.getExternalFilesDir(null), "book.pdf")
            PhotoBookPdf.write(context, book, book.chapters, true, Uri.fromFile(file)) { _, _ -> }
            assertTrue(file.length() > 1000)
            repo.editBook(trip.id) { it.copy(title = "사진책 전용") }
            repo.renameTrip(trip.id, "직접 입력", "다시 만난 여름", false)
            val changed = PhotoBook.from(checkNotNull(repo.getTripById(trip.id)))
            assertEquals("사진책 전용", changed.title)
            assertEquals("다시 만난 여름", changed.subtitle)
            assertTrue(runCatching { repo.renameTrip(trip.id, "실패", "a".repeat(101), false) }.isFailure)
            assertEquals("직접 입력", repo.getTripById(trip.id)?.title)
            repo.renameTrip(trip.id, "직접 입력", "", false)
            assertEquals("", repo.getTripById(trip.id)?.resolvedSubtitle())
        } finally { db.close() }
    }
}
