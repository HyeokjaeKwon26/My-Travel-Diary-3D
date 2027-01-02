package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ReplayBoundaryTest {
    private val p = GeoPoint(42.966,-76.85)
    private fun pt(d: Double) = p.copy(longitude = p.longitude + d, accuracyMeters = 8f)
    private val visit = Visit("stop", location=p, startTimestampEpochMs=1000000, endTimestampEpochMs=4000000)
    private val car = TransportPrediction(TransportMode.CAR,1f,"test")
    private val a = MovementSegment("a",0,1000000,pt(-.2),p,simplifiedPoints=listOf(pt(-.2),p),
        distanceMeters=16000.0,durationMillis=1000000,transport=car,geometryProvenance=GeometryProvenance.OBSERVED)
    private val b = a.copy(id="b",startPoint=p,endPoint=pt(.4),simplifiedPoints=listOf(p,pt(.4)),
        startTimestampEpochMs=4000000,endTimestampEpochMs=6000000,durationMillis=2000000,distanceMeters=32000.0)
    private val samples = listOf(.3,.004,.011,.018,.3,.4).mapIndexed { i,x ->
        LocationPoint("p$i",4000000L+listOf(0,30000,60000,90000,1300000,2000000)[i],
            pt(x),if(i==0||i==5)LocationSource.TIMELINE_JSON else LocationSource.DEVICE_SENSOR)
    }
    private val bad=b.copy(startPoint=pt(.3),rawPoints=samples,simplifiedPoints=samples.map{it.coordinate})
    private fun model(x:MovementSegment=bad,v:Visit=visit) = TravelMapRenderModel(listOf(v),listOf(a,x))
    private fun film(x:MovementSegment=bad,v:Visit=visit) = TravelStoryTimeline.build(model(x,v))
    @Test fun repairsOnlyThePresentationAndKeepsCounter() {
        val src=model()
        val tl=TravelStoryTimeline.build(src)
        assertEquals(pt(.3),src.segments.last().startPoint)
        assertEquals(48000.0,tl.totalTripDistanceMeters,.001)
        assertEquals(p,(tl.episodes.last() as StoryEpisode.MovementEpisode).pathPoints.first())
        assertEquals(p,src.playbackSegments.last().startPoint)
        assertSame(src.playbackSegments,src.playbackSegments)
        assertSame(b,model(b).playbackSegments.last())
    }
    @Test fun reverseBoundary() {
        val reversed = samples.reversed().map { it.copy(timestampEpochMs=10000000L-it.timestampEpochMs) }
        val leg=bad.copy(rawPoints=reversed,startPoint=pt(.4),endPoint=pt(.3),simplifiedPoints=reversed.map{it.coordinate})
        val stop=visit.copy(startTimestampEpochMs=6000000,endTimestampEpochMs=6100000)
        assertEquals(p,model(leg,stop).playbackSegments.last().endPoint)
    }
    @Test fun manualSparseAndPlausibleReturnsAreUntouched() {
        val cases=listOf(bad.copy(isUserOverride=true),bad.copy(userOverrideMode=TransportMode.BUS),
            bad.copy(rawPoints=samples.take(4)),bad.copy(rawPoints=samples.map{it.copy(source=LocationSource.MANUAL_USER)}),
            bad.copy(rawPoints=samples.map{it.copy(coordinate=it.coordinate.copy(accuracyMeters=120f))}),
            bad.copy(rawPoints=samples.map{if(it.id=="p4")it.copy(coordinate=pt(.29))else it}),
            bad.copy(rawPoints=samples.map{if(it.id=="p1")it.copy(coordinate=pt(.299))else it}))
        for(leg in cases)assertSame(leg,model(leg).playbackSegments.last())
        assertSame(bad,model(bad,visit.copy(isUserOverride=true)).playbackSegments.last())
        assertSame(bad,model(bad,visit.copy(placeName="Private place")).playbackSegments.last())
    }
    @Test fun rollingStopPreservesSeekSpeedAndOrder() {
        for(profile in StoryDurationProfile.entries){
            val tl=TravelStoryTimeline.build(model(),profile)
            val stop=tl.episodes[1] as StoryEpisode.VisitEpisode
            assertTrue(stop.passThrough)
            assertEquals(0f,stop.durationStorySeconds,0f)
            val cut=tl.episodes.first().durationStorySeconds
            assertEquals(2,tl.evaluateAtStoryTime(cut).episodeIndex)
            val frames=(-4..4).map { tl.evaluateAtStoryTime(cut+it*.01f) }
            assertTrue(frames.none { it.currentVisit!=null || it.currentSpeedKmh<=0 })
            assertTrue(frames.zipWithNext().all{(x,y)->x.currentPosition.longitude<y.currentPosition.longitude &&
                x.currentTraveledDistanceMeters<y.currentTraveledDistanceMeters})
            val x=frames[4].currentPosition.longitude-frames[3].currentPosition.longitude
            val y=frames[5].currentPosition.longitude-frames[4].currentPosition.longitude
            assertEquals(1.0,x/y,.04)
            assertNotNull(tl.evaluate(tl.jumpTo(1)).currentSegment)
        }
    }
    @Test fun keepManualPrivateDisconnectedAndPhotoVisits() {
        fun held(t:TravelStoryTimeline) = assertTrue(t.episodes.filterIsInstance<StoryEpisode.VisitEpisode>()
            .all{it.durationStorySeconds>0 && !it.passThrough})
        held(film(b,visit.copy(isUserOverride=true)))
        held(film(b,visit.copy(placeName="Private place")))
        held(film(b.copy(startTimestampEpochMs=4100000)))
        held(film(b.copy(startPoint=pt(.1),simplifiedPoints=listOf(pt(.1),pt(.4)))))
        val photo=MediaItem("p","content://p","p.jpg","image/jpeg",2000000)
        val moment=PhotoStoryMoment("p",photo,2000000,2000000,"VISIT","stop",p,null,"c",1,PhotoStoryEligibility.ELIGIBLE)
        val m=model().copy(photos=listOf(photo),photoSelections=mapOf("STANDARD" to listOf(moment)))
        val tl=TravelStoryTimeline.build(m)
        held(tl)
        assertEquals("p",tl.photoMoments.single().mediaId)
        val shot=moment.copy(parentType="MOVEMENT",parentId="b",effectiveStoryTimestampEpochMs=4600000,routeFraction=.32)
        val rolling=TravelStoryTimeline.build(m.copy(photoSelections=mapOf("STANDARD" to listOf(shot))))
        val hold=rolling.photoMoments.single()
        val at=rolling.evaluateAtStoryTime(hold.displayStartStorySeconds+.05f)
        assertEquals(.32,at.routeFraction!!,.0001)
        assertEquals("p",at.activePhoto?.id)
    }
    @Test fun fastTravelHasStableHeadingAndImmediatePrivacy() {
        val tl=film()
        val dir=File("src/main/assets/places")
        val atlas=File(dir,"regions.bin").inputStream().use { JourneyPlaces(it,File(dir,"countries.txt").readLines()) }
        val resolver=PlaceResolver(atlas,Localities(File(dir,"localities.bin").readBytes()),PlaceChapters(tl))
        val frames=(0..100).map{tl.evaluate(it/101f)}
        val names=frames.map{resolver.displayCue(it,2f)?.headline}
        assertEquals(setOf("뉴욕주"),names.toSet())
        for(i in frames.indices.reversed())assertEquals(names[i],resolver.displayCue(frames[i],2f)?.headline)
        val here=frames.first()
        assertEquals(resolver.cue(here),resolver.displayCue(here,0f))
        assertEquals(PlaceEvidence.PRIVATE,resolver.displayCue(here.copy(currentVisit=visit.copy(placeName="Private place")))?.evidence)
        assertEquals("50분 머묾",resolver.displayCue(tl.evaluate(tl.jumpTo(1)))?.line)
    }
}
