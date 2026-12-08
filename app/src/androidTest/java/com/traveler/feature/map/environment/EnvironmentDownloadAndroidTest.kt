package com.traveler.feature.map.environment

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.Visit
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Explicitly opt into the public GitHub release with -e online true.
 * Never reuse or delete the real app's downloaded data. */
class EnvironmentDownloadAndroidTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val scratch = TemporaryFolder(target.cacheDir)

    @Test fun seoulStationDownloadsAndSurvivesNetworkLoss() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("online") == "true")
        val isolated = object : ContextWrapper(target) {
            var offline = false
            override fun getNoBackupFilesDir(): File = scratch.root
            override fun getSystemService(name: String): Any? =
                if (offline && name == Context.CONNECTIVITY_SERVICE) null else super.getSystemService(name)
        }
        val station = GeoPoint(37.5547, 126.9707)
        val visit = Visit("test-station", placeName = "Seoul Station", location = station,
            startTimestampEpochMs = 1, endTimestampEpochMs = 2)
        val journey = TravelMapRenderModel(listOf(visit), emptyList())
        val initial = EnvironmentStore.load(isolated, journey, download = false)
        assertEquals(0, initial.count)
        assertEquals(0L, EnvironmentStore.bytes(isolated))
        // world-v1.0.0 t05_30.gz, 1200×1200 north-up. Station (836,293) is 9
        // on both grids. The nearby (835,289) cell distinguishes detail from base.
        assertEquals(9, initial.at(37.5875, 126.9625))
        fun verify(cover: LandCover) {
            assertEquals(1, cover.count)
            assertEquals(9, cover.at(station.latitude, station.longitude))
            assertEquals(7, cover.at(37.5875, 126.9625))
        }
        verify(EnvironmentStore.load(isolated, journey, download = true))
        val saved = EnvironmentStore.bytes(isolated)
        assertTrue(saved > 0)
        verify(EnvironmentStore.load(isolated, journey, download = false))
        verify(EnvironmentStore.load(isolated, journey, download = true, permitsDownload = { false }))
        isolated.offline = true
        verify(EnvironmentStore.load(isolated, journey, download = true))
        assertEquals(saved, EnvironmentStore.bytes(isolated))
        assertEquals(9, initial.at(37.5875, 126.9625))
    }
}
