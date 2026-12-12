package com.traveler.feature.map

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.environment.EnvironmentStore
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.StoryEndCard
import com.traveler.feature.map.story.StoryTitleCard
import com.traveler.feature.map.story.TravelStoryTimeline
import com.traveler.feature.video.TravelVideoExporter
import com.traveler.feature.video.VideoResolution
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Opt in with -e captureWorld true and optionally -e scene forest|winter|amazon|sahara|city. */
class WorldJourneyAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private data class Scene(
        val id: String, val title: String, val lat: Double, val lon: Double, val cover: Int,
        val theme: JourneyTheme, val date: String, val hour: Int, val zone: String
    )

    private val forest = Scene("forest", "강원 산길의 가을", 37.75, 128.45, 4,
        JourneyTheme.SCROLL, "2025-10-19", 10, "Asia/Seoul")
    private val scenes = listOf(
        forest,
        forest.copy(id = "realm", title = "대륙의 봄", date = "2026-04-18", theme = JourneyTheme.REALM),
        Scene("capital", "성벽을 따라", 35.75, 139.65, 9, JourneyTheme.REALM, "2026-05-08", 14, "Asia/Tokyo"),
        forest.copy(id = "winter", title = "강원 산길의 겨울", date = "2026-01-19"),
        Scene("amazon", "아마존의 여름", -5.05, -60.05, 3,
            JourneyTheme.MINI, "2026-02-12", 9, "America/Manaus"),
        Scene("sahara", "사하라의 모래 언덕", 25.05, 15.05, 10,
            JourneyTheme.PIXEL, "2026-07-14", 16, "Africa/Tripoli"),
        Scene("city", "도쿄의 오후", 35.75, 139.65, 9,
            JourneyTheme.ATLAS, "2026-05-08", 14, "Asia/Tokyo")
    )

    // Illustrative S-curve in local kilometres. It does not claim a road or a recorded visit.
    private fun journey(s: Scene): Pair<Trip, TravelMapRenderModel> {
        val points = (0..64).map { i ->
            val t = i / 64.0
            val east = 20 * (t - .5)
            val north = 3.5 * sin(2 * PI * t) - 1.2 * sin(4 * PI * t)
            GeoPoint(s.lat + north / 111.2, s.lon + east / (111.2 * cos(Math.toRadians(s.lat))))
        }
        val distance = GeodesicUtils.pathDistanceMeters(points)
        assertTrue(distance in 20_000.0..35_000.0)
        val start = LocalDate.parse(s.date).atTime(s.hour, 0).atZone(ZoneId.of(s.zone)).toInstant().toEpochMilli()
        val end = start + 3_600_000L
        val leg = MovementSegment("world-${s.id}", start, end, points.first(), points.last(),
            simplifiedPoints = points, distanceMeters = distance, durationMillis = end - start,
            transport = TransportPrediction(TransportMode.CAR, 1f, "Illustrative test route"),
            startTimezoneId = s.zone, endTimezoneId = s.zone,
            geometryProvenance = GeometryProvenance.CONTINUITY_ESTIMATE)
        val a = Visit("${s.id}-start", "서쪽 출발점", location = points.first(),
            startTimestampEpochMs = start - 600_000L, endTimestampEpochMs = start, timezoneId = s.zone)
        val b = Visit("${s.id}-end", "동쪽 도착점", location = points.last(),
            startTimestampEpochMs = end, endTimestampEpochMs = end + 600_000L, timezoneId = s.zone)
        val day = TripDay(1, s.date, s.zone, listOf(TripDayItem.VisitItem(a),
            TripDayItem.MovementItem(leg), TripDayItem.VisitItem(b)), totalDistanceMeters = distance)
        val trip = Trip("world-${s.id}", "${s.title} · 예시", s.date, s.date, distance,
            days = listOf(day), createdAtEpochMs = start)
        // Optional local test image, never part of the app or instrumentation package.
        val fixture = File(context.getExternalFilesDir(null), "photo-stage.jpg")
        val images = if (InstrumentationRegistry.getArguments().getString("photoStage") == "true" && fixture.exists()) {
            listOf(MediaItem("stage", android.net.Uri.fromFile(fixture).toString(), fixture.name,"image/jpeg",
                a.startTimestampEpochMs + 300000, TimestampConfidence.EXIF_EXACT, s.zone, a.location,
                LocationConfidenceLevel.GPS_EXACT,1f,matchedVisitId=a.id,isRepresentative=true,assignedDayIso=s.date))
        } else emptyList()
        return trip to TravelMapRenderModel(listOf(a, b), listOf(leg), images)
    }

    private fun screenshot(file: File, portrait: Boolean, hasPhoto: Boolean) {
        compose.onNodeWithTag("playback-seek").assertIsDisplayed()
        if (hasPhoto) compose.onNodeWithTag("playback-photo-card").assertIsDisplayed()
        compose.waitUntil(45_000) {
            compose.onAllNodesWithText("지도를 준비하고 있습니다").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Mapzen / USGS", substring = true).assertIsDisplayed()
        // Read actual display buffers, including GL surfaces. Ignore the control strip.
        val deadline = SystemClock.elapsedRealtime() + 30_000
        var last = IntArray(0)
        var matches = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(650)
            val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                val sample = IntArray(32 * 14) { i ->
                    bitmap.getPixel(bitmap.width * (i % 32 + 1) / 33, bitmap.height * (i / 32 + 2) / 21)
                }
                matches = if ((bitmap.width < bitmap.height) == portrait && sample.distinct().size > 12 &&
                    sample.contentEquals(last)) matches + 1 else 0
                last = sample
                // Avoid capturing the globe placeholder before the themed cartography is ready.
                val realm = file.name == "world-realm.png" || file.name == "world-capital.png"
                // A photo dims the map and covers its center. Check the exposed forest on both sides.
                val detailReady = when {
                    !realm -> true
                    hasPhoto -> listOf(0..7, 24..31).all { side ->
                        sample.indices.count { i ->
                            val pixel = sample[i]
                            i % 32 in side && android.graphics.Color.green(pixel) > 85 &&
                                android.graphics.Color.green(pixel) > android.graphics.Color.blue(pixel) + 15
                        } >= 20
                    }
                    else -> sample.count {
                        android.graphics.Color.red(it) > 115 && android.graphics.Color.green(it) > 128
                    } > 95
                }
                if (matches >= 2 && detailReady) {
                    file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    return
                }
            } finally {
                bitmap.recycle()
            }
        }
        fail("No stable landscape map frame for ${file.name}")
    }

    private fun movie(s: Scene, trip: Trip, model: TravelMapRenderModel, destination: File) {
        val video = runBlocking {
            requireNotNull(TravelVideoExporter.exportVideo(context, trip, model, StoryDurationProfile.SHORT,
                includeMusic = false, resolution = VideoResolution.LANDSCAPE_HD, mapTheme = s.theme))
        }
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(video.absolutePath)
            val ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue(ms > 1000)
            assertEquals("1280", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH))
            assertEquals("720", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))
            requireNotNull(reader.getFrameAtTime(ms * 500, MediaMetadataRetriever.OPTION_CLOSEST)).recycle()
            video.copyTo(destination, overwrite = true)
        } finally {
            reader.release()
            video.delete()
        }
    }

    @Test fun offlinePlaceNamesRespectGeographyAndPrivacy() {
        val gazetteer = JourneyPlaces.load(context)
        assertTrue(gazetteer.at(GeoPoint(37.75,128.45)).orEmpty().contains("강원"))
        assertTrue(gazetteer.at(GeoPoint(37.5665,126.978)).orEmpty().contains("서울"))
        assertTrue(gazetteer.at(GeoPoint(35.68,139.72)).orEmpty().contains("도쿄"))
        assertTrue(gazetteer.at(GeoPoint(-3.1,-60.02)).orEmpty().contains("아마조나스"))
        assertNull(gazetteer.at(GeoPoint(0.0,-150.0)))
        val model = journey(forest).second
        val state = TravelStoryTimeline.build(model).evaluate(.5f)
        assertNull(gazetteer.label(state.copy(currentVisit=model.visits.first().copy(placeName="Private place"))))
        assertNull(gazetteer.label(state.copy(isTitleCardActive=true)))
        assertNull(gazetteer.country(state.copy(isEndCardActive=true)))
        assertEquals("대한민국",gazetteer.country(state))
        assertNull(gazetteer.country(state.copy(currentVisit=model.visits.first().copy(placeName="Private place"))))
        assertEquals("일본",gazetteer.country(state.copy(currentPosition=GeoPoint(35.6895,139.6917))))
        val light = com.traveler.feature.map.environment.ReliefLight.get(context).Sampler()
        // Two samples less than a metre apart must agree across a 10-degree tile edge.
        for (lat in listOf(37.72,48.32,-7.1,0.0)) for (lon in listOf(-180,10,130,180)) {
            val x = (lon+180)/360.0
            assertTrue(kotlin.math.abs(light.light(x-.00000001,lat,true)-light.light(x+.00000001,lat,true))<=1)
        }
    }

    @Test fun captureWorldJourneys() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("captureWorld") == "true")
        val requested = args.getString("scene")
        val selected = scenes.filter { requested == null || it.id == requested }
        assertTrue("Unknown scene: $requested", selected.isNotEmpty())
        val dir = requireNotNull(context.getExternalFilesDir(null))
        val prefs = context.getSharedPreferences("scene_preferences", 0)
        val previousMotion = prefs.getString("motion", null)
        val previousTheme = ThemeTarget.PLAYBACK.read(context)
        try {
            prefs.edit().putString("motion", "OFFLINE").apply()
            val portrait = args.getString("portrait") == "true"
            if (portrait) device.setOrientationNatural() else device.setOrientationLeft()
            compose.waitUntil(15_000) { (device.displayWidth < device.displayHeight) == portrait }
            for (s in selected) {
                val (trip, model) = journey(s)
                val cover = EnvironmentStore.base(context)
                assertEquals(s.id, s.cover, cover.at(s.lat, s.lon))
                val timeline = TravelStoryTimeline.build(model, StoryDurationProfile.STANDARD,
                    titleCard = StoryTitleCard("", ""), endCard = StoryEndCard("", "", "", ""))
                val cruise = (1..99).map { it / 100f }.minBy {
                    kotlin.math.abs((timeline.evaluate(it).routeFraction ?: -1.0) - .5)
                }
                assertNotNull(timeline.evaluate(cruise).currentSegment)
                val progress = if (model.photos.isEmpty()) cruise else timeline.photoMoments.first().let {
                    (it.displayStartStorySeconds + it.displayEndStorySeconds) / (2f * timeline.totalStoryDurationSeconds)
                }
                ThemeTarget.PLAYBACK.save(context, s.theme)
                compose.activityRule.scenario.onActivity { activity ->
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                        .hide(WindowInsetsCompat.Type.systemBars())
                    activity.setContent {
                        key(s.id) {
                            MaterialTheme {
                                TravelMapView(model.visits, model.segments, photos = model.photos, initialPlaybackProgress = progress,
                                    tripStartDateIso = trip.startDateIso, modifier = Modifier.fillMaxSize(),
                                    fullscreen = true, onToggleFullscreen = {})
                            }
                        }
                    }
                }
                compose.waitForIdle()
                assertEquals(s.theme, ThemeTarget.PLAYBACK.read(context))
                if (s.id == "realm") compose.waitUntil(12000) {
                    compose.onAllNodesWithText("강원",substring = true).fetchSemanticsNodes().isNotEmpty()
                }
                compose.waitUntil(15000) {
                    compose.onAllNodesWithTag("journey-region").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("journey-region").assertIsDisplayed()
                screenshot(File(dir, "world-${s.id}.png"), portrait, model.photos.isNotEmpty())
                // Dispose the live renderer before allocating the offscreen movie renderer.
                compose.activityRule.scenario.onActivity { it.setContent {} }
                compose.waitForIdle()
                if (args.getString("stillOnly") != "true") {
                    movie(s, trip, model, File(dir, "world-${s.id}.mp4"))
                }
            }
        } finally {
            prefs.edit().putString("motion", previousMotion).apply()
            ThemeTarget.PLAYBACK.save(context, previousTheme)
            compose.activityRule.scenario.onActivity {
                WindowCompat.getInsetsController(it.window, it.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
            device.unfreezeRotation()
        }
    }
}
