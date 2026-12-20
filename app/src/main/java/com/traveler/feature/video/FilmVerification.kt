package com.traveler.feature.video

import com.traveler.core.media.TripMediaFiles
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Serializable inputs only, no photos or private names in the persisted job options. */
internal fun FilmPlan.signature(): String = TripMediaFiles.hash(buildString {
    appendLine(Json.encodeToString(model.visits))
    appendLine(Json.encodeToString(model.segments))
    appendLine(timeline.titleCard)
    appendLine(timeline.endCard)
    for (m in photos) {
        appendLine(Json.encodeToString(m.photo.copy(visualFeatures=null)))
        appendLine(m.displayStartStorySeconds)
        appendLine(m.displayEndStorySeconds)
    }
})

/** Quantize compositor timestamps at the chosen encoder rate. Credit a frame once,
 * only while the intended shot is present at readable opacity. An isolated flash
 * or replaying the same frame cannot satisfy a full photo hold. */
internal class FilmVerification(private val expected:Map<String,String>,
                                private val fps:Int=0, timeline:TravelStoryTimeline?=null) {
    private val ledger = com.traveler.engine.SceneLedger(expected.keys)
    private val visibleFrames=java.util.BitSet()
    private val windows=timeline?.photoMoments.orEmpty()

    fun presented(id:String,visible:Float,decoded:Boolean,seconds:Float?=null) {
        check(ledger.presented(id,visible,decoded)) {
            "사진을 읽을 수 없습니다 · ${expected[id]}. 원본을 다시 연결하거나 장면을 바꿔 주세요."
        }
        if (fps==0 || seconds==null || !decoded || visible<.70f || !visible.isFinite()) return
        val frame=kotlin.math.round(seconds*fps).toInt()
        require(seconds.isFinite() && seconds in 0f..3601f)
        if (timelinePhotoAt(seconds)==id) visibleFrames.set(frame)
    }

    private fun timelinePhotoAt(t:Float):String? {
        var low=0
        var high=windows.size
        while(low<high) {
            val mid=(low+high) ushr 1
            if (windows[mid].displayStartStorySeconds<=t) low=mid+1 else high=mid
        }
        val shot=windows.getOrNull(low-1) ?: return null
        return shot.mediaId.takeIf { t<shot.displayEndStorySeconds }
    }

    fun verify() {
        val missing=ledger.missing()
        check(missing.isEmpty()) { "영상에 담지 못한 사진 ${missing.size}개 · ${expected[missing.first()]}. 장면 편집에서 확인해 주세요." }
        if(fps==0) return
        for (w in windows) {
            val start=kotlin.math.round(w.displayStartStorySeconds*fps).toInt().coerceAtLeast(0)
            val end=kotlin.math.round(w.displayEndStorySeconds*fps).toInt()
            // Reserve 0.3 s for each fade plus one sample of rounding. Very short
            // clips are still checked by the decode ledger above.
            val minimum=((w.durationStorySeconds-.60f)*fps).toInt()-1
            if(minimum<=0) continue
            check(end>start && visibleFrames.get(start,end).cardinality()>=minimum) {
                "사진이 너무 짧게 표시됩니다 · ${expected[w.mediaId]}. 장면 길이를 확인해 주세요."
            }
        }
    }
    companion object {
        fun from(timeline:TravelStoryTimeline,fps:Int=0) =
            FilmVerification(timeline.photoMoments.associate { it.mediaId to it.photo.fileName },fps,timeline)
    }
}
