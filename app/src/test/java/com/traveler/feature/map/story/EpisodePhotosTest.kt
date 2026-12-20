package com.traveler.feature.map.story

import com.traveler.core.media.PhotoStoryEligibility
import com.traveler.core.media.PhotoStoryMoment
import com.traveler.core.model.MediaItem
import kotlin.math.abs
import org.junit.Test

class EpisodePhotosTest {
    @Test fun randomSeeksMatchFullScanIncludingPausesGapsAndExactCuts() {
        val random = kotlin.random.Random(2201)
        var head = 0f
        val moments = List(500) { i ->
            val start = head + random.nextFloat() * 2f
            val duration = .1f + random.nextFloat() * 3f
            val end = start + duration
            val pause = if (i % 5 == 1) .15f else 0f
            head = end + pause
            val photo = MediaItem("m$i","content://sample/$i","$i.jpg","image/jpeg",10L+i)
            PhotoStoryMoment(photo.id,photo,10L+i,10L+i,"MOVEMENT","route",com.traveler.core.common.geo.GeoPoint(37.0,126.0),null,
                "c$i",i,PhotoStoryEligibility.ELIGIBLE, displayStartStorySeconds=start, displayEndStorySeconds=end,
                durationStorySeconds=duration, pauseAfterSeconds=pause)
        }
        val track = EpisodePhotos(moments)
        val probes = moments.flatMap { listOf(it.displayStartStorySeconds, it.displayEndStorySeconds) } +
            List(3000) { random.nextFloat() * (head + 10f) - 5f }
        for (at in probes.shuffled(random)) {
            val index = track.atOrBefore(at)
            check(index == moments.indexOfLast { it.displayStartStorySeconds <= at })
            val held = moments.sumOf { (at.toDouble()-it.displayStartStorySeconds)
                .coerceIn(0.0,(it.durationStorySeconds+it.pauseAfterSeconds).toDouble()) }
            check(abs(track.elapsed(at,index)-held)<.0003)
        }
    }
}
