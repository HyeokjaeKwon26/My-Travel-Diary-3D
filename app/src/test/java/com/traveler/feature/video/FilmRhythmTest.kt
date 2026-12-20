package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.*
import kotlin.math.abs
import org.junit.Test

class FilmRhythmTest {
    private val start=GeoPoint(37.5,127.0)
    private val visit=Visit("city","Seoul",location=start,startTimestampEpochMs=1000,endTimestampEpochMs=60000)
    private fun film(profile: StoryDurationProfile, music: Boolean=false, holds:Map<String,Int> = emptyMap()): TravelStoryTimeline {
        val frames=List(8) { i ->
            val photo = MediaItem("p$i","content://sample/$i","$i.jpg","image/jpeg",1100L+i*10,
                matchedVisitId=visit.id,isRepresentative=i==2)
            PhotoStoryMoment(photo.id,photo,photo.timestampEpochMs,1100L+i*10,"VISIT",visit.id,start,null,
                "c$i",i,PhotoStoryEligibility.ELIGIBLE)
        }
        val m=TravelMapRenderModel(listOf(visit),emptyList(),frames.map { it.photo },
            photoSelections=mapOf(profile.name to frames),filmDurations=holds)
        return TravelStoryTimeline.build(m,profile,StoryTitleCard("Test",""),followMusic=music)
    }

    @Test fun automaticCutsChangeWithPurposeEvenForIdenticalSelections() {
        val short=film(StoryDurationProfile.SHORT)
        val normal=film(StoryDurationProfile.STANDARD)
        val full=film(StoryDurationProfile.FULL_STORY)
        check(short.totalStoryDurationSeconds<normal.totalStoryDurationSeconds)
        check(normal.totalStoryDurationSeconds<full.totalStoryDurationSeconds)
        for (i in 0..7) {
            check(short.photoMoments[i].durationStorySeconds<normal.photoMoments[i].durationStorySeconds)
            check(full.photoMoments[i].durationStorySeconds>normal.photoMoments[i].durationStorySeconds)
        }
    }

    @Test fun joinsLandOnMusicalOnsetsWithoutChangingManualTiming() {
        for (profile in StoryDurationProfile.entries) {
            val holds=mapOf("p3" to 1,"p4" to 6)
            val original=film(profile,false,holds)
            val adjusted=film(profile,true,holds)
            check(adjusted.photoMoments.size==8)
            var matched=0
            var improved=0
            val direction=FilmDirection(adjusted,null)
            adjusted.photoMoments.forEachIndexed { index,m ->
                val base=original.photoMoments[index]
                check(abs(m.durationStorySeconds-base.durationStorySeconds)<.181f)
                if(m.mediaId in holds) {
                    check(abs(m.durationStorySeconds-holds.getValue(m.mediaId))<.001f)
                    check(m.displayStartStorySeconds==base.displayStartStorySeconds)
                }
                check(m.displayStartStorySeconds>=m.parentEpisodeStoryStart-.001f)
                check(m.displayEndStorySeconds<=m.parentEpisodeStoryEnd+.001f)
                if(index>0) {
                    val prior=adjusted.photoMoments[index-1]
                    check(m.displayStartStorySeconds>=prior.displayEndStorySeconds)
                    if (m.displayStartStorySeconds-prior.displayEndStorySeconds<=.08f) {
                        val mid=m.displayStartStorySeconds+.15f
                        if(abs(MusicCues.near(mid)-mid)<.0001f && m.displayStartStorySeconds!=base.displayStartStorySeconds) {
                            val overlay=direction.shot(adjusted.evaluateAtStoryTime(mid),mid)
                            check(overlay.previousPhoto?.id==prior.mediaId && abs(overlay.crossfade-.5f)<.001f)
                            matched++
                            val before=base.displayStartStorySeconds+.15f
                            if(abs(MusicCues.near(before)-before)>.01f) improved++
                        }
                    }
                }
            }
            check(matched>=1 && improved>=1) { "$profile matched=$matched improved=$improved" }
        }
    }

    @Test fun everyPhotoNeedsActualDistinctExposureAcrossFrameRates() {
        for (rate in listOf(24,30,60)) for(profile in StoryDurationProfile.entries) {
            val story=film(profile,true,mapOf("p1" to 1,"p7" to 6))
            val direction=FilmDirection(story,null)
            val proof=FilmVerification.from(story,rate)
            val flashed=FilmVerification.from(story,rate)
            for (i in 0 until (rate*story.totalStoryDurationSeconds).toInt()) {
                val t=i.toFloat()/rate
                val shot=direction.shot(story.evaluateAtStoryTime(t),t)
                val id=shot.photo?.id ?: continue
                proof.presented(id,minOf(shot.media,shot.crossfade),true,t)
                val sameFrame=story.photoMoments.first { it.mediaId==id }.scheduledStoryTimeSeconds
                flashed.presented(id,1f,true,sameFrame)
            }
            proof.verify()
            check(runCatching{ flashed.verify() }.isFailure)
        }
    }

    @Test fun permutedVideoFramesAreAcceptedButDuplicateSlotsAndLongAudioHolesFail() {
        val ok=FilmSamples(30,150,true)
        (0 until 150).reversed().forEach { ok.video(it*1_000_000L/30) }
        for(i in 0 until 215) ok.sound(i*23_220L)
        ok.verify()
        check(runCatching {
            val bad=FilmSamples(30,150,false)
            for(i in 0 until 150) bad.video((if(i==72) 71 else i)*1_000_000L/30)
            bad.verify()
        }.isFailure)
        check(runCatching {
            val bad=FilmSamples(30,150,true)
            for(i in 0 until 150) bad.video(i*1_000_000L/30)
            for(i in 0 until 215) if (i !in 65..120) bad.sound(i*23_220L)
            bad.verify()
        }.isFailure)
    }
}
