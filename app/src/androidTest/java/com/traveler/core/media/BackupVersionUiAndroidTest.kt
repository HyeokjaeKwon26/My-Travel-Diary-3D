package com.traveler.core.media

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.model.Trip
import com.traveler.core.tasks.TravelTask
import com.traveler.feature.home.BackupVersions
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class BackupVersionUiAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyConfirmationDispatchesVerifiedRevision() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val trip = Trip(id, "기억하고 싶은 하루", "2026-05-01", "2026-05-01", 0.0)
        val zip = File(fixtureDir(context),"$id.zip")
        val uri = Uri.parse(TripMediaFiles.uri(context,zip))
        var action: TravelTask? = null
        var closed = false
        try {
            runBlocking { PortableTripArchive.export(context,trip,uri) }
            val versions = BackupCatalog.history(context,id)
            compose.setContent {
                MaterialTheme {
                    BackupVersions(trip.title, versions, { action = it; true }) { closed = true }
                }
            }
            compose.onNodeWithText("파일 검사").performScrollTo().performClick()
            compose.waitUntil(30_000L) {
                compose.onAllNodesWithText("저장한 파일과 일치합니다.").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("복원").performScrollTo().performClick()
            compose.onNodeWithText("취소").performClick()
            compose.runOnIdle { check(action == null && !closed) }
            compose.onNodeWithText("복원").performScrollTo().performClick()
            compose.onNodeWithText("새 여행으로 복원").performClick()
            compose.runOnIdle {
                val task = checkNotNull(action)
                check(closed && task.kind == "RESTORE")
                check(task.options[uri.toString()] == versions.single().digest && task.options["allowDuplicate"] == "true")
            }
        } finally {
            BackupCatalog.forget(context,id)
            zip.delete()
        }
    }
}
