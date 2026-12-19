package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.story.TravelStoryTimeline
import org.junit.Test

class ScaleTest {
    @Test(timeout=45000) fun largeJourney() {
        val start=1700000000000L
        val a=GeoPoint(37.52,126.94)
        val b=GeoPoint(37.55,127.03)
        val legs = List(1200) { n ->
            MovementSegment("leg$n",start+n*900000L,start+n*900000L+600000,a,b,
                distanceMeters=7000.0,durationMillis=600000L,transport=TransportPrediction(TransportMode.CAR,1f,"test"))
        }
        val visits = legs.map { Visit(it.id+"v",location=b,startTimestampEpochMs=it.endTimestampEpochMs,
            endTimestampEpochMs=it.endTimestampEpochMs+250000) }
        val photos = legs.flatMapIndexed { index,leg -> List(10) { i ->
            MediaItem("$index-$i","content://fixture/$index-$i","p.jpg","image/jpeg",leg.startTimestampEpochMs+i*55000,
                TimestampConfidence.EXIF_EXACT,matchedSegmentId=leg.id,isRepresentative=i==0 && index%200==0)
        } }
        for (count in listOf(1000,5000,10000)) {
            val limited=photos.take(count)
            val begin=System.nanoTime()
            val cuts=PhotoStoryEngine.selectProfiles(visits.take(count/10),legs.take(count/10),limited,StoryDurationProfile.entries,emptyMap())
            val elapsed=(System.nanoTime()-begin)/1000000
            check(cuts.size==StoryDurationProfile.entries.size)
            for (cut in cuts.values) {
                val ids=cut.map { it.mediaId }.toSet()
                check(ids.size==cut.size && ids.containsAll(limited.filter { it.isRepresentative }.map { it.id }))
            }
            println("scale=$count ms=$elapsed picks="+cuts.values.map { it.size })
        }
        val t = System.nanoTime()
        val sorted=TravelStoryTimeline.resolveCrossTypeTemporalOverlaps(legs,visits)
        check(legs==sorted)
        val profiles=StoryDurationProfile.entries
        val combined=PhotoStoryEngine.selectProfiles(visits,legs,photos,profiles,emptyMap())
        println("12000 photos, 1200 legs, 1200 stops, 3 cuts ms="+(System.nanoTime()-t)/1000000)
        val pinned=photos.filter { it.isRepresentative }.map { it.id }
        for (profile in profiles) {
            val cut=combined.getValue(profile.name)
            check(cut.map { it.mediaId }.containsAll(pinned))
            check(cut==PhotoStoryEngine.buildGlobalPhotoStoryMoments(visits,legs,photos,profile))
        }
    }
}
