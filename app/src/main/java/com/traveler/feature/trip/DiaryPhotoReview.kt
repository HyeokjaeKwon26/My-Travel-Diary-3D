package com.traveler.feature.trip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.media.allMedia
import com.traveler.core.model.*
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun MediaItem.locationEvidence(): String = when {
    isUserLocationOverride -> "직접 지정한 위치"
    locationConfidence == LocationConfidenceLevel.GPS_EXACT && location != null -> "촬영 파일의 GPS"
    locationConfidence == LocationConfidenceLevel.VISIT_INFERRED -> "머문 장소에서 추정"
    locationConfidence == LocationConfidenceLevel.TIMELINE_INTERPOLATED -> "촬영 시각과 이동 경로로 추정"
    locationConfidence == LocationConfidenceLevel.TIME_ONLY -> "촬영 시각만 확인"
    else -> "위치 정보 없음"
}

// Report one actionable issue per photo. A manual position takes precedence over inferred GPS.
internal fun MediaItem.reviewReason(): String? = when {
    dayAssignmentConfidence == DayAssignmentConfidence.AMBIGUOUS -> "시간대에 따라 여행 날짜가 달라져요."
    timestampEpochMs == null && assignedDayIso == null -> "촬영 시각과 날짜를 알 수 없어요."
    isUserLocationOverride -> null
    locationConfidence == LocationConfidenceLevel.GPS_EXACT && location != null ->
        if (matchedVisitId == null && matchedSegmentId == null) "GPS가 여정의 장소나 경로와 연결되지 않았어요." else null
    locationConfidence == LocationConfidenceLevel.VISIT_INFERRED -> "실제로 이 장소에서 찍었는지 확인해 주세요."
    locationConfidence == LocationConfidenceLevel.TIMELINE_INTERPOLATED -> "카메라 시각이 틀리면 위치가 달라질 수 있어요."
    else -> "사진을 찍은 장소를 확인해 주세요."
}

private data class ReviewRow(val media: MediaItem, val issue: String?, val evidence: List<String>)

private fun reviewRows(trip: Trip): List<ReviewRow> {
    val choices = mutableMapOf<String, MutableList<String>>()
    for (profile in StoryDurationProfile.entries) {
        val title = when (profile) {
            StoryDurationProfile.SHORT -> "하이라이트"
            StoryDurationProfile.STANDARD -> "기본"
            StoryDurationProfile.FULL_STORY -> "긴 이야기"
        }
        trip.memorySnapshot?.selections?.get(profile.name).orEmpty().forEach { moment ->
            val reason = moment.explanation().ifBlank { "추천 장면" }
            choices.getOrPut(moment.mediaId) { mutableListOf() }.add("$title · $reason")
        }
    }
    return trip.allMedia().asSequence().filterNot { it.isVideo }
        .sortedBy { it.timestampEpochMs ?: Long.MAX_VALUE }
        .map { ReviewRow(it, it.reviewReason(), choices[it.id].orEmpty()) }.toList()
}

@Composable internal fun DiaryPhotoReview(trip: Trip, open: (MediaItem) -> Unit) {
    var show by rememberSaveable(trip.id) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChangeHistory(trip.id)
        TextButton({ show = true }) { Text("사진 위치와 선정 근거") }
    }
    if (!show) return
    val rows by key(trip) {
        produceState<List<ReviewRow>?>(null) { value = withContext(Dispatchers.Default) { reviewRows(trip) } }
    }
    val issues = remember(rows) { rows.orEmpty().filter { it.issue != null } }
    var filter by rememberSaveable(trip.id) { mutableStateOf(true) }
    val flagged = filter && issues.isNotEmpty()
    AlertDialog(onDismissRequest = { show = false }, title = { Text("사진 위치와 선정 근거") },
        text = {
            Column {
                if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (rows.isNullOrEmpty()) Text("이 여행에 등록된 사진이 없습니다.")
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(flagged, { filter = true }, { Text("확인 필요 ${issues.size}") }, enabled = issues.isNotEmpty())
                        FilterChip(!flagged, { filter = false }, { Text("전체 ${rows.orEmpty().size}") })
                    }
                    Text("사진을 누르면 크게 볼 수 있어요. 영상별 자동 추천 이유를 표시합니다.",
                        style = MaterialTheme.typography.bodySmall)
                    key(flagged) {
                        LazyColumn(Modifier.heightIn(max = 460.dp)) {
                            items(if (flagged) issues else rows.orEmpty(), key = { it.media.id }) { row ->
                                val p = row.media
                                Row(Modifier.fillMaxWidth().clickable {
                                    show = false
                                    open(p)
                                }.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AsyncImage(p.contentUriString, p.fileName, Modifier.size(62.dp)
                                        .clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(p.assignedDayIso ?: "날짜 미확인", style = MaterialTheme.typography.labelMedium)
                                        Text(p.locationEvidence(), color = Atlas.pine, style = MaterialTheme.typography.titleSmall)
                                        row.issue?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                        if (p.isRepresentative) Text("대표 사진", style = MaterialTheme.typography.labelMedium)
                                        if (row.evidence.isEmpty()) Text(
                                            if (trip.memorySnapshot == null) "아직 선정 결과 없음" else "자동 추천 목록에 없음",
                                            style = MaterialTheme.typography.bodySmall)
                                        row.evidence.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({ show = false }) { Text("닫기") } })
}
