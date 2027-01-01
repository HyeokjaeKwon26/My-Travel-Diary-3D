package com.traveler.feature.video

import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.PlaceResolver
import com.traveler.feature.map.environment.ChartStore
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Independent public landmarks, no saved trips, private tracks or media. */
@RunWith(AndroidJUnit4::class)
class HarborFilmAndroidTest {
    @Test fun offlineIslandsInPlaybackAndEncodedFilm() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val a = GeoPoint(40.68925,-74.0445)
        val b = GeoPoint(40.6996,-74.04185)
        val water = ChartStore.coastLookup(app)
        check(water(a) == false && water(b) == false)
        check(water(GeoPoint(40.695,-74.032)) == true)
        check(ChartStore.layer(app).covers(.293,.376,.001,.001))
        val start = java.time.Instant.parse("2026-05-02T16:00:00Z").toEpochMilli()
        val stops = listOf(
            Visit("south", location=a, startTimestampEpochMs=start, endTimestampEpochMs=start+360000),
            Visit("north", location=b, startTimestampEpochMs=start+1080000, endTimestampEpochMs=start+1440000))
        val path = listOf(a, GeoPoint(40.689,-74.042), GeoPoint(40.695,-74.037), GeoPoint(40.698,-74.038), b)
        val length = GeodesicUtils.pathDistanceMeters(path)
        val ferry = MovementSegment("sailing",start+360000,start+1080000,a,b,
            simplifiedPoints=path,distanceMeters=length,durationMillis=720000,
            transport=TransportPrediction(TransportMode.FERRY,.99f,"synthetic"),
            geometryProvenance=GeometryProvenance.SIMPLIFIED_OBSERVED)
        val trip = Trip("demo","뉴욕항의 두 섬","2026-05-02","2026-05-02",length)
        val model = TravelMapRenderModel(stops,listOf(ferry))
        val live = TravelStoryTimeline.build(model)
        val film = TravelVideoExporter.buildExportTimeline(trip,model,StoryDurationProfile.SHORT)
        for (timeline in listOf(live,film)) {
            check(PlaceResolver.prepareChapters(app,timeline).leg(1) == "리버티섬 → 엘리스섬")
        }
        val startNs=System.nanoTime()
        val file = requireNotNull(TravelVideoExporter.exportVideo(app,trip,model,
            StoryDurationProfile.SHORT,includeMusic=false,resolution=VideoResolution.LANDSCAPE_HD))
        val elapsed=System.nanoTime()-startNs
        File(app.getExternalFilesDir(null),"pilot.txt").writeText("export=$elapsed")
        val decoder = MediaMetadataRetriever()
        try {
            decoder.setDataSource(file.absolutePath)
            var clock = film.titleCard!!.durationSeconds
            for (ep in film.episodes) {
                val time = ((clock + ep.durationStorySeconds*.5f)*1_000_000L).toLong()
                val image = requireNotNull(decoder.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST))
                try {
                    check(image.width==1280 && image.height==720)
                    // Exclude credit bars, HUD and edge shadows when detecting a missing map.
                    val bins = HashMap<Int, Int>()
                    var samples = 0
                    for (y in 180..540 step 6) for (x in 240..1040 step 6) {
                        val color = image.getPixel(x,y) and 0xf8f8f8
                        bins[color] = (bins[color] ?: 0) + 1
                        samples++
                    }
                    check(bins.size > 12 && bins.values.max() < samples * .96) { "Empty map at $time" }
                } finally { image.recycle() }
                clock += ep.durationStorySeconds
            }
            file.copyTo(File(app.getExternalFilesDir(null),"harbor.mp4"),overwrite=true)
            Unit
        } finally {
            decoder.release()
            file.delete()
        }
    }
}
