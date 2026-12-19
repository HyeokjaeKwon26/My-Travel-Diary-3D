package com.traveler.core.media

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import kotlin.system.measureNanoTime

/** Two invocations of the same test around an in-place APK upgrade. Uses its own fixture only. */
class JourneyUpgradeTest {
    @Test fun preserveDiaryAndBenchmark() = runBlocking {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("qaV5") == "isolated")
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val db = TravelerDatabase.getDatabase(c)
        val repo = TripRepositoryImpl(db)
        val stamp = 1780272000000L
        val day = "2026-06-01"
        val id = "qa-upgrade-v11-isolated"
        val file = File(c.filesDir,"$id.jpg")
        val a = GeoPoint(37.5,127.0)
        val b = GeoPoint(37.5,128.0)
        val leg = MovementSegment("qa-seg-11",stamp,stamp+3600000,a,b,
            simplifiedPoints=List(2400){ GeoPoint(37.5,127.0+it/2399.0) },
            distanceMeters=88000.0,durationMillis=3600000,
            transport=TransportPrediction(TransportMode.CAR,.9f,"test"),userOverrideMode=TransportMode.BUS,
            isUserOverride=true,startTimezoneId="UTC",endTimezoneId="UTC")
        fun shot(i:Int) = MediaItem("qa-pic-$i", Uri.fromFile(file).toString(), file.name,"image/jpeg",
            stamp+1000+i*4500L, TimestampConfidence.EXIF_EXACT,"UTC",GeoPoint(37.5,127.0+i/600.0),
            LocationConfidenceLevel.GPS_EXACT,assignedDayIso=day)
        val photos=List(600){ shot(it) }
        val before = repo.getTripById(id)
        if (before == null) {
            val bitmap = android.graphics.Bitmap.createBitmap(200,120,android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff182756.toInt())
            file.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,96,it)) }
            bitmap.recycle()
            val manual = shot(1).copy(isRepresentative=true,isUserLocationOverride=true,matchedSegmentId=leg.id)
            val trip = Trip(id,"직접 지은 여행 제목",day,day,leg.distanceMeters,
                days=listOf(TripDay(1,day,"UTC",listOf(TripDayItem.MovementItem(leg,listOf(manual))))),totalMediaCount=1)
            repo.saveTrip(trip)
            repo.editBook(id) { BookEdits("Test",manual.id,mapOf(day to ChapterEdit("제목","보존할 문장",listOf(manual.id)))) }
            TripMediaFiles.keep(c,trip)
        }
        val trip=checkNotNull(repo.getTripById(id))
        check(trip.title=="직접 지은 여행 제목" && trip.bookEdits.chapters[day]?.note=="보존할 문장")
        val item = trip.allMedia().single()
        check(item.isRepresentative && item.isUserLocationOverride && item.matchedSegmentId==leg.id)
        check(trip.memoryRenderModel().segments.single().effectiveMode==TransportMode.BUS)
        val resolved=TripMediaFiles.resolveMedia(c,id,item)
        check(resolved.contentUriString!=item.contentUriString)
        TripMediaFiles.openSource(c,resolved)!!.use { check(it.readBytes().contentEquals(file.readBytes())) }
        val times=List(6) {
            measureNanoTime {
                val result=PhotoLocationMatcher.matchPhotos(photos,emptyList(),listOf(leg))
                check(result.all { it.matchedSegmentId==leg.id })
            } / 1e6
        }
        File(c.cacheDir,"journey-check.txt").writeText("existing=${before!=null} version=${db.openHelper.readableDatabase.version} times=$times")
        Unit
    }
}
