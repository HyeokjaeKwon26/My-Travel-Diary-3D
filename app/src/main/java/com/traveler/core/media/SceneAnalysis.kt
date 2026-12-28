package com.traveler.core.media

/** An empty SDK result has different cache semantics from a confident negative. */
enum class SceneStatus { LEGACY, LABELLED, FILTERED, NO_OUTPUT, FAILED, PRESERVED }

internal data class SceneDecision(val labels: List<String>, val status: SceneStatus) {
    // ML Kit can successfully return zero labels on abstract images.
    // A normal pass may reuse this negative result. SDK failures are never complete.
    val complete get() = status != SceneStatus.FAILED
}

internal object SceneAnalysis {
    private val counts = LongArray(SceneStatus.entries.size)
    @Synchronized fun clear() = counts.fill(0)
    @Synchronized fun summary(): String {
        fun n(status: SceneStatus) = counts[status.ordinal]
        if (counts.sum()==0L) return ""
        return "장면 분석 · 이번 실행\n태그 있음 ${n(SceneStatus.LABELLED)} · 기준 미달 ${n(SceneStatus.FILTERED)}" +
            "\n빈 응답 ${n(SceneStatus.NO_OUTPUT)} · 오류 ${n(SceneStatus.FAILED)} · 기존 태그 보존 ${n(SceneStatus.PRESERVED)}"
    }
    @Synchronized fun decide(rawSize:Int?, labels:List<String>, prior:SavedPhotoFeatures?, verifiedImage:String?):SceneDecision {
        val result = when {
            rawSize==null -> SceneStatus.FAILED
            rawSize==0 -> SceneStatus.NO_OUTPUT
            labels.isEmpty() -> SceneStatus.FILTERED
            else -> SceneStatus.LABELLED
        }
        counts[result.ordinal]++
        if ((result==SceneStatus.FAILED || result==SceneStatus.NO_OUTPUT) &&
            !verifiedImage.isNullOrBlank() && prior?.imageKey==verifiedImage) {
            val old=prior.features
            if (old!=null && old.labelsComputed && old.labels.isNotEmpty() && !old.emptyFrame) {
                counts[SceneStatus.PRESERVED.ordinal]++
                return SceneDecision(old.labels,SceneStatus.PRESERVED)
            }
        }
        return SceneDecision(labels,result)
    }
}
