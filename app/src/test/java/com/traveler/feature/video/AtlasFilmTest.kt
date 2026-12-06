package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.terrain.SharedRouteGeometry
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.media.PhotoStoryEligibility
import com.traveler.core.media.PhotoStoryMoment
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import kotlin.math.*

class AtlasFilmTest {
    private val start = GeoPoint(40.7128,-74.0060)
    private val end = GeoPoint(42.1292,-80.0851)
    private val drive = MovementSegment("drive",1_000L,7_201_000L,start,end,
        distanceMeters = 600_000.0, durationMillis = 7_200_000L,
        transport = TransportPrediction(TransportMode.CAR,.95f,"test"))

    @Test fun oldAndNewStrokeErrorUnderTheSame1080pCamera() {
        val path = SharedRouteGeometry.sampledPath(drive)
        assertEquals(start,path.first())
        assertEquals(end,path.last())
        assertTrue(drive.simplifiedPoints.isEmpty())
        // The pre-2.6 camera used 80% of 1920 px for .06/180 normalised world units.
        val scale = 1920 * .80 * 180 / .06
        fun miss(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
            val point = WebMercator.project(p)
            val from = WebMercator.project(a)
            val to = WebMercator.project(b)
            val x = to.x - from.x
            val y = to.y - from.y
            val t = (((point.x-from.x)*x + (point.y-from.y)*y)/(x*x+y*y)).coerceIn(0.0,1.0)
            return hypot(point.x-from.x-t*x,point.y-from.y-t*y)*scale
        }
        var oldMax = 0.0
        var newMax = 0.0
        for (i in 0..1000) {
            val t = i/1000.0
            val p = GeodesicUtils.interpolate(start,end,t)
            val k = min(path.lastIndex-1,(t*path.lastIndex).toInt())
            oldMax = max(oldMax,miss(p,start,end))
            newMax = max(newMax,miss(p,path[k],path[k+1]))
        }
        println("Mercator error in pixels at fixed original zoom: before=$oldMax after=$newMax")
        assertTrue(oldMax > 500)
        assertTrue("Projected miss was $newMax px", newMax < .2)
    }

    @Test fun seamTracksCanonicalDistanceAtEveryFrameAndWhenSeekingBackwards() {
        val model = TravelMapRenderModel(emptyList(),listOf(drive))
        val story = TravelStoryTimeline.build(model, StoryDurationProfile.SHORT)
        val count = (story.totalStoryDurationSeconds*30).toInt()
        val scene = com.traveler.feature.map.threed.SceneGeometry(model,story,emptyList())
        var checked = 0
        for (i in count downTo 1) {
            val state = story.evaluateAtStoryTime(i/30f)
            if (state.currentSegment == null) continue
            val fraction = requireNotNull(state.routeFraction)
            val marker = GeodesicUtils.interpolate(start,end,fraction)
            assertTrue(GeodesicUtils.distanceMeters(marker,state.currentPosition) < .01)
            val xyz = requireNotNull(scene.routePosition(state))
            val expected = com.traveler.feature.map.threed.EarthGeometry.position(marker,12.0)
            assertTrue((xyz-expected).length() * 6371000 < .05)
            checked++
        }
        assertTrue(checked > 10)
    }

    @Test fun adjacentPhotographsKeepTheirMatAcrossTheScheduledSeparator() {
        val visit = Visit("city","New York",location=start,startTimestampEpochMs=1000L,endTimestampEpochMs=61000L)
        val photos = listOf("a","b").map { id ->
            MediaItem(id,"file:///$id.jpg","$id.jpg","image/jpeg",2000L,matchedVisitId=visit.id)
        }
        val selection = photos.mapIndexed { i, photo ->
            PhotoStoryMoment(photo.id,photo,2000L,2000L+i,"VISIT",visit.id,start,null,"c$i",i,PhotoStoryEligibility.ELIGIBLE)
        }
        val model = TravelMapRenderModel(listOf(visit),emptyList(),photos,
            photoSelections=mapOf(StoryDurationProfile.SHORT.name to selection))
        val story = TravelStoryTimeline.build(model,StoryDurationProfile.SHORT)
        assertEquals(2,story.photoMoments.size)
        val a = story.photoMoments.first()
        val b = story.photoMoments.last()
        val direction = FilmDirection(story,null)
        fun frame(t: Float) = direction.shot(story.evaluateAtStoryTime(t),t)
        val middle = frame((a.displayEndStorySeconds+b.displayStartStorySeconds)/2)
        assertEquals("a",middle.photo?.id)
        assertEquals(1f,middle.media,.001f)
        val transition = frame(b.displayStartStorySeconds+.1f)
        assertEquals("b",transition.photo?.id)
        assertEquals("a",transition.previousPhoto?.id)
        assertTrue(transition.crossfade in .01f.. .99f)
    }

    @Test fun routeBreaksNeverBecomeRecordedSamples() {
        val gap = drive.copy(id="bridge_gap",geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)
        assertTrue(gap.isRecordingGap)
        assertEquals(listOf(start,end), SharedRouteGeometry.sampledPath(gap))
    }

    @Test fun localSunAndPolarSeasonsAreIndependentOfDeviceTimeZone() {
        val noon = Instant.parse("2026-06-21T12:00:00Z").toEpochMilli()
        assertFalse(FilmLight.at(noon,0.0,0.0).dark)
        assertTrue(FilmLight.at(noon,0.0,180.0).dark)
        assertFalse(FilmLight.at(noon,82.0,178.0).dark)
        assertTrue(FilmLight.at(noon,-82.0,0.0).dark)
        assertEquals(FilmLight.at(noon,0.0,-180.0).land,FilmLight.at(noon,0.0,180.0).land)
        assertEquals(FilmLight.PAPER,FilmLight.at(0,0.0,0.0))
    }
}
