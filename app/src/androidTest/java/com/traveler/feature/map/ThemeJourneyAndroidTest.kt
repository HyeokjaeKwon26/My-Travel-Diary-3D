package com.traveler.feature.map

import android.media.MediaMetadataRetriever
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.TripDayItem
import com.traveler.feature.map.threed.CanyonDemo
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.video.TravelVideoExporter
import com.traveler.feature.video.VideoResolution
import com.traveler.feature.video.ui.ExportVideoDialog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class ThemeJourneyAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val trip = CanyonDemo.trip()
    private val items = trip.days.single().items
    private val model = TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
        items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private fun capture(name: String) {
        // Compose can be idle while a GLSurfaceView is still swapping its buffers.
        if (name.startsWith("live-")) {
            Thread.sleep(1200)
            compose.waitUntil(45_000) {
                compose.onAllNodesWithText("지도를 준비하고 있습니다").fetchSemanticsNodes().isEmpty()
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 30_000
            var previous = IntArray(0)
            var matches = 0
            while (matches < 2 && android.os.SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(850)
                val screen = instrumentation.uiAutomation.takeScreenshot()
                val sample = IntArray(360) { i ->
                    screen.getPixel(screen.width*(i%24+1)/25,screen.height*(i/24+3)/21)
                }
                screen.recycle()
                matches = if (sample.contentEquals(previous) && sample.distinct().size > 12) matches+1 else 0
                previous = sample
            }
            assertTrue("Map did not settle for $name", matches >= 2)
        } else Thread.sleep(1700)
        assertTrue(device.takeScreenshot(File(context.getExternalFilesDir(null), "$name.png")))
    }

    @Test fun phonePickers() {
        val movie = androidx.compose.runtime.mutableStateOf(false)
        device.setOrientationNatural()
        try {
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent { MaterialTheme {
                    ThemeSheet(JourneyTheme.ORIGINAL, movie.value, {}, {})
                } }
            }
            for (export in listOf(false,true)) {
                compose.runOnIdle { movie.value=export }
                compose.waitForIdle()
                compose.onNodeWithText(if (export) "영상 지도 테마" else "여정 지도 테마").assertExists()
                compose.onNodeWithTag("style-satellite").assertDoesNotExist()
                compose.onNodeWithTag("style-hybrid").assertDoesNotExist()
                for(theme in JourneyTheme.choices) compose.onNodeWithTag("style-"+theme.id).assertExists()
                device.waitForIdle()
                capture(if (export) "picker" else "playback-picker")
            }
        } finally { device.unfreezeRotation() }
    }

    @Test fun switchesKeepPlayheadAndSeparateMoviePreference() {
        val old = ThemeTarget.entries.associateWith { it.read(context) }
        try {
            assertEquals(JourneyTheme.ORIGINAL,JourneyTheme.from(null))
            assertEquals(JourneyTheme.ORIGINAL,JourneyTheme.from("missing"))
            assertEquals(JourneyTheme.ORIGINAL,JourneyTheme.from("satellite"))
            assertEquals(JourneyTheme.ORIGINAL,JourneyTheme.from("hybrid"))
            ThemeTarget.EXPORT.save(context,JourneyTheme.PIXEL)
            device.setOrientationLeft()
            compose.activityRule.scenario.onActivity {
                androidx.core.view.WindowCompat.getInsetsController(it.window,it.window.decorView)
                    .hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                it.setContent { MaterialTheme {
                TravelMapView(model.visits,model.segments,initialPlaybackProgress=.44f,
                    modifier=Modifier.fillMaxSize(),fullscreen=true,onToggleFullscreen={})
            } } }
            fun position() = compose.onNodeWithTag("playback-seek").fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo].current
            compose.waitForIdle()
            val start = position()
            for (style in JourneyTheme.choices) {
                compose.onNodeWithTag("playback-theme").performClick()
                compose.onNodeWithTag("style-satellite").assertDoesNotExist()
                compose.onNodeWithTag("style-hybrid").assertDoesNotExist()
                if (style == JourneyTheme.ORIGINAL) capture("playback-picker")
                compose.onNodeWithTag("style-"+style.id).performScrollTo().performClick()
                compose.waitForIdle()
                capture("live-"+style.id)
                assertEquals(start,position(),.0001f)
                assertEquals(style,ThemeTarget.PLAYBACK.read(context))
                assertEquals(JourneyTheme.PIXEL,ThemeTarget.EXPORT.read(context))
            }
            device.setOrientationNatural()
            compose.activityRule.scenario.onActivity {
                androidx.core.view.WindowCompat.getInsetsController(it.window,it.window.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                it.setContent { MaterialTheme {
                ExportVideoDialog(trip,model,{}, { error("unexpected book edit") })
            } } }
            compose.onNodeWithTag("movie-theme").performScrollTo().performClick()
            compose.onNodeWithTag("style-satellite").assertDoesNotExist()
            compose.onNodeWithTag("style-hybrid").assertDoesNotExist()
            compose.onNodeWithTag("style-scroll").assertExists()
            compose.waitForIdle()
            capture("picker")
            compose.onNodeWithTag("style-mini").performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(JourneyTheme.MINI,ThemeTarget.EXPORT.read(context))
            assertEquals(JourneyTheme.choices.last(),ThemeTarget.PLAYBACK.read(context))
            capture("movie")
        } finally {
            old.forEach { (k,v) -> k.save(context,v) }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test fun encodeStyledMovies() {
        val requested = InstrumentationRegistry.getArguments().getString("style")
        for (style in JourneyTheme.entries.filter { it.styled && (requested==null || requested==it.id) }) {
            val file = runBlocking { requireNotNull(TravelVideoExporter.exportVideo(context,trip,model,
                StoryDurationProfile.SHORT,includeMusic=false,resolution=VideoResolution.LANDSCAPE_HD,mapTheme=style)) }
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(file.absolutePath)
                val ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                assertTrue(ms > 1000)
                assertNotNull(reader.getFrameAtTime(ms*440,MediaMetadataRetriever.OPTION_CLOSEST))
                file.copyTo(File(context.getExternalFilesDir(null),style.id+".mp4"),overwrite=true)
            } finally { reader.release(); file.delete() }
        }
    }
}
