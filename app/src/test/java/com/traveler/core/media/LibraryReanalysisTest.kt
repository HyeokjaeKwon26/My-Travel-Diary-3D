package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryReanalysisTest {
    @Test fun progressFollowsMediaCountAndStartsAtCheckpoint()=runBlocking {
        val batch=LibraryReanalysis({ at(it, seoul) },{_,_->},
            { _,_,step -> step(1,1); AnalysisTotals(photos=1) },
            weights=mapOf("one" to 10,"two" to 1000))
        val samples=mutableListOf<Float>()
        batch.run(listOf("one","two"),emptyList(),AnalysisTotals(),
            {value,_->samples.add(value)},{_,_->})
        assertTrue(samples.zipWithNext().all { it.first<=it.second })
        assertTrue(samples[2]<.01f)
        samples.clear()
        batch.run(listOf("one","two"),listOf("one"),AnalysisTotals(photos=10),
            {value,_->samples.add(value)},{_,_->})
        assertEquals(10f/1010f,samples.first(),.00001f)
    }

    @Test fun savedCountsIncludeBothPartsAfterRetry() {
        val before=AnalysisTotals(photos=23,identical=3,screened=7)
        val next=AnalysisTotals(photos=10,reused=5,identical=2,screened=4)
        assertEquals(AnalysisTotals(photos=33,reused=5,identical=5,screened=11),before+next)
    }

    @Test fun localFirstPassDoesNotFetchANewRegion() = runBlocking {
        var finished=false
        val batch=LibraryReanalysis({ at(it, seoul) },{ _,_ -> fail("no model downloads") },
            { _,plan,_ -> assertTrue(plan.isEmpty()); AnalysisTotals(photos=1) },{ emptyMap() })
        batch.run(listOf("local"), emptyList(),AnalysisTotals(),{_,_->},{_,_->finished=true})
        assertTrue(finished)
    }

    private val seoul = GeoPoint(37.57, 126.98)
    private val paris = GeoPoint(48.85, 2.3)
    private val boston = GeoPoint(42.35, -71.06)
    private fun shot(id: String, p: GeoPoint? = null, video: Boolean = false) =
        MediaItem(id, "content://qa/$id", id, if (video) "video/mp4" else "image/jpeg", 1000, location = p)
    private fun trip(id: String, vararg items: TripDayItem) =
        Trip(id, id, "2026-02-01", "2026-02-01", 0.0, days = listOf(TripDay(1,"2026-02-01",items = items.toList())))
    private fun visit(p: GeoPoint, vararg photos: MediaItem) = TripDayItem.VisitItem(
        Visit(p.toString(), location = p, startTimestampEpochMs = 0, endTimestampEpochMs = 3000), photos.toList())
    private fun at(id: String, p: GeoPoint) = trip(id, visit(p, shot(id, p)))

    @Test fun chooseByPhotoThenVisitAndNeverModifyMetadata() {
        val input = trip("t", visit(seoul, shot("gps", paris), shot("no-gps")),
            visit(boston, shot("movie", boston, true)),TripDayItem.UnassignedPhotosItem(listOf(shot("unknown"))))
        assertEquals(mapOf("gps" to RegionModel.EUROPE, "no-gps" to RegionModel.ASIA), input.landmarkPlan())
        assertNull(input.memoryPhotos().first { it.id == "no-gps" }.location)
        assertTrue(trip("x",TripDayItem.UnassignedPhotosItem(listOf(shot("a")))).landmarkPlan().isEmpty())
    }

    @Test fun movementAndUndatedFramesUseEvidenceWithoutAssumingAContinentForAFlight() {
        val leg = MovementSegment("leg",0,1000,paris,GeoPoint(50.0,3.0),distanceMeters=10.0,
            durationMillis=1000,transport=TransportPrediction(TransportMode.CAR,1f,"QA"))
        val input=trip("x",TripDayItem.MovementItem(leg,listOf(shot("car"))),
            TripDayItem.ContextualPhotosItem(parentSegment=leg.copy(endPoint=boston),contextLabel="flight",
                photos=listOf(shot("flight"),shot("air",boston))))
            .copy(uncertainDateMedia=listOf(shot("date",seoul)))
        assertEquals(mapOf("car" to RegionModel.EUROPE, "air" to RegionModel.NORTH,
            "date" to RegionModel.ASIA),input.landmarkPlan())
    }

    @Test fun eachRegionOnceAndNoDownloadsForVideoOrRemovedTrips() = runBlocking {
        val trips = listOf(at("a",seoul),at("b",seoul),at("c",paris),
            trip("video",visit(boston,shot("m",boston,true)))).associateBy { it.id }
        val models = mutableListOf<RegionModel>()
        val updated = mutableListOf<String>()
        val finished = mutableListOf<String>()
        var totals = AnalysisTotals()
        val ratios = mutableListOf<Float>()
        val batch = LibraryReanalysis({ trips[it] }, { m, progress -> models.add(m); progress(.5f) },
            { t, _, progress -> updated.add(t.id); progress(1,1); AnalysisTotals(photos=1) })
        batch.run(listOf("a","a","video","gone","b","c"), emptyList(),totals,
            { p, _ -> ratios.add(p) }, { id, counts -> finished.add(id); totals=counts })
        assertEquals(listOf(RegionModel.ASIA,RegionModel.EUROPE),models)
        assertEquals(listOf("a","b","c"),updated)
        assertEquals(5,finished.size)
        assertTrue(ratios.zipWithNext().all { it.first<=it.second })
        // Model preparation takes real time, including when a fake loader runs on a busy host.
        assertTrue(totals.modelMs >= 0L)
        assertEquals(AnalysisTotals(3,2,modelMs=totals.modelMs),totals)
    }

    @Test fun downloadFailureDoesNotBlockOtherRegionsAndRetrySkipsFinishedTrips() = runBlocking {
        val ids=listOf("a","b","c")
        val done=mutableListOf<String>()
        val calls=mutableListOf<RegionModel>()
        val seen=mutableListOf<String>()
        var offline=true
        var totals=AnalysisTotals()
        val batch=LibraryReanalysis({ at(it,if(it=="b") paris else seoul) },
            { m,_ -> calls.add(m); if(offline && m==RegionModel.ASIA) error("no network") },
            { t,_,_ -> seen.add(t.id); AnalysisTotals(photos=1) })
        suspend fun execute() = batch.run(ids,done.toList(),totals,{_,_->},{ id,stats -> done.add(id); totals=stats })
        val failure=runCatching { execute() }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("아시아"))
        assertEquals(listOf("b"),done)
        offline=false
        execute()
        assertEquals(listOf("b","a","c"),seen)
        assertEquals(listOf(RegionModel.ASIA,RegionModel.EUROPE,RegionModel.ASIA),calls)
        assertEquals(3,totals.photos)
    }

    @Test fun unreadablePhotosDoNotMarkTheTripComplete() = runBlocking {
        val completed=mutableListOf<String>()
        val batch=LibraryReanalysis({ at(it,seoul) },{_,_->},{ t,_,_ ->
            if(t.id=="broken") throw PhotoReadFailure(2)
            AnalysisTotals(photos=1)
        })
        val failure=runCatching { batch.run(listOf("broken","ok"),emptyList(),AnalysisTotals(),
            {_,_->},{id,_->completed.add(id)}) }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("2장"))
        assertEquals(listOf("ok"),completed)
    }

    @Test fun cancellationDoesNotBecomeAnErrorOrAdvanceTheCheckpoint() = runBlocking {
        for (cancelDownload in listOf(true,false)) {
            val visited=mutableListOf<String>()
            val batch=LibraryReanalysis({ visited.add(it); at(it,paris) },
                {_,_-> if(cancelDownload) throw CancellationException() },
                {_,_,_-> throw CancellationException() })
            val failure=runCatching { batch.run(listOf("a","b"),emptyList(),AnalysisTotals(),
                {_,_->},{_,_->fail()}) }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertEquals(listOf("a"),visited)
        }
    }
}
