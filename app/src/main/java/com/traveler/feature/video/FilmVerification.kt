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

/** Only acknowledge a frame after its image was drawn with nonzero opacity. */
internal class FilmVerification(private val expected: Map<String,String>) {
    private val ledger = com.traveler.engine.SceneLedger(expected.keys)
    fun presented(id: String, visible: Float, decoded: Boolean) {
        check(ledger.presented(id, visible, decoded)) { "사진을 읽을 수 없습니다 · ${expected[id]}. 원본을 다시 연결하거나 장면을 바꿔 주세요." }
    }
    fun verify() {
        val missing = ledger.missing()
        check(missing.isEmpty()) { "영상에 담지 못한 사진 ${missing.size}개 · ${expected[missing.first()]}. 장면 편집에서 확인해 주세요." }
    }
    companion object {
        fun from(timeline:TravelStoryTimeline) =
            FilmVerification(timeline.photoMoments.associate { it.mediaId to it.photo.fileName })
    }
}
