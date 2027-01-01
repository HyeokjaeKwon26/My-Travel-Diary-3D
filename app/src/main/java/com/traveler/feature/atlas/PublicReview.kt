package com.traveler.feature.atlas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.media.allMedia
import com.traveler.core.model.Trip
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun PublicReview(trip: Trip, close: () -> Unit) {
    val c = LocalContext.current
    var radius by rememberSaveable(trip.id) { mutableIntStateOf(500) }
    var omitted by rememberSaveable(trip.id) { mutableStateOf(arrayListOf<String>()) }
    var next by rememberSaveable(trip.id) { mutableStateOf(false) }
    val result by key(trip, omitted, radius) {
        produceState<Triple<PublicAreas,List<Plate>,Map<PublicAreas.Exclusion,Int>>?>(null) {
            value = withContext(Dispatchers.IO) {
                val policy = PublicAreas(trip, omitted.toSet(), radius)
                val counted = mutableMapOf<PublicAreas.Exclusion,Int>()
                val allowed = trip.allMedia().filter { p ->
                    val reason = policy.exclusion(p)
                    if (reason != null) counted[reason] = counted.getOrDefault(reason, 0) + 1
                    reason == null
                }.sortedBy { it.timestampEpochMs }
                Triple(policy, allowed.map { p ->
                    Plate(trip.id, "", TripMediaFiles.resolveMedia(c,trip.id,p),0)
                }, counted)
            }
        }
    }
    val frames = result?.second.orEmpty()
    MaterialTheme(colorScheme=Atlas.palette) {
        if (next && result != null && frames.isNotEmpty()) {
            CollectionEditor(frames, emptyList(), null, { next=false }, strict=true)
        } else AlertDialog(onDismissRequest=close,
            title={Text("공개 전 위치 보호")},
            text={
                LazyColumn(Modifier.heightIn(max=530.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    item {
                        Text("출발지와 도착지, 집·직장과 직접 고른 장소 주변을 제외합니다. GPS가 불확실한 사진과 동영상도 빠집니다.")
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            listOf(500,1000,2000).forEach { m ->
                                FilterChip(radius==m,{ radius=m },{ Text(if(m==500) "500 m" else (m/1000).toString()+" km") })
                            }
                        }
                    }
                    item {
                        val counts = result?.third.orEmpty()
                        val total = counts.values.sum() + frames.size
                        Text(if (result == null) "사진 확인 중" else "전체 "+total+"개 중 "+(total-frames.size)+"개 제외 · 사진 "+frames.size+"장 검토 가능",
                            style=MaterialTheme.typography.titleMedium)
                        counts.forEach { (reason, count) ->
                            Text("${reason.label} · ${count}개", style=MaterialTheme.typography.bodySmall)
                        }
                        Text("다음 화면에서 공개할 사진만 선택하세요. 지도, 지명, 촬영 정보는 저장하지 않습니다. 사진 속 얼굴과 글자는 직접 확인해 주세요.")
                    }
                    result?.first?.let { policy -> item { PublicCard(policy) } }
                    if (result?.first?.choices?.isNotEmpty()==true) item { Text("추가로 가릴 장소") }
                    itemsIndexed(result?.first?.choices.orEmpty(),key={ _, stop -> stop.id }) { i, stop ->
                        val on=stop.id in omitted
                        FilterChip(on,{
                            omitted=ArrayList(if (on) omitted-stop.id else omitted+stop.id)
                        },{ Text((if (on) "제외 · " else "") + (stop.displayPlaceName ?: "방문지 ${i+1}")) })
                    }
                }
            },
            dismissButton={ TextButton(close) { Text("취소") } },
            confirmButton={ Button({next=true},enabled=frames.isNotEmpty()) { Text("공개할 사진 검토") } })
    }
}
