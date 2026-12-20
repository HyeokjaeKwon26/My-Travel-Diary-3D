package com.traveler.feature.video

import com.traveler.core.media.PhotoStoryMoment
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.MediaItem
import kotlin.math.abs

/**
 * Choose the length of an automatic still before reserving its parent's timeline.
 * The user cut and clip samples keep their original clocks. The same plan is used
 * by scrubbing, playback and the final render, independently of encoder rate.
 */
internal object FilmRhythm {
    const val DISSOLVE=.30f
    const val JOIN=.08f
    private const val CENTER=DISSOLVE/2
    private const val MAX_CHANGE=.18f

    fun hold(photo:MediaItem, profile:StoryDurationProfile, base:Float): Float {
        if (photo.isVideo) return base
        return when(profile) {
            StoryDurationProfile.SHORT -> if(photo.isRepresentative) 2.10f else (base*.82f).coerceIn(1.50f,1.95f)
            StoryDurationProfile.STANDARD -> base
            StoryDurationProfile.FULL_STORY -> when {
                photo.isRepresentative -> 3.65f
                (photo.visualFeatures?.faceCount ?: 0)>=3 -> 3.45f
                photo.visualFeatures?.category=="people" -> 3.15f
                photo.visualFeatures?.category in listOf("places","scenery") -> 2.95f
                photo.matchedSegmentId!=null -> 2.30f
                else -> 2.50f
            }
        }
    }

    /** For road photos shift only the end of the hold. The car's distance and
     * all raw capture timestamps remain unchanged. Cue the midpoint of fade-out. */
    fun movement(moment: PhotoStoryMoment, start:Float, fixed: Map<String,Int>):Float {
        if(moment.photo.isVideo || moment.mediaId in fixed) return moment.durationStorySeconds
        val midpoint=start+moment.durationStorySeconds-CENTER
        val delta=MusicCues.near(midpoint)-midpoint
        val value=moment.durationStorySeconds+delta
        return if (value>=1.35f && abs(delta)<=MAX_CHANGE) value else moment.durationStorySeconds
    }

    /**
     * Align the visible halfway point of a dissolve, not the invisible trailing edge.
     * Move joins as a pair and preserve the short separator. Stretching only the
     * outgoing frame would open a gap and flash the map. Never shift a manual clip.
     */
    fun visit(moments:List<PhotoStoryMoment>,shift:Float,end:Float,fixed:Map<String,Int>):List<PhotoStoryMoment> {
        if(moments.isEmpty()) return moments
        val start=FloatArray(moments.size) { moments[it].displayStartStorySeconds }
        val stop=FloatArray(moments.size) { moments[it].displayEndStorySeconds }
        fun auto(m:PhotoStoryMoment)= !m.photo.isVideo && m.mediaId !in fixed
        fun valid(i:Int,duration:Float) = duration>=1.35f && abs(duration-moments[i].durationStorySeconds)<=MAX_CHANGE
        for(i in moments.indices) {
            val m=moments[i]
            if(!auto(m)) continue
            val next=moments.getOrNull(i+1)
            val joined=next!=null && !next.photo.isVideo && next.displayStartStorySeconds-stop[i] in 0f..JOIN
            if(joined) {
                if (!auto(checkNotNull(next))) continue
                val midpoint=shift+start[i+1]+CENTER
                val delta=MusicCues.near(midpoint)-midpoint
                if (delta!=0f && valid(i,stop[i]+delta-start[i]) && valid(i+1,stop[i+1]-(start[i+1]+delta))) {
                    stop[i]+=delta
                    start[i+1]+=delta
                }
            } else {
                val midpoint=shift+stop[i]-CENTER
                val delta=MusicCues.near(midpoint)-midpoint
                val limit=if(next==null) end else next.displayStartStorySeconds-(if(next.photo.isVideo) .025f else JOIN+.001f)
                if(delta!=0f && stop[i]+delta<=limit && valid(i,stop[i]+delta-start[i])) stop[i]+=delta
            }
        }
        return moments.mapIndexed { i,m ->
            if(start[i]==m.displayStartStorySeconds && stop[i]==m.displayEndStorySeconds) m
            else m.copy(displayStartStorySeconds=start[i],displayEndStorySeconds=stop[i],durationStorySeconds=stop[i]-start[i])
        }
    }
}
