package com.traveler.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.traveler.core.media.PhotoStoryMoment
import com.traveler.core.media.memoryRenderModel
import androidx.compose.foundation.lazy.LazyRow
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import com.traveler.feature.map.Atlas
import kotlin.math.roundToInt

internal fun PhotoStoryMoment.explanation() = reasons.mapNotNull {
    when (it) {
        "manual" -> "직접 지정한 대표 사진"
        "gps" -> "촬영 위치 기준"
        "estimated" -> "촬영 시각으로 위치 추정"
        "landmark" -> "명소 근처"
        "sightHint" -> "촬영 위치와 장면으로 명소 추정"
        "subject" -> "사진 인식 결과와 주변 명소가 일치"
        "setting" -> "사진 속 특징과 주변 명소 유형이 일치"
        "view" -> "장소를 보여주는 풍경"
        "people" -> "인물이 담긴 장면"
        "experience" -> "그날의 음식과 활동"
        "detail" -> "일상의 기록"
        "taste" -> "내 서재에서 선호하는 주제"
        "newSubject" -> "같은 장소에서 발견한 다른 주제"
        "laterMoment" -> "시간이 지난 뒤 달라진 장면"
        "preference" -> "직접 고른 사진과 비슷한 주제"
        "portrait" -> "인물 표정"
        "variety" -> "새로운 주제"
        "quality" -> "선명도와 구도"
        "visit" -> "방문지 대표 장면"
        else -> null
    }
}.joinToString(" · ")

@Composable
internal fun PhotoCurationPanel(trip: Trip, open: (MediaItem) -> Unit) {
    val selections = trip.memorySnapshot?.selections ?: return
    val standard = selections[StoryDurationProfile.STANDARD.name].orEmpty()
    if (standard.isEmpty() && trip.totalMediaCount==0) return
    var show by rememberSaveable(trip.id) { mutableStateOf(false) }
    var profile by rememberSaveable(trip.id) { mutableStateOf(StoryDurationProfile.STANDARD) }
    val moving = standard.count { it.routeFraction != null }
    Surface(onClick = { show = true }, color = Atlas.tint, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("AI 사진 큐레이션", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Atlas.deep)
                Text("기본 영상  ·  방문지 ${standard.size-moving}개  ·  이동 중 ${moving}개",
                    fontSize = 13.sp, color = Atlas.pine)
            }
            Icon(Icons.Default.ChevronRight, "선정 이유 보기", tint = Atlas.pine)
        }
    }
    if (!show) return
    val moments = selections[profile.name].orEmpty()
    val model = remember(trip){trip.memoryRenderModel()}
    val groups = remember(trip){ model.photos.filterNot { it.isVideo }.groupBy { it.matchedSegmentId } }
    val picked = remember(moments){ moments.mapTo(hashSetOf()) { it.mediaId } }
    var routes by rememberSaveable { mutableStateOf(false) }
    var focus by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = { show = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 520.dp).fillMaxWidth().fillMaxHeight(.92f),
            shape = RoundedCornerShape(24.dp), color = Atlas.paper) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("사진을 고른 이유", Modifier.weight(1f), fontSize = 21.sp,
                        fontWeight = FontWeight.Bold, color = Atlas.deep)
                    IconButton(onClick = { show = false }) { Icon(Icons.Default.Close, "닫기") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StoryDurationProfile.entries.forEach { option ->
                        val active = option == profile
                        Surface(onClick = { profile = option }, modifier = Modifier.weight(1f),
                            color = if (active) Atlas.pine else Atlas.well, shape = RoundedCornerShape(14.dp)) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(when (option) {
                                    StoryDurationProfile.SHORT -> "하이라이트"
                                    StoryDurationProfile.STANDARD -> "기본"
                                    StoryDurationProfile.FULL_STORY -> "긴 이야기"
                                }, color = if (active) Atlas.card else Atlas.ink, fontSize = 13.sp)
                            }
                        }
                    }
                }
                key(profile) {
                    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            val road = moments.count { it.routeFraction != null }
                            Text("총 ${moments.size}개   ·   방문지 ${moments.size-road}개   ·   이동 중 ${road}개",
                                color = Atlas.pine, fontWeight = FontWeight.SemiBold)
                            Text("기기에서 분석한 결과입니다. 사진을 눌러 대표 사진을 바꾸면 이 여행의 다음 선택에 반영됩니다.",
                                color = Atlas.secondary, fontSize = 13.sp, lineHeight = 19.sp,
                                modifier = Modifier.padding(vertical = 6.dp))
                        }
                        if (model.segments.isNotEmpty()) {
                            item {
                                val present=model.segments.count { groups[it.id].orEmpty().isNotEmpty() }
                                val used=model.segments.count { segment -> groups[segment.id].orEmpty().any { it.id in picked } }
                                OutlinedButton({routes=!routes},Modifier.fillMaxWidth()) {
                                    Text("이동 구간별 사진   ·   $used / $present 구간 선정")
                                }
                            }
                            if (routes) items(model.segments.size) { index ->
                                val segment=model.segments[index]
                                val photos=groups[segment.id].orEmpty()
                                val selected=photos.count { it.id in picked }
                                Surface(enabled=photos.isNotEmpty(), onClick={ focus=if (focus==segment.id) null else segment.id },
                                    color=if (selected>0) Atlas.tint else Atlas.card,shape=RoundedCornerShape(12.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                        Text("${index+1}구간   ·   ${(segment.distanceMeters/1000).roundToInt()} km",fontWeight=FontWeight.Bold)
                                        Text(when {
                                            photos.isEmpty() -> "이동 중 촬영 사진 없음"
                                            selected==0 -> "후보 ${photos.size}장   ·   미선정 사진 보기"
                                            else -> "후보 ${photos.size}장   ·   선정 ${selected}장"
                                        },style=MaterialTheme.typography.bodySmall)
                                        if (focus==segment.id) LazyRow(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                            items(photos) { photo ->
                                                Column(Modifier.width(92.dp).clickable { show=false;open(photo) }){
                                                    AsyncImage(photo.contentUriString,photo.fileName,Modifier.size(92.dp),contentScale=ContentScale.Crop)
                                                    Text(if(photo.isRepresentative) "직접 지정" else if(photo.id in picked) "선정" else "후보",fontSize=12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        items(moments, key = { it.mediaId }) { moment ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Atlas.card)
                                .clickable { show = false; open(moment.photo) }.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(model = moment.photo.contentUriString, contentDescription = moment.photo.fileName,
                                    modifier = Modifier.size(68.dp).clip(RoundedCornerShape(9.dp)).background(Atlas.well),
                                    contentScale = ContentScale.Crop)
                                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    val location = moment.routeFraction?.let { "이동 중  ·  구간 ${(it*100).roundToInt()}%" } ?: "방문지"
                                    Text(location, color = Atlas.copper, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    Text(moment.explanation(), color = Atlas.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
