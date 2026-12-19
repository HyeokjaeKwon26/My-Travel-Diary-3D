package com.traveler.feature.video

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.JourneyTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import kotlin.math.abs

class FilmStudioAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile = StoryDurationProfile.SHORT
    private val edit = FilmEdit(listOf("one"), mapOf("one" to 3))

    @Test fun glPreviewPreservesRedBlueOrderAndTopBottomOrientation() {
        OffscreenFilm(32, 32).use { surface ->
            run {
                android.opengl.GLES20.glClearColor(1f, 0f, 0f, 1f)
                android.opengl.GLES20.glClear(android.opengl.GLES20.GL_COLOR_BUFFER_BIT)
                android.opengl.GLES20.glEnable(android.opengl.GLES20.GL_SCISSOR_TEST)
                android.opengl.GLES20.glScissor(0, 0, 32, 16)
                android.opengl.GLES20.glClearColor(0f, 0f, 1f, 1f)
                android.opengl.GLES20.glClear(android.opengl.GLES20.GL_COLOR_BUFFER_BIT)
                android.opengl.GLES20.glDisable(android.opengl.GLES20.GL_SCISSOR_TEST)
            }
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            surface.capture(bitmap)
            assertEquals(android.graphics.Color.RED, bitmap.getPixel(8, 8))
            assertEquals(android.graphics.Color.BLUE, bitmap.getPixel(8, 24))
            bitmap.recycle()
        }
    }

    @Test fun draftsAreLocalToTripAndProfileAndCanBeReset() {
        val key = UUID.randomUUID().toString()
        val store = FilmDrafts(context, key)
        try {
            store.save(profile, edit)
            assertEquals(edit, FilmDrafts(context, key).load(profile))
            assertNull(store.load(StoryDurationProfile.STANDARD))
            assertNull(FilmDrafts(context, key + "-other").load(profile))
            store.save(profile, FilmEdit(emptyList()))
            assertTrue(requireNotNull(store.load(profile)).ids.isEmpty())
        } finally { store.save(profile, null) }
        assertNull(store.load(profile))
    }

    @Test fun seekingMusicDecodesActualSamplesAndRestartsAfterALoop() {
        StreamingSoundtrack(context).use { music ->
            val first = ByteArray(16384)
            val distant = ByteArray(first.size)
            val again = ByteArray(first.size)
            music.seek(FilmPcm.sample(8f))
            music.read(first)
            music.seek(FilmPcm.sample(17f))
            music.read(distant)
            music.seek(FilmPcm.sample(8f))
            music.read(again)
            assertTrue(first.any { it.toInt() != 0 })
            assertFalse(first.contentEquals(distant))
            // AAC may have a short decoder priming interval at a random access point.
            assertTrue(again.any { it.toInt() != 0 })
            assertTrue(first.indices.drop(8192).map { kotlin.math.abs(first[it] - again[it]) }.average() < 6)
        }
    }

    @Test fun editedRoadPhotoRendersInPreviewAndEncodedFilm() = runBlocking {
        val stamp = 1723810000000L
        val a = GeoPoint(42.35, -71.08)
        val b = GeoPoint(42.36, -71.02)
        val leg = MovementSegment("road", stamp, stamp + 300000, a, b,
            simplifiedPoints = listOf(a, GeoPoint(42.354, -71.061), GeoPoint(42.353, -71.04), b),
            distanceMeters = 5400.0, durationMillis = 300000,
            transport = TransportPrediction(TransportMode.CAR, .99f, "Car"),
            geometryProvenance = GeometryProvenance.OBSERVED)
        val p = MediaItem("one", "android.resource://" + context.packageName + "/drawable/demo_boston",
            "skyline.jpg", "image/jpeg", stamp + 150000, TimestampConfidence.EXIF_EXACT, matchedSegmentId = "road")
        val q = p.copy(id = "two", timestampEpochMs = stamp + 250000,
            contentUriString = "android.resource://" + context.packageName + "/drawable/demo_niagara")
        val trip = Trip("film-test", "Boston", "2024-08-16", "2024-08-16", 5400.0,
            days = listOf(TripDay(1, "2024-08-16", items = listOf(TripDayItem.MovementItem(leg, listOf(p, q))))),
            totalMediaCount = 2)
        val source = movieModel(trip)
        val plan = planFilm(trip, source, profile, true, edit)
        val shot = plan.photos.single()
        assertEquals("one", shot.mediaId)
        assertEquals(3f, shot.durationStorySeconds, .01f)
        val at = (shot.displayStartStorySeconds + shot.displayEndStorySeconds) / 2
        // Exercise the actual preview window, with a consumer that checks for non-blank output.
        android.media.ImageReader.newInstance(768,432,android.graphics.PixelFormat.RGBA_8888,3).use { reader ->
            FilmFrames.open(context,plan,JourneyTheme.ATLAS,true,reader.surface).use { direct ->
                direct.prepare(plan.seconds) {}
                for (position in listOf(0.6f, at)) {
                    check(direct.present(position)==null)
                    val pixels = kotlinx.coroutines.withTimeout(12000L) {
                        var image = reader.acquireLatestImage()
                        while (image==null) { kotlinx.coroutines.delay(20); image=reader.acquireLatestImage() }
                        checkNotNull(image)
                    }
                    pixels.use { image ->
                        val plane = image.planes.first()
                        val colors = (0..20).flatMap { x -> (0..20).map { y ->
                            plane.buffer.getInt(plane.rowStride*(y*20)+plane.pixelStride*(x*36))
                        } }
                        check(colors.distinct().size>2) { "blank monitor" }
                    }
                }
            }
        }
        val preview = FilmFrames.open(context, plan, JourneyTheme.ATLAS, true).use {
            it.prepare(plan.seconds) {}
            it.draw(at).also { image ->
                assertEquals(768, image.width)
                assertEquals(432, image.height)
            }
        }
        val proof = mutableListOf<Float>()
        val dir = context.getExternalFilesDir(null)
        FilmFrames.open(context, plan, JourneyTheme.ATLAS, true).use { renderer ->
            val run = PreviewRun(0f, plan.seconds, null, 1f, false, false)
            renderer.play(context, plan, run, {}, {}) { s, frame ->
                proof.add(s)
                frame.recycle()
            }
            assertEquals(0f, proof.first(), .005f)
            assertEquals(plan.seconds, proof.last(), .005f)
            assertTrue(proof.zipWithNext().all { it.first < it.second })
            assertTrue(proof.size > 20)
            if (InstrumentationRegistry.getArguments().getString("capture") == "true") {
                File(dir, "timeline.csv").writeText(proof.joinToString("\n"))
            }
        }
        val output = requireNotNull(TravelVideoExporter.exportVideo(context, trip, source.applyEdit(profile, edit),
            profile, includeMusic = true, resolution = VideoResolution.LANDSCAPE_HD, mapTheme = JourneyTheme.ATLAS))
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(output.absolutePath)
            val ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("duration " + ms, abs(ms - plan.seconds * 1000) < 250)
            assertEquals("yes", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            val frame = requireNotNull(reader.getFrameAtTime((at * 1000000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST))
            assertEquals(1280, frame.width)
            assertEquals(720, frame.height)
            if (InstrumentationRegistry.getArguments().getString("capture") == "true") {
                output.copyTo(File(dir, "film-studio.mp4"), overwrite = true)
                File(dir, "preview.png").outputStream().use { preview.compress(Bitmap.CompressFormat.PNG, 100, it) }
                File(dir, "frame.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            // Compare the central photo region, allowing YUV conversion and map camera differences.
            fun samples(image: Bitmap) = (0..8).flatMap { i -> (0..6).map { j ->
                image.getPixel(image.width * (42 + i * 2) / 100, image.height * (38 + j * 4) / 100)
            } }
            val expected = samples(preview)
            assertTrue("flat preview", expected.distinct().size >= 2)
            val error = expected.zip(samples(frame)).flatMap { (a, b) ->
                listOf(0, 8, 16).map { shift -> abs((a shr shift and 255) - (b shr shift and 255)) }
            }.average()
            assertTrue("preview and MP4 differ by " + error, error < 36)
            frame.recycle()
        } finally {
            reader.release()
            preview.recycle()
            output.delete()
        }
        Unit
    }
}
