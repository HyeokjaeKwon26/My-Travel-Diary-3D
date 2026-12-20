package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.importtrip.PhotoJourney
import java.time.*
import org.junit.Test

class LocationWindowTest {
    private val p = GeoPoint(37.0,127.0)
    private val sample = MediaItem("one","","1.jpg","image/jpeg",10_000L,TimestampConfidence.EXIF_EXACT)
    private fun place(id:String, x:Double, start:Long=0, end:Long=20_000) =
        Visit(id,location=GeoPoint(37.0,127.0+x),startTimestampEpochMs=start,endTimestampEpochMs=end)
    @Test fun nestedIntervalsAndUncertainSources() {
        val outer=place("outer",0.0)
        val stops=listOf(outer)+List(30){ place("s$it",.05,it+1L,it+5L) }
        fun resolve(input:MediaItem, places:List<Visit> = stops) =
            PhotoLocationMatcher.matchPhotos(listOf(input),places,emptyList()).single()
        check(resolve(sample).matchedVisitId=="outer")
        check(resolve(sample.copy(captureEvidence=MediaCaptureEvidence.SCREENSHOT)).location==null)
        check(resolve(sample,stops+place("inside",.01)).matchedVisitId==null)
        val gps=sample.copy(location=p,locationConfidence=LocationConfidenceLevel.GPS_EXACT)
        check(resolve(gps,stops+place("second",.003)).matchedVisitId=="outer")
        val ambiguous=resolve(gps,stops+place("same",.00001))
        check(ambiguous.matchedVisitId==null && ambiguous.location==p)
        val manual=sample.copy(isUserLocationOverride=true,matchedVisitId="pinned")
        check(resolve(manual)==manual)
    }
    @Test fun dstRequiresEvidenceInPhotoImport() {
        val zone=ZoneId.of("America/New_York")
        val fall=LocalDateTime.of(2026,11,1,1,30)
        val spring=LocalDateTime.of(2026,3,8,2,30)
        check(PhotoJourney.captureInstant(spring,zone){null}==null)
        check(PhotoJourney.captureInstant(fall,zone){null}==null)
        for(offset in zone.rules.getValidOffsets(fall)){
            val i=fall.toInstant(offset)
            check(PhotoJourney.captureInstant(fall,zone){i.toEpochMilli()+100}==i)
        }
        check(PhotoJourney.captureInstant(fall,ZoneOffset.ofHours(-5)){error("unneeded")}==fall.toInstant(ZoneOffset.ofHours(-5)))
    }
    @Test fun intervalQueriesAgreeWithExhaustiveTruth() {
        val rand=kotlin.random.Random(4828)
        repeat(100){
            val starts=LongArray(200){rand.nextLong(2000)}.sortedArray()
            val ends=LongArray(200){starts[it]+rand.nextLong(500)}
            val idx=com.traveler.engine.TimeWindows(starts,ends)
            repeat(100){
                val l=rand.nextLong(2500)
                val r=l+rand.nextLong(30)
                check(idx.intersect(l,r).toList()==starts.indices.filter{starts[it]<=r && ends[it]>=l})
            }
        }
    }
}
