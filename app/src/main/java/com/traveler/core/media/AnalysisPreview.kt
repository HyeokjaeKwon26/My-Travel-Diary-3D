package com.traveler.core.media

import android.content.Context
import android.net.Uri
import com.traveler.core.database.TravelerDatabase
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*

internal data class AnalysisPreview(val photos:Int, val valid:Int, val sightOnly:Int,
    val unknown:Int, val regions:List<RegionModel>, val ranked:Boolean) {
    val downloadMb get() = regions.sumOf { it.size } / 1_000_000
}

/** Read metadata only. A provider without a stable generation is not a confirmed hit. */
internal suspend fun previewAnalysis(c:Context,id:String,precision:Boolean):AnalysisPreview = withContext(Dispatchers.IO) {
    val trip=checkNotNull(TripRepositoryImpl(TravelerDatabase.getDatabase(c)).getTripById(id))
    val photos=trip.allMedia().filterNot { it.isVideo }
    val plan=trip.landmarkPlan()
    val prior=tripMemoryStore(c,id).snapshot(id)
    val versions=mutableMapOf<String,String>()
    val probe=PhotoVisualAnalyzer(c)
    var valid=0
    var partial=0
    for(item in photos) {
        ensureActive()
        val saved=prior?.photos?.get(item.id) ?: continue
        val value=saved.features ?: continue
        val actual=TripMediaFiles.resolveMedia(c,id,item)
        val stamp=probe.generation(Uri.parse(actual.contentUriString),versions) ?: continue
        if(saved.imageKey!=TripMediaFiles.hash("input9|$stamp")) continue
        val region=plan[item.id]
        val strict=precision || item.isRepresentative
        if(!PhotoTriage.reusable(value,value.subjectModel,strict)) continue
        val inferenceKey=sightKey(region,item)
        if(saved.inferenceKey==inferenceKey) valid++
        else if(region!=null && !value.emptyFrame) partial++
    }
    AnalysisPreview(photos.size,valid,partial,photos.size-valid-partial,
        plan.values.distinct().filterNot { it.installed(c) },
        photos.isNotEmpty() && photos.all { TripMemoryStore.canRank(prior?.photos?.get(it.id),it) })
}

internal fun sightKey(region: RegionModel?, item:com.traveler.core.model.MediaItem):String {
    val point=item.location
    return "${region?.sha}:"+TripMediaFiles.hash("sight12b|${point?.latitude}|${point?.longitude}|${item.locationConfidence}")
}
