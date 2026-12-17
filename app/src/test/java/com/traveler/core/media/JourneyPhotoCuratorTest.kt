package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JourneyPhotoCuratorTest {
    @get:Rule val temp = TemporaryFolder()
    private val start = 1_780_000_000_000L
    private fun at(value: Double) = GeoPoint(0.0, value)
    private val car = MovementSegment("road",start,start+7200000,at(0.0),at(1.0),
        distanceMeters=111195.0,durationMillis=7200000,transport=TransportPrediction(TransportMode.CAR,1f,"test"))
    private fun shot(id: String, fraction: Double, gps: Double? = null) = MediaItem(id,"content://fixture/$id","$id.jpg",
        "image/jpeg",start+(fraction*7200000).toLong(),timestampConfidence=TimestampConfidence.EXIF_EXACT,
        matchedSegmentId=car.id, location=gps?.let(::at),
        locationConfidence=if (gps != null) LocationConfidenceLevel.GPS_EXACT else LocationConfidenceLevel.UNKNOWN)
    private fun picks(photos: List<MediaItem>, segment: MovementSegment = car) =
        PhotoStoryEngine.buildGlobalPhotoStoryMoments(emptyList(),listOf(segment),photos)

    @Test fun busyDestinationsAndDenseRoadsideBurstCannotCrowdOutTheRestOfTheRoad() {
        val stops = (1..50).map { Visit("v$it",location=at(1.0),startTimestampEpochMs=start+7200000+it*10000,
            endTimestampEpochMs=start+7205000+it*10000) }
        val photos = stops.map { shot(it.id,1.0).copy(matchedVisitId=it.id, matchedSegmentId=null,
            timestampEpochMs=it.startTimestampEpochMs) } +
            (0..1000).map { shot("burst$it", .04+it*.00001) } +
            (1..19).map { shot("road$it",it/20.0) }
        for (profile in StoryDurationProfile.entries) {
            fun select(all: List<MediaItem>) = PhotoStoryEngine.buildGlobalPhotoStoryMoments(stops,listOf(car),all,profile)
            val result = select(photos)
            val fractions = result.mapNotNull { it.routeFraction }
            assertEquals(result, select(photos.reversed()))
            assertTrue(fractions.size >= 4)
            assertTrue(fractions.first() < .12 && fractions.last() > .88)
            assertTrue(fractions.any { it in .4.. .6 })
            assertTrue(fractions.count { it < .06 } <= 1)
            assertTrue(result.any { it.parentType=="VISIT" })
            println("$profile route=$fractions total=${result.size}")
        }
    }

    @Test fun shortCutSpansAFragmentedRouteInsteadOfFillingFromTheStart() {
        val legs = (0..99).map { i -> car.copy(id="leg$i",startTimestampEpochMs=start+i*60000,
            endTimestampEpochMs=start+i*60000+59000,distanceMeters=1000.0,durationMillis=59000) }
        val photos = legs.map { shot(it.id,0.0).copy(matchedSegmentId=it.id,timestampEpochMs=it.startTimestampEpochMs+20000) }
        val result = PhotoStoryEngine.buildGlobalPhotoStoryMoments(emptyList(),legs,photos,StoryDurationProfile.SHORT)
        val indices = result.map { it.parentId.removePrefix("leg").toInt() }
        assertEquals(15,indices.size)
        assertEquals(0,indices.first())
        assertEquals(99,indices.last())
        assertTrue(indices.zipWithNext().all { (a,b) -> b-a <= 13 })
    }

    @Test fun fiveDayTripUsesExtraCapacityAndCoversEveryDay() {
        val legs = (0..4).flatMap { day -> (0..14).map { index ->
            val time = start + day*86400000L + index*60000
            car.copy(id="$day-$index",startTimestampEpochMs=time,endTimestampEpochMs=time+59000,
                distanceMeters=1000.0,durationMillis=59000)
        } }
        val photos = legs.map { leg -> shot(leg.id,0.0).copy(matchedSegmentId=leg.id,
            timestampEpochMs=leg.startTimestampEpochMs+5000,assignedDayIso="2026-07-0${leg.id.first().digitToInt()+1}") }
        val result = PhotoStoryEngine.buildGlobalPhotoStoryMoments(emptyList(),legs,photos)
        val perDay = result.groupingBy { it.photo.assignedDayIso }.eachCount()
        assertEquals(56,result.size)
        assertEquals(5,perDay.size)
        assertTrue(perDay.values.all { it in 11..12 })
    }

    @Test fun semanticRepetitionLosesToADifferentSceneWithoutDeletingOriginals() {
        val stop = Visit("view", location=at(.5),startTimestampEpochMs=start,endTimestampEpochMs=start+14400000)
        val features = PhotoVisualFeatures(123,800f,.95f,listOf(1f),"scenery",listOf("sky","mountain"))
        val items = (0..3).map { idx ->
            shot("p$idx",idx*.2).copy(matchedSegmentId=null,matchedVisitId=stop.id,
                visualFeatures=features.copy(hash=listOf(0L,-1L,0x33333333L,0x55555555L)[idx]))
        }.toMutableList()
        items[3]=items[3].copy(visualFeatures=items[3].visualFeatures!!.copy(category="food",labels=listOf("meal")))
        val result=PhotoStoryEngine.buildGlobalPhotoStoryMoments(listOf(stop),emptyList(),items,StoryDurationProfile.SHORT)
        assertEquals(listOf("p0","p3"),result.map { it.mediaId })
        assertEquals(4,items.size)
    }

    @Test fun exactGpsAndTimedFixesControlMarkerDuringEveryPhotoHold() {
        val leg = car.copy(rawPoints=listOf(LocationPoint("a",start,at(0.0)),
            LocationPoint("b",start+3600000,at(.22)),LocationPoint("c",start+7200000,at(1.0))))
        val photos = listOf(shot("start", .1, .05), shot("middle",.5), shot("end",.8,.92))
        assertEquals(.22,picks(listOf(photos[1]),leg).single().routeFraction!!,.0001)
        val story = TravelStoryTimeline.build(TravelMapRenderModel(emptyList(),listOf(leg),photos))
        assertEquals(3,story.photoMoments.size)
        assertEquals(.05,story.photoMoments.first().routeFraction!!,.0001)
        assertEquals(.92,story.photoMoments.last().routeFraction!!,.0001)
        for (moment in story.photoMoments) {
            for (delta in listOf(-.5f,0f,.5f)) {
                val state = story.evaluateAtStoryTime(moment.scheduledStoryTimeSeconds+delta)
                assertEquals(moment.mediaId,state.activePhoto?.id)
                assertEquals(moment.routeFraction!!,state.routeFraction!!,.0001)
            }
        }
        val plain = TravelStoryTimeline.build(TravelMapRenderModel(emptyList(),listOf(leg),emptyList()))
        assertEquals(plain.totalStoryDurationSeconds+5.4f,story.totalStoryDurationSeconds,.001f)
    }

    @Test fun returnLegAndInternationalDateLinePreserveDirection() {
        val back = car.copy(endPoint=at(0.0), simplifiedPoints=listOf(at(0.0),at(1.0),at(0.0)))
        val both = picks(listOf(shot("out",.2,.5), shot("in",.8,.5)), back)
        assertEquals(listOf(.25,.75),both.map { it.routeFraction })
        val cross = car.copy(startPoint=at(179.0), endPoint=at(-179.0))
        assertEquals(.75,picks(listOf(shot("date",.2,-179.5)),cross).single().routeFraction!!,.00001)
        assertTrue(picks(listOf(shot("bad",.4,.8),shot("earlier",.6,.2))).all { "estimated" in it.reasons })
    }

    @Test fun manualChoicesSurviveEveryBudgetAndNoClipIsPlayedInAGap() {
        val pinned = (1..70).map { shot("star$it",it/80.0).copy(isRepresentative=true) }
        assertEquals(70,picks(pinned).size)
        val gap = car.copy(id="bridge_test",geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)
        assertTrue(picks(pinned.map { it.copy(matchedSegmentId=gap.id) },gap).isEmpty())
    }

    @Test fun duplicateBurstUsesPortraitSignalsAndProtectsManualSelection() {
        val f = PhotoVisualFeatures(32,550f,.9f,listOf(1f),"people")
        val a = shot("a",.3).copy(visualFeatures=f.copy(portraitBonus=PhotoVisualMath.portraitScore(.95f,.9f,.9f,3)))
        val b = shot("b",.301).copy(visualFeatures=f.copy(portraitBonus=PhotoVisualMath.portraitScore(.1f,.1f,.1f,1)))
        assertEquals("a",picks(listOf(a,b)).single().mediaId)
        assertEquals("b",picks(listOf(a,b.copy(isRepresentative=true))).single().mediaId)
        assertEquals(0,PhotoVisualMath.portraitScore(null,null,null,0))
    }

    @Test fun preferenceIsTripLocalAndLandmarkRequiresMatchingContent() {
        val stop = Visit("falls", location=GeoPoint(43.0962,-79.0377), startTimestampEpochMs=start+7200000,
            endTimestampEpochMs=start+7300000)
        val food = PhotoVisualFeatures(0,550f,.9f,listOf(1f),"food",listOf("dessert"))
        val scene = food.copy(hash=-1,category="scenery",labels=listOf("water"))
        val pinned = shot("myPick",.3).copy(visualFeatures=food,isRepresentative=true)
        val a = shot("a",1.0).copy(matchedSegmentId=null,matchedVisitId=stop.id,visualFeatures=scene)
        val b = a.copy(id="b",visualFeatures=food)
        // A short preceding leg gives this stop exactly one slot. Results are returned in
        // capture order, so looking at the first of two selected photos would not test ranking.
        fun first(input: List<MediaItem>) = PhotoStoryEngine.buildGlobalPhotoStoryMoments(
            listOf(stop),listOf(car.copy(distanceMeters=2000.0)),input).single { it.parentId==stop.id }
        val liked = first(listOf(a,b,pinned))
        assertEquals("b",liked.mediaId)
        assertTrue(liked.reasons.containsAll(listOf("experience","preference")))
        assertFalse(liked.reasons.any { it in setOf("landmark","setting","subject") })
        val landscape = first(listOf(a,b))
        assertEquals("a",landscape.mediaId)
        assertTrue("setting" in landscape.reasons)
    }

    @Test fun splitMovementRetainsPhotosInTheCorrectPart() {
        val parts = listOf(car.copy(id="road_part_0",endTimestampEpochMs=start+3000000),
            car.copy(id="road_part_1",startTimestampEpochMs=start+4000000))
        val moments = PhotoStoryEngine.buildGlobalPhotoStoryMoments(emptyList(),parts,listOf(shot("a",.1),shot("b",.8)))
        assertEquals(parts.map { it.id },moments.map { it.parentId })
    }

    @Test fun v1MigratesOnceAndGeometryChangeOnlyRecomputesSelection() = runBlocking {
        val photo = shot("saved",.4,.3).copy(isRepresentative=true)
        fun input(segment: MovementSegment) = Trip("trip","Old","2026-05-28","2026-05-28",110000.0,
            days=listOf(TripDay(1,"2026-05-28",items=listOf(TripDayItem.MovementItem(segment,listOf(photo))))),createdAtEpochMs=1)
        var calls = 0
        val store = TripMemoryStore(temp.root) { items,_,_ -> calls++; items }
        val before = store.prepare(input(car)).memorySnapshot!!
        temp.root.listFiles()!!.single().writeText(Json.encodeToString(before.copy(version=1,selections=emptyMap())))
        val migrated = store.prepare(input(car)).memorySnapshot!!
        assertEquals(2,migrated.version)
        assertTrue(migrated.selections.values.all { it.single().photo.isRepresentative })
        assertEquals(migrated,store.prepare(input(car)).memorySnapshot)
        val changed = store.prepare(input(car.copy(simplifiedPoints=listOf(at(0.0),at(.7),at(.3),at(1.0))))).memorySnapshot!!
        assertNotEquals(migrated.inputKey,changed.inputKey)
        assertEquals(2,calls)
    }
}
