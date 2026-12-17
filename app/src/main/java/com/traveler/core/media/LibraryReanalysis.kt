package com.traveler.core.media

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import java.io.File

/** A region is an inference hint, never an edit to EXIF or a visit assignment. */
internal fun Trip.landmarkPlan(): Map<String, RegionModel> {
    val result = mutableMapOf<String, RegionModel>()
    fun region(p: GeoPoint?) = p?.let { RegionModel.suggested(it) }
    fun assign(items: List<MediaItem>, fallback: RegionModel?) {
        for (photo in items) {
            if (photo.isVideo) continue
            val model = region(photo.location) ?: fallback ?: continue
            result[photo.id] = model
        }
    }
    fun segmentHint(leg: MovementSegment?): RegionModel? {
        if (leg == null || leg.isRecordingGap) return null
        return region(leg.startPoint)?.takeIf { it == region(leg.endPoint) }
    }
    for (day in days) {
        val dayRegions = mutableSetOf<RegionModel>()
        fun include(leg: MovementSegment?) {
            if (leg != null && !leg.isRecordingGap) {
                dayRegions += RegionModel.suggested(leg.startPoint)
                dayRegions += RegionModel.suggested(leg.endPoint)
            }
        }
        for (item in day.items) when (item) {
            is TripDayItem.VisitItem -> {
                val stop = RegionModel.suggested(item.visit.location)
                dayRegions += stop
                assign(item.photos, stop)
            }
            is TripDayItem.MovementItem -> {
                include(item.segment)
                assign(item.photos, segmentHint(item.segment))
            }
            is TripDayItem.ContextualPhotosItem -> {
                val stop = region(item.parentVisit?.location)
                if (stop != null) dayRegions += stop
                include(item.parentSegment)
                assign(item.photos, stop ?: segmentHint(item.parentSegment))
            }
            is TripDayItem.UnassignedPhotosItem -> Unit
        }
        val loose = day.items.filterIsInstance<TripDayItem.UnassignedPhotosItem>().flatMap { it.photos } + day.unassignedPhotos
        assign(loose, dayRegions.singleOrNull())
    }
    assign(uncertainDateMedia, null)
    return result
}

@Serializable
data class AnalysisTotals(val photos: Int = 0, val skipped: Int = 0, val landmarks: Int = 0) {
    operator fun plus(other: AnalysisTotals) = AnalysisTotals(
        photos + other.photos, skipped + other.skipped, landmarks + other.landmarks)
}

internal class LibraryReanalysis(
    private val load: suspend (String) -> Trip?,
    private val ensureModel: suspend (RegionModel, (Float) -> Unit) -> Unit,
    private val refresh: suspend (Trip, Map<String, RegionModel>, (Int, Int) -> Unit) -> AnalysisTotals,
) {
    // Only one full trip and one classifier are needed at a time. A failed region does not
    // prevent unrelated trips from completing or trigger another request per photograph.
    suspend fun run(ids: List<String>, completed: List<String>, initial: AnalysisTotals,
                    progress: (Float, String) -> Unit, checkpoint: (String, AnalysisTotals) -> Unit): String {
        val pending = ids.distinct() - completed.toSet()
        val ready = mutableSetOf<RegionModel>()
        val failed = mutableSetOf<RegionModel>()
        val total = pending.size + completed.size
        var totals = initial
        var errors = 0
        var unreadable = 0
        for ((index, id) in pending.withIndex()) {
            currentCoroutineContext().ensureActive()
            val position = completed.size + index
            fun report(part: Float, message: String) =
                progress((position + part.coerceIn(0f, .999f)) / total, "${position+1}/$total · $message")
            report(0f, "사진과 필요한 모델 확인 중")
            val outcome = try {
                val trip = load(id)
                if (trip == null || trip.allMedia().none { !it.isVideo }) {
                    AnalysisTotals(skipped = 1)
                } else {
                    val plan = trip.landmarkPlan()
                    val needed = plan.values.distinct().filterNot { it in ready }
                    for ((i, model) in needed.withIndex()) {
                        if (model in failed) continue
                        currentCoroutineContext().ensureActive()
                        report(.35f * i / needed.size, "${model.title} 모델 확인 중")
                        try {
                            ensureModel(model) { fraction ->
                                report(.35f * (i + fraction) / needed.size, "${model.title} 모델 받는 중 · ${(fraction*100).toInt()}%")
                            }
                            ready += model
                        } catch (e: CancellationException) { throw e }
                          catch (_: Exception) { failed += model }
                    }
                    if (needed.any { it in failed }) {
                        errors++
                        continue
                    }
                    currentCoroutineContext().ensureActive()
                    val from = if (needed.isEmpty()) 0f else .35f
                    refresh(trip, plan) { n, count ->
                        report(from + (1f - from) * n / count.coerceAtLeast(1), "사진 분석 · $n/$count")
                    }
                }
            } catch (e: CancellationException) { throw e }
              catch (e: PhotoReadFailure) { unreadable += e.count; errors++; continue }
              catch (_: Exception) { errors++; continue }
            // Checkpoint after the atomic snapshot replacement, including no-photo trips.
            totals += outcome
            checkpoint(id, totals)
        }
        val summary = "여행 ${total-errors-totals.skipped}개 · 사진 ${totals.photos}장 · 명소 후보 ${totals.landmarks}장" +
            if (totals.skipped > 0) " · 제외 ${totals.skipped}개" else ""
        if (errors > 0) error(buildString {
            append("여행 ${errors}개 재시도 필요")
            if (failed.isNotEmpty()) append(" · ${failed.joinToString { it.title }} 모델 받기 실패. 연결과 저장 공간을 확인하세요.")
            if (unreadable > 0) append(" · 사진 ${unreadable}장 분석 불가. 원본과 접근 권한을 확인하세요.")
            append("\n$summary")
        })
        return "완료 · $summary"
    }
}

internal class PhotoReadFailure(val count: Int) : Exception()

internal fun libraryReanalysis(context: Context, read: suspend (String) -> Trip?) = LibraryReanalysis(
    load = { id -> if (id in TripTrash.ids(context)) null else read(id) },
    ensureModel = { model, progress -> model.install(context, progress) },
    refresh = { trip, plan, report ->
        var misses = 0
        var candidates = 0
        val store = TripMemoryStore(File(context.filesDir, "trip_memories"), { PhotoTaste.read(context) }) { items, _, _ ->
            val photos = items.filterNot { it.isVideo }.map { TripMediaFiles.resolveMedia(context, trip.id, it).copy(visualFeatures = null) }
            val results = PhotoVisualAnalyzer(context, useCache = false).analyzePlanned(photos, plan, report)
            misses = results.count { it.visualFeatures == null }
            candidates = results.count { it.visualFeatures?.subjectCandidate != null }
            if (misses == photos.size) throw PhotoReadFailure(misses)
            results
        }
        store.prepare(trip, refresh = true)
        // Good photos have been saved. Missing files keep their last available features.
        if (misses != 0) throw PhotoReadFailure(misses)
        AnalysisTotals(photos = trip.allMedia().count { !it.isVideo }, landmarks = candidates)
    }
)
