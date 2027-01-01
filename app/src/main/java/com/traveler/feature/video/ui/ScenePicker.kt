package com.traveler.feature.video.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.traveler.core.media.PhotoStoryMoment
import com.traveler.feature.map.Atlas
import com.traveler.feature.trip.BookImage
import com.traveler.feature.video.*

@Composable
internal fun ScenePicker(candidates: List<PhotoStoryMoment>, plan: FilmPlan, replace: String?,
                         close: () -> Unit, apply: (FilmEdit, String?) -> Unit) {
    BackHandler { close() }
    val original = remember(plan) { plan.selection }
    val initial = remember(original) { original.ids.toSet() }
    var selection by remember { mutableStateOf(initial) }
    var last by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    val places = remember(plan) { plan.model.visits.associate { it.id to it.displayPlaceName } }
    val available = remember(candidates, replace) {
        if (replace == null) candidates else candidates.filterNot { it.mediaId in initial }
    }
    val shown = remember(available, filter) {
        available.filter {
            when (filter) {
                1 -> it.parentType == "VISIT"
                2 -> it.parentType == "MOVEMENT"
                3 -> it.mediaId in initial
                else -> true
            }
        }
    }
    Column(Modifier.fillMaxSize().background(Atlas.paper).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(close) { Icon(Icons.Default.Close, "사진 선택 취소") }
            Text(if (replace == null) "사진 고르기" else "교체할 사진", Modifier.weight(1f),
                fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (replace == null) TextButton({ selection = if (selection.isEmpty()) initial else emptySet(); last = null }) {
                Text(if (selection.isEmpty()) "처음 선택" else "모두 해제")
            }
        }
        Text(if (replace == null) "경로에서 위치와 시간을 확인한 사진만 표시합니다. 촬영 순서대로 영상에 들어갑니다."
            else "새 사진은 원래 촬영한 시점에 나옵니다. 일기의 대표 사진은 바뀌지 않습니다.",
            fontSize = 13.sp, lineHeight = 19.sp, color = Atlas.secondary)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("전체", "방문지", "이동 중", "기존 선택").take(if (replace == null) 4 else 3)
                .forEachIndexed { i, name -> FilterChip(i == filter, { filter = i }, { Text(name) }) }
        }
        if (shown.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Text("이 조건에 맞는 사진이 없습니다.")
        } else LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(shown, key = { it.mediaId }) { moment ->
                val photo = moment.photo
                val checked = if (replace == null) photo.id in selection else last == photo.id
                val label = if (moment.parentType == "MOVEMENT") "이동 중" else places[moment.parentId] ?: "방문지"
                val shape = RoundedCornerShape(13.dp)
                Column(Modifier.clip(shape).clickable {
                    if (replace == null) selection = if (checked) selection - photo.id else selection + photo.id
                    last = if (checked) null else photo.id
                }.semantics { selected = checked; contentDescription = photo.fileName }.testTag("choice-" + photo.id)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
                        .border(if (checked) 3.dp else 0.dp, if (checked) Atlas.brass else Color.Transparent, shape)) {
                        BookImage(photo, Modifier.fillMaxSize(), true)
                        if (checked) Icon(Icons.Default.Check, null, Modifier.align(Alignment.TopEnd).padding(7.dp)
                            .background(Atlas.deep, CircleShape).size(25.dp).padding(4.dp), tint = Atlas.card)
                        if (photo.isVideo) Icon(Icons.Default.Videocam, "동영상", Modifier.align(Alignment.BottomStart)
                            .padding(6.dp).background(Atlas.deep, CircleShape).padding(4.dp), tint = Atlas.card)
                    }
                    Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                    photo.assignedDayIso?.let { Text(it, color = Atlas.secondary, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp)) }
                }
            }
        }
        Button({
            val next = if (replace == null) FilmEdit(candidates.map { it.mediaId }.filter { it in selection },
                original.holds.filterKeys { it in selection }) else original.replace(replace, last)
            apply(next, last)
        }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 48.dp).testTag("picker.apply"),
            enabled = if (replace == null) selection != initial else last != null) {
            Text(if (replace != null) "이 사진으로 교체" else if (selection.isEmpty()) "지도만 남기기" else "사진·영상 ${selection.size}개 사용")
        }
    }
}
