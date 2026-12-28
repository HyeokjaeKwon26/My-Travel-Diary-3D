package com.traveler.feature.video

import com.traveler.feature.map.renderer.TravelPlaybackState
import kotlin.math.min

/** Suggestions are plain FilmEdits, so preview, undo, job retries and backup all
 * retain exactly the same shot order and timing. Do not retime manual cuts. */
internal data class StoryBeat(val id:String,val chapter:String,val route:Boolean,
                             val star:Boolean,val portrait:Boolean,val clip:Boolean)
internal data class StoryDraft(val edit:FilmEdit,val chapters:Int,val timed:Int)
internal fun arrangeStory(original:FilmEdit, beats:List<StoryBeat>):StoryDraft {
    require(beats.map { it.id }==original.ids)
    val holds=original.holds.toMutableMap()
    var chapters=0
    for ((i,beat) in beats.withIndex()) {
        val arrival=beats.getOrNull(i-1)?.chapter!=beat.chapter
        if (arrival) chapters++
        if (beat.clip || beat.id in holds) continue
        holds[beat.id]=when {
            beat.star || i==beats.lastIndex -> 4
            beat.portrait || i==0 -> 3
            beat.route -> 2
            arrival -> 3
            else -> 2
        }
    }
    return StoryDraft(original.copy(holds=holds),chapters,holds.size-original.holds.size)
}

internal fun FilmPlan.storyDraft()=arrangeStory(selection,photos.map { moment ->
    val photo=moment.photo
    StoryBeat(moment.mediaId,moment.parentType+"/"+moment.parentId,moment.routeFraction!=null,
        photo.isRepresentative,(photo.visualFeatures?.faceCount ?: 0)>0,photo.isVideo)
})

/** Slightly wider establish and farewell shots. Distance, not wall time,
 * holds the camera steady when a photo pauses the journey. */
internal fun journeyFraming(state:TravelPlaybackState):Double {
    val length=state.totalTripDistanceMeters
    if (!length.isFinite() || length<=0 || !state.currentTraveledDistanceMeters.isFinite()) return 1.0
    val fraction=(state.currentTraveledDistanceMeters/length).coerceIn(0.0,1.0)
    return 1.0+.105*(1.0-CameraRail.ease(min(fraction,1-fraction)/.14))
}
