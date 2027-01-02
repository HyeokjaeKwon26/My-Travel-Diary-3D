package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.story.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlaceResolverTest {
    private val p=GeoPoint(36.91472,-111.45584)
    private val q=GeoPoint(36.86210,-111.44064)
    private val a=Visit("a","내가 정한 전망대",location=p,startTimestampEpochMs=100000,endTimestampEpochMs=1000000,isUserOverride=true)
    private val b=Visit("b","다음 기록",location=q,startTimestampEpochMs=2000000,endTimestampEpochMs=4000000)
    private val seg=MovementSegment("s",1000000,2000000,p,q,simplifiedPoints=listOf(p,q),distanceMeters=6100.0,durationMillis=1000000,
        transport=TransportPrediction(TransportMode.CAR,1f,"test"),geometryProvenance=GeometryProvenance.OBSERVED)
    private val tl=TravelStoryTimeline.build(TravelMapRenderModel(listOf(a,b),listOf(seg)))
    private val i=tl.episodes.indexOfFirst { it is StoryEpisode.MovementEpisode }
    private val state=tl.evaluate(.5f).copy(isTitleCardActive=false,isEndCardActive=false,currentVisit=null,currentSegment=seg,episodeIndex=i,currentPosition=p)
    private val dir=File("src/main/assets/places")
    private val atlas=File(dir,"regions.bin").inputStream().use { JourneyPlaces(it) }
    private val towns=Localities(File(dir,"localities.bin").readBytes())
    private val r=PlaceResolver(atlas,towns,PlaceChapters(tl))

    @Test fun motorwayReferenceIsNotAVisitAndDoesNotCrossIntoWater() {
        val regional=File(dir,"regions.bin").inputStream().use {
            JourneyPlaces(it,File(dir,"countries.txt").readLines())
        }
        val point=GeoPoint(42.966,-76.85)
        val resolver=PlaceResolver(regional,towns,PlaceChapters(tl))
        assertNull(resolver.proximity(point))
        assertEquals("뉴욕주",regional.travelRegion(point))
        assertTrue(resolver.bearings(point)?.contains("km")==true)
        assertNull(resolver.bearings(GeoPoint(0.0,0.0)))
        assertNull(resolver.bearings(GeoPoint(90.0,0.0)))
        val frame=state.copy(currentPosition=point,episodeIndex=-1)
        val cue=resolver.cue(frame)!!
        assertTrue(cue.headline.contains("km"))
        assertEquals("뉴욕주",cue.line)
        assertEquals(PlaceEvidence.MOVE,cue.evidence)
        assertFalse(resolver.cue(frame.copy(currentVisit=a))!!.headline.contains("km"))
        assertFalse(resolver.cue(frame.copy(currentSegment=seg.copy(
            geometryProvenance=GeometryProvenance.ENDPOINT_INTERPOLATED)))!!.headline.contains("km"))
    }

    @Test fun wideLakeGetsARealAnchorBeforeSmallerShorelines() {
        val data=PlaceAtlas(File(dir,"context.bin").readBytes())
        val prepared=RegionalNames(data,emptyList())
        val center=GeoPoint(42.99,-76.83)
        val window=SignWindow()
        window.around(prepared,center,.71,.71)
        val first=checkNotNull(window.lakeAnchor)
        window.around(prepared,center,3.0,3.0)
        assertNull(window.lakeAnchor)
        assertEquals(PlaceAtlas.LAKE,first.kind)
        assertEquals("온타리오호",first.name)
        assertTrue(first in data.query(first.point,.001,.001,false))
    }

    @Test fun phase151VisitTakesPrecedence() {
        assertEquals("애리조나",atlas.label(state))
        val v=state.copy(currentVisit=a,currentSegment=null)
        assertEquals(a.placeName,r.cue(v)!!.headline)
        assertEquals(PlaceEvidence.MANUAL,r.cue(v)!!.evidence)
        assertEquals(PlaceEvidence.ESTIMATE,r.cue(v.copy(currentVisit=b.copy(confidence=.2f)))!!.evidence)
        assertNull(r.cue(v.copy(isTitleCardActive=true)))
        assertEquals(PlaceEvidence.PRIVATE,r.cue(v.copy(currentVisit=a.copy(placeName="Private place")))!!.evidence)
    }
    @Test fun phase152OnlyVisibleNeighbours() {
        assertTrue(i>0)
        assertEquals("내가 정한 전망대 → 다음 기록",r.cue(state)!!.headline)
        assertEquals(PlaceEvidence.ESTIMATE,r.cue(state.copy(currentSegment=seg.copy(geometryProvenance=GeometryProvenance.ESTIMATED_GEODESIC)))!!.evidence)
        assertEquals(PlaceEvidence.GAP,r.cue(state.copy(currentSegment=seg.copy(id="bridge_test",geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)))!!.evidence)
        val hidden=PlaceChapters(TravelStoryTimeline.build(TravelMapRenderModel(listOf(a,b.copy(placeName="Private place")),listOf(seg))))
        assertEquals("내가 정한 전망대 출발",hidden.leg(i))
    }
    @Test fun flightsNeverNameTownsBeneathThemAsNearbyStops() {
        val plane = seg.copy(transport=TransportPrediction(TransportMode.AIRPLANE,1f,"test"))
        val flight = state.copy(currentSegment=plane,currentTransportMode=TransportMode.AIRPLANE)
        val cue = r.cue(flight)!!
        assertEquals("내가 정한 전망대 → 다음 기록",cue.headline)
        assertEquals("애리조나 상공",cue.line)
        assertTrue(r.cue(state)!!.line.contains("페이지 인근"))
        val atlas = PlaceAtlas(File(dir,"context.bin").readBytes())
        assertEquals(atlas.query(p,.14,.14).filter { it.kind!=PlaceAtlas.ROAD },atlas.query(p,.14,.14,false))
    }

    @Test fun phase153BundledGrid() {
        var old=0; var hints=0
        val points=listOf(GeoPoint(36.91471862792969,-111.45584106445312),GeoPoint(36.86210632324219,-111.44064331054688))
        for(c in points) for(y in -10..10) for(x in -10..10) {
            val pt=GeoPoint(c.latitude+y*.005,c.longitude+x*.005)
            if(atlas.at(pt)!="애리조나") old++
            if(r.proximity(pt)!=null) hints++
            assertEquals(PlaceEvidence.MOVE,r.cue(state.copy(currentPosition=pt))!!.evidence)
        }
        println("LOCATION_BASELINE old=$old nearby=$hints samples=882")
        assertEquals(0,old)
        assertTrue(hints in 290..375)
        assertEquals("페이지 인근",r.proximity(p))
        assertEquals("LeChee 인근",r.proximity(q))
        assertNull(r.proximity(GeoPoint(36.889,-111.448)))
    }
    @Test fun phase154RealGeographyAndRoadEvidence() {
        val atlas=PlaceAtlas(File(dir,"context.bin").readBytes())
        val signs=atlas.query(p,.14,.14)
        assertTrue(signs.any{it.name=="파월호" && it.kind==PlaceAtlas.LAKE})
        assertTrue(signs.any{it.name.contains("콜로라도") && it.kind==PlaceAtlas.RIVER})
        assertTrue(signs.any{it.name=="89번 도로" && it.kind==PlaceAtlas.ROAD})
        assertNull(atlas.road(seg,1500000))
        val label=signs.first{it.name=="89번 도로"}
        val angle=Math.toRadians(label.heading.toDouble())
        val points=List(3) { j ->
            val m=j*55.0/111195
            LocationPoint("fix$j",1500000L+(j-1)*10000,GeoPoint(label.point.latitude+m*kotlin.math.cos(angle),
                label.point.longitude+m*kotlin.math.sin(angle)/kotlin.math.cos(Math.toRadians(label.point.latitude))))
        }
        val observed=seg.copy(rawPoints=points)
        assertEquals(label.name,atlas.road(observed,1500000L))
        assertNull(atlas.road(observed.copy(geometryProvenance=GeometryProvenance.ENDPOINT_INTERPOLATED),1500000))
        assertNull(atlas.road(observed.copy(userOverrideMode=TransportMode.AIRPLANE),1500000))
    }
    @Test fun phase155DatelineIsDeterministic() {
        val atlas=PlaceAtlas(File(dir,"context.bin").readBytes())
        val a=atlas.query(GeoPoint(-16.0,180.0),1.0,2.0)
        assertEquals(a,atlas.query(GeoPoint(-16.0,-180.0),1.0,2.0))
        assertTrue(atlas.query(GeoPoint(90.0,180.0),.01,.01).isEmpty())
        assertTrue(atlas.query(GeoPoint(37.0,-111.5),.05,.1).isNotEmpty())
    }


    @Test fun phase156AlternativePositionsAndRepeatability() {
        var attempts=0
        assertTrue(alternateLabel(90f,120f,70f,14f,1f) {_,_,_,_-> ++attempts==3 })
        assertFalse(alternateLabel(90f,120f,70f,14f,1f) {_,_,_,_-> false })
        val prepared=RegionalNames(PlaceAtlas(File(dir,"context.bin").readBytes()),emptyList())
        val window=SignWindow()
        val signs=window.around(prepared,p,.06,.09)
        assertTrue(signs.any{it.name=="파월호"})
        window.around(prepared,GeoPoint(0.0,0.0),.02,.02)
        assertEquals(signs,window.around(prepared,p,.06,.09))
    }

    @Test fun phase157EveryJumpIsInsideItsCompressedEpisode() {
        tl.episodes.indices.forEach { index -> assertEquals(index,tl.evaluate(tl.jumpTo(index)).episodeIndex) }
        assertEquals(0f,tl.jumpTo(-1))
    }
    @Test fun movieRetainsHomeAndConnectingLegAcrossAllProfiles() {
        val home = a.copy(placeName="Home", placeId="inferred_home")
        val photo = MediaItem("one","content://one","test.jpg","image/jpeg",home.startTimestampEpochMs,matchedVisitId=home.id)
        val original = TravelMapRenderModel(listOf(home,b),listOf(seg),listOf(photo))
        val trip = Trip("x","Home","2026-07-01","2026-07-01",6100.0,totalMediaCount=1)
        for (profile in com.traveler.core.media.StoryDurationProfile.entries) {
            val plan = com.traveler.feature.video.planFilm(trip,original,profile,null)
            assertSame(original,plan.model)
            val film = plan.timeline
            assertEquals("Home",film.titleCard!!.title)
            assertEquals("Home",film.endCard!!.title)
            assertEquals("6.1 km",film.endCard!!.totalDistanceStr)
            assertEquals("1 Memory",film.endCard!!.memoriesCountStr)
            assertEquals(home.id,(film.episodes.first() as StoryEpisode.VisitEpisode).visit.id)
            assertEquals(seg.id,film.episodes.filterIsInstance<StoryEpisode.MovementEpisode>().single().segment.id)
            assertEquals(6100.0,film.evaluate(.5f).totalTripDistanceMeters,.1)
        }
    }
    @Test fun phase159SeekAndFilmUseTheSameWords() {
        val film=PlaceResolver(atlas,towns,PlaceChapters(tl))
        val forwards=(0..100).map{film.cue(tl.evaluate(it/100f))}
        for(k in 100 downTo 0) assertEquals(forwards[k],r.cue(tl.evaluate(k/100f)))
    }

    @Test fun headerIgnoresMotionButFollowsSeeksBordersAndPrivacy() {
        fun header(frame: TravelPlaybackState, broad: Boolean = false) =
            playbackHeader(frame, tl, r, atlas, broad, short = false)
        val moving = state.copy(progress = .6f, currentTraveledDistanceMeters = 3200.0,
            cameraCenter = q, currentHeadingDegrees = 182f)
        assertEquals(header(state), header(moving))
        assertEquals("", header(moving).distance)
        assertEquals(PlaybackOverlayContent.distance(moving), header(moving, true).distance)
        // Two points in the same region must retain the heading. A real border must change it.
        assertEquals(header(state), header(state.copy(currentPosition = q)))
        assertNotEquals(header(state), header(state.copy(currentPosition = GeoPoint(37.8,-111.6))))
        assertNotEquals(header(state), header(state.copy(storyTimeMs = state.storyTimeMs + 86400000)))
        val hidden = state.copy(currentVisit = a.copy(placeName = "Private place"))
        assertEquals(PlaceEvidence.PRIVATE, header(hidden).cue?.evidence)
        assertNull(header(hidden).country)
        assertEquals("", header(hidden, true).distance)
        val photo = MediaItem("p","content://p","one.jpg","image/jpeg",state.storyTimeMs)
        assertNotEquals(header(state), header(state.copy(activePhoto = photo)))
        val reference = PlaceResolver(atlas, towns, PlaceChapters(tl))
        for (i in (0..400) + (400 downTo 0)) {
            val frame = tl.evaluate(i / 400f)
            val expected = reference.displayCue(frame)
            val actual = header(frame)
            assertEquals(expected, actual.cue)
            assertEquals(expected?.headline ?: frame.currentVisit?.publicCaption() ?: atlas.label(frame), actual.region)
            assertEquals(PlaybackOverlayContent.date(frame, tl), actual.calendar.date())
            assertEquals(PlaybackOverlayContent.day(frame, tl, null), actual.calendar.day(tl.firstDate))
        }
    }

    @Test fun rankedSignsKeepTiesAndExactOrderAtCrowdedViewsAndDateline() {
        val data = PlaceAtlas(File(dir,"context.bin").readBytes())
        for (center in listOf(GeoPoint(37.0,-111.5), GeoPoint(42.375,-71.0), GeoPoint(-16.0,180.0))) {
            val sites = List(96) { PlaceAtlas.Sign(center, "site-${it/6}", PlaceAtlas.LANDMARK, it) }
            val names = RegionalNames(data, sites)
            val window = SignWindow()
            // Each center lies exactly on a grid cell at all three zoom levels.
            for (span in listOf(.125,.25,.5)) {
                val radius = span * .25 * 4.6
                val scale = kotlin.math.cos(Math.toRadians(center.latitude))
                val candidates = data.query(center, radius, radius, span <= .25) + sites
                val counts = mutableMapOf<String, Int>()
                val expected = candidates.sortedBy {
                    kotlin.math.abs(it.point.latitude - center.latitude) +
                        kotlin.math.abs(Math.IEEEremainder(it.point.longitude - center.longitude, 360.0)) * scale
                }.filter {
                    val n = counts[it.name] ?: 0
                    counts[it.name] = n+1
                    n < 4
                }.take(60)
                assertEquals(expected, window.around(names, center, span, span))
            }
        }
    }

    @Test fun harbourAndDirectionRemainIndependentOfPlaybackSpeed() {
        val geo = ReplayAtlas(java.nio.ByteBuffer.wrap(File(dir,"replay.atlas").readBytes()))
        val port = GeoPoint(40.69,-74.035)
        val dock = GeoPoint(40.698,-74.017)
        assertEquals("뉴욕항",geo.water(port))
        assertNotNull(geo.water(GeoPoint(44.0,-82.0)))
        assertNull(geo.region(GeoPoint(0.0,-30.0)))
        assertNull(geo.water(GeoPoint(39.74,-104.99)))
        val areas = File(dir,"regions.bin").inputStream().use { JourneyPlaces(it,File(dir,"countries.txt").readLines()) }
        assertEquals("뉴욕주",areas.regionName(geo.region(GeoPoint(40.78,-73.97))!!))
        assertEquals("미국",areas.nation(geo.region(GeoPoint(40.78,-73.97))!!))
        assertEquals("대한민국",areas.nation(geo.region(GeoPoint(37.56,126.98))!!))
        val boat = seg.copy(startPoint=dock,endPoint=port,simplifiedPoints=listOf(dock,port),
            transport=TransportPrediction(TransportMode.FERRY,1f,"test"))
        val stop = b.copy(placeName="리버티섬",location=port)
        val timeline = TravelStoryTimeline.build(TravelMapRenderModel(listOf(stop),listOf(boat)))
        val resolver = PlaceResolver(areas,towns,PlaceChapters(timeline),geo=geo)
        val moving = (0..200).map { timeline.evaluate(it/200f) }.filter { it.currentSegment != null }
        assertTrue(moving.size > 5)
        for (frame in moving.reversed()) {
            val cue = resolver.displayCue(frame,1f)!!
            assertEquals("뉴욕항",cue.headline)
            assertEquals("리버티섬 방면",cue.line)
            assertEquals(cue,resolver.displayCue(frame,0f))
            assertEquals(cue,resolver.displayCue(frame,3f))
            assertNull(resolver.country(frame))
            assertEquals(PlaceEvidence.PRIVATE,resolver.displayCue(frame.copy(
                currentVisit=stop.copy(placeName="Private place")))?.evidence)
        }
    }
}
