package com.traveler.feature.video

import com.traveler.core.media.PhotoStoryMoment

internal data class PacingSuggestion(val name:String, val edit:FilmEdit, val changed:Int)

/** Materialize suggested timing as normal, undoable film edits. Never override explicit durations. */
internal fun FilmPlan.pacing(): PacingSuggestion? {
    val stills = photos.filterNot { it.photo.isVideo }
    if (stills.isEmpty()) return null
    val road = stills.count { it.parentType=="MOVEMENT" } * 2 >= stills.size
    val portraits = stills.count { it.photo.visualFeatures?.category=="people" } * 3 >= stills.size
    val panorama = stills.count { it.photo.visualFeatures?.category in setOf("places","scenery") } * 2 >= stills.size
    val name = when {
        portraits -> "함께한 사람들"
        road -> "로드 무비"
        panorama -> "풍경 산책"
        else -> "하루의 기록"
    }
    val cut = selection
    val holds = cut.holds.toMutableMap()
    var previous: PhotoStoryMoment? = null
    for ((index,shot) in stills.withIndex()) {
        val last = previous
        previous = shot
        if (shot.mediaId in holds || shot.photo.isRepresentative) continue
        val info = shot.photo.visualFeatures
        val hold = when {
            index==stills.lastIndex -> 4
            info?.subjectCandidate!=null || (info?.faceCount ?: 0)>=3 -> 4
            info?.category=="people" -> if (portraits) 4 else 3
            index==0 || last?.photo?.assignedDayIso!=shot.photo.assignedDayIso -> 3
            road && shot.parentType=="MOVEMENT" -> 2
            info?.category=="scenery" -> if (panorama) 4 else 3
            last?.parentId!=shot.parentId -> 3
            else -> 2
        }
        if (kotlin.math.abs(shot.durationStorySeconds-hold)>.05f) holds[shot.mediaId]=hold
    }
    if (holds.size==cut.holds.size) return null
    return PacingSuggestion(name,cut.copy(holds=holds),holds.size-cut.holds.size)
}
