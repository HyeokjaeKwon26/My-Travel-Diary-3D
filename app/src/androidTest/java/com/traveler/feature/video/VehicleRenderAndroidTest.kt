package com.traveler.feature.video

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import java.time.Instant
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.threed.CanyonDemo
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

/** Use the same moving frames in both editions. Keep file I/O outside the timer. */
class VehicleRenderAndroidTest {
    /** Opt in on a disposable emulator only. Never seed the normal test suite. */
    @Test fun seedGuide() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("guide") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val start=Instant.parse("2026-09-12T14:00:00Z").toEpochMilli()
        val points=listOf(42.3601 to -71.0942,42.3552 to -71.0830,42.3530 to -71.0700,
            42.3528 to -71.0580,42.3565 to -71.0500,42.3625 to -71.0520,42.3670 to -71.0610,
            42.3660 to -71.0760,42.3601 to -71.0942).map { GeoPoint(it.first,it.second) }
        val distance=GeodesicUtils.pathDistanceMeters(points)
        val segment=MovementSegment("showcase-drive",start,start+3_600_000,points.first(),points.last(),
            simplifiedPoints=points,distanceMeters=distance,durationMillis=3_600_000,
            transport=TransportPrediction(TransportMode.CAR,1f,"Illustrative route"),
            startTimezoneId="America/New_York",endTimezoneId="America/New_York",
            geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)
        val home=Visit("showcase-home","Home · Cambridge",location=points.first(),
            startTimestampEpochMs=start-600_000,endTimestampEpochMs=start,timezoneId="America/New_York")
        val end=home.copy(id="showcase-return",placeName="케임브리지",isUserOverride=true,startTimestampEpochMs=start+3_600_000,endTimestampEpochMs=start+4_200_000)
        val trip=Trip("modern-showcase-boston","Boston Harbor Weekend","2026-09-12","2026-09-12",distance,
            days=listOf(TripDay(1,"2026-09-12","America/New_York",listOf(
                TripDayItem.VisitItem(home),TripDayItem.MovementItem(segment),TripDayItem.VisitItem(end)),totalDistanceMeters=distance)))
        val repository=TripRepositoryImpl(TravelerDatabase.getDatabase(context))
        runBlocking {
            if (InstrumentationRegistry.getArguments().getString("harbor") == "true") {
                // Synthetic waypoints for a repeatable public, offline ferry UI test.
                val water = listOf(GeoPoint(40.703,-74.016),GeoPoint(40.699,-74.021),
                    GeoPoint(40.694,-74.027),GeoPoint(40.689,-74.035),GeoPoint(40.6895,-74.043))
                val meters = GeodesicUtils.pathDistanceMeters(water)
                val crossing = segment.copy(id="test-crossing",startPoint=water.first(),endPoint=water.last(),
                    simplifiedPoints=water,distanceMeters=meters,transport=TransportPrediction(TransportMode.FERRY,1f,"QA"),
                    geometryProvenance=GeometryProvenance.OBSERVED)
                val finish = end.copy(id="test-finish",placeName="리버티섬",location=water.last())
                repository.saveTrip(Trip("showcase-harbor","New York Harbor","2026-09-12","2026-09-12",meters,
                    days=listOf(TripDay(1,"2026-09-12","America/New_York",listOf(
                        TripDayItem.MovementItem(crossing),TripDayItem.VisitItem(finish)),totalDistanceMeters=meters))))
                return@runBlocking
            }
            repository.saveTrip(trip)
            repository.saveTrip(CanyonDemo.trip().copy(id="modern-showcase-canyon",title="Canyon Road Trip"))
        }
    }

    @Test fun movingFrames() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val trip = CanyonDemo.trip()
        val items = trip.days.single().items
        val model = TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val plan = planFilm(trip, model, StoryDurationProfile.SHORT, null)
        val active = (0 until (plan.seconds * 30).toInt()).map { it / 30f }.filter {
            plan.timeline.evaluateAtStoryTime(it).currentSegment != null
        }
        check(active.size >= 48)
        val samples = List(48) { active[(it + 1) * active.size / 49] }
        val dir = File(ctx.getExternalFilesDir(null), "vehicle").apply { mkdirs() }
        val audit = InstrumentationRegistry.getArguments().getString("auditLabels") == "true"
        val pixels = if (audit) java.nio.ByteBuffer.allocate(768*432*4) else null
        val rows = mutableListOf("round,index,seconds,ms,rgba")
        FilmFrames.open(ctx, plan, JourneyTheme.ORIGINAL, true).use { film ->
            film.prepare(plan.seconds) {}
            samples.filterIndexed { i, _ -> i % 4 == 0 }.forEach { film.draw(it).recycle() }
            repeat(3) { round ->
                samples.forEachIndexed { index, time ->
                    val start = System.nanoTime()
                    val image = film.draw(time)
                    val elapsed = (System.nanoTime() - start) / 1e6
                    check(image.width == 768 && image.height == 432)
                    val hash = pixels?.let {
                        it.clear()
                        image.copyPixelsToBuffer(it)
                        java.util.zip.CRC32().apply { update(it.array()) }.value
                    }
                    rows += "$round,$index,$time,$elapsed,${hash ?: 0L}"
                    image.recycle()
                }
            }
            for (i in listOf(5, 16, 24, 32, 43)) {
                val shot = film.draw(samples[i])
                File(dir, "car-$i.png").outputStream().use {
                    check(shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                shot.recycle()
            }
        }
        File(dir, "frames.csv").writeText(rows.joinToString("\n"))
    }
}
