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
import androidx.compose.ui.platform.LocalContext
import com.traveler.core.media.MediaLibraryEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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

internal fun MediaItem.canMoveTogether() = !isUserLocationOverride && !isRepresentative && !isVideo &&
    dayAssignmentProvenance != "USER_SELECTED" && dayAssignmentProvenance != "USER_DATE" && ":added:" !in id

internal data class PhotoDestination(val day: String, val id: String, val label: String)
internal fun Trip.destinations() = days.flatMap { day ->
    day.items.mapNotNull { item ->
        val v = when (item) {
            is TripDayItem.VisitItem -> item.visit
            is TripDayItem.ContextualPhotosItem -> item.parentVisit
            else -> null
        } ?: return@mapNotNull null
        val name = if (v.hasAutomaticPlaceLabel) "머문 곳" else v.displayPlaceName ?: v.placeAddress?.takeIf { it.isNotBlank() }
            ?: java.lang.String.format(java.util.Locale.ROOT, "%.4f, %.4f", v.location.latitude, v.location.longitude)
        PhotoDestination(day.dateIso, v.id, name)
    }
}.distinctBy { it.day to it.id }

@Composable internal fun DiaryPhotoReview(trip: Trip, reload: () -> Unit = {}, open: (MediaItem) -> Unit) {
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
    val targets = remember(trip) { trip.destinations() }
    var editing by remember(trip.id) { mutableStateOf(false) }
    var selected by remember(trip.id) { mutableStateOf(emptySet<String>()) }
    var choosing by remember(trip.id) { mutableStateOf(false) }
    var destination by remember(trip.id) { mutableStateOf<PhotoDestination?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun toggle(p: MediaItem) {
        if (p.canMoveTogether()) selected = when {
            p.id in selected -> selected - p.id
            selected.size < 500 -> selected + p.id
            else -> selected
        }
    }
    if (choosing) {
        val dest = destination
        // Each screen owns its dismissal. Ignore a second callback from the previous
        // window so that backing out of confirmation never skips the visit picker.
        key(dest) {
            val stepBack: () -> Unit = {
                if (!busy && choosing && destination == dest) {
                    failure = null
                    if (dest != null) destination = null else choosing = false
                }
            }
            AlertDialog(onDismissRequest = stepBack,
                title = { Text(if (dest == null) "사진 ${selected.size}장을 옮길 방문지" else "변경 내용 확인") },
                text = {
                    if (dest == null) LazyColumn(Modifier.heightIn(max = 430.dp)) {
                        items(targets) { target ->
                            Column(Modifier.fillMaxWidth().clickable { destination = target }.padding(vertical = 10.dp)) {
                                Text(target.day, style = MaterialTheme.typography.labelMedium)
                                Text(target.label, color = Atlas.pine)
                            }
                            HorizontalDivider()
                        }
                    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${dest.day} · ${dest.label}", style = MaterialTheme.typography.titleMedium)
                        Text("${selected.size}장의 일기 날짜와 방문지가 바뀝니다. 원본 파일과 촬영 GPS는 그대로 유지됩니다.")
                        LazyColumn(Modifier.heightIn(max = 160.dp)) {
                            items(rows.orEmpty().filter { it.media.id in selected }) { entry ->
                                Text("${entry.media.assignedDayIso ?: "미분류"} · ${entry.media.fileName}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }, confirmButton = {
                    if (dest != null) Button(enabled = !busy, onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch {
                            try {
                                MediaLibraryEditor.placeMany(context, trip.id, selected, dest.day, dest.id)
                                show = false
                                reload()
                            } catch (ex: CancellationException) { throw ex }
                            catch (ex: Exception) { failure = ex.message ?: "저장하지 못했습니다." }
                            finally { busy = false }
                        }
                    }) { Text("${selected.size}장 옮기기") }
                }, dismissButton = {
                    TextButton(enabled = !busy, onClick = stepBack) {
                        Text(if (dest == null) "사진 선택으로" else "방문지 다시 선택")
                    }
                })
        }
        return
    }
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
                    if (targets.isNotEmpty()) TextButton(onClick = { editing = !editing; selected = emptySet() }) {
                        Text(if (editing) "선택 취소" else "여러 장의 날짜·방문지 수정")
                    }
                    Text(if (editing) "최대 500장 · 대표 사진과 직접 수정한 사진은 보호됩니다."
                        else "사진을 누르면 크게 볼 수 있어요. 영상별 자동 추천 이유를 표시합니다.",
                        style = MaterialTheme.typography.bodySmall)
                    key(flagged) {
                        LazyColumn(Modifier.heightIn(max = 460.dp)) {
                            items(if (flagged) issues else rows.orEmpty(), key = { it.media.id }) { row ->
                                val p = row.media
                                Row(Modifier.fillMaxWidth().clickable(enabled = !editing || p.canMoveTogether()) {
                                    if (editing) toggle(p) else { show = false; open(p) }
                                }.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (editing) Checkbox(p.id in selected, onCheckedChange = { toggle(p) },
                                        enabled = p.canMoveTogether() && (selected.size < 500 || p.id in selected))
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
        }, confirmButton = {
            if (editing) Button(onClick = { choosing = true }, enabled = selected.isNotEmpty()) {
                Text("${selected.size}장 · 방문지 선택")
            } else TextButton({ show = false }) { Text("닫기") }
        })
}
