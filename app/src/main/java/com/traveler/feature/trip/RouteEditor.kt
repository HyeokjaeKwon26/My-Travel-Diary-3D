package com.traveler.feature.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.traveler.core.model.*
import kotlinx.coroutines.launch

@Composable internal fun RouteEditor(original:Trip, close:()->Unit, save:suspend (RouteEdits)->Unit) {
    var draft by remember(original.id) { mutableStateOf(original.routeEdits) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope=rememberCoroutineScope()
    val dates=draft.validDates(original.startDateIso,original.endDateIso)
    val rows=remember(original.days) { original.days.map { day ->
        day.dateIso to day.items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit }
    } }
    val changes = draft.hidden.size + draft.merged.size
    AlertDialog(onDismissRequest={ if (!busy) close() }, title={ Text("여정 다듬기") }, text={
        LazyColumn(Modifier.heightIn(max=490.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Text("방문지를 숨겨도 사진과 원본 경로는 보관됩니다. 합친 사진은 앞 방문지에서 볼 수 있습니다.")
                Spacer(Modifier.height(12.dp))
                Text("표시 기간 · 사진이 배정된 날짜는 유지됩니다",style=MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(draft.from ?: original.startDateIso, {
                        draft=draft.copy(from=it.takeUnless { value-> value==original.startDateIso })
                    },label={Text("시작일")},singleLine=true,modifier=Modifier.weight(1f),textStyle=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(draft.to ?: original.endDateIso, {
                        draft=draft.copy(to=it.takeUnless { value->value==original.endDateIso })
                    },label={Text("마지막 날")},singleLine=true,modifier=Modifier.weight(1f),textStyle=MaterialTheme.typography.bodySmall)
                }
                if(!dates) Text("YYYY-MM-DD 형식과 날짜 순서를 확인해 주세요.",color=MaterialTheme.colorScheme.error)
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text("튀는 GPS 지점 완화",Modifier.weight(1f))
                    Switch(draft.smooth,{ draft=draft.copy(smooth=it) })
                }
                TextButton({ draft=RouteEdits() }) { Text("원본 경로로 되돌리기") }
            }
            rows.forEach { (date, visits) ->
                if (visits.isNotEmpty()) {
                    item { HorizontalDivider(); Text(date,style=MaterialTheme.typography.titleSmall) }
                    val byId = visits.associateBy { it.id }
                    var previous:Visit?=null
                    for (stop in visits) {
                        val id=stop.id
                        val prev=previous
                        val hidden=id in draft.hidden
                        val target = draft.merged[id]?.let(byId::get)?.takeUnless { it.id in draft.hidden }
                        val merge = target != null && !hidden
                        if (!hidden && !merge) previous=stop
                        item {
                            Text(stop.displayPlaceName ?: "방문지",style=MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                FilterChip(!hidden && !merge, { draft=draft.copy(hidden=draft.hidden-id,merged=draft.merged-id) },{Text("표시")})
                                FilterChip(hidden,{ draft=draft.copy(hidden=draft.hidden+id,merged=draft.merged.filter { it.key!=id && it.value!=id }) },{Text("숨김")})
                                if (prev!=null) FilterChip(merge && target == prev,{
                                    draft=draft.copy(hidden=draft.hidden-id,merged=draft.merged.mapValues { if(it.value==id) prev.id else it.value } + (id to prev.id))
                                },{ Text("앞과 합치기") })
                            }
                            if (merge) Text("↳ "+(target?.displayPlaceName ?: "앞 방문지"),color=MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            error?.let { item { Text(it,color=MaterialTheme.colorScheme.error) } }
        }
    }, confirmButton={
        Button(enabled=!busy && dates && draft!=original.routeEdits,onClick={
            busy=true
            scope.launch {
                try { save(draft); close() }
                catch (e:Exception) { error=e.message ?: "다시 시도해 주세요." }
                finally { busy=false }
            }
        }) { Text(if (changes>0) "방문지 "+changes+"곳 적용" else "적용") }
    },dismissButton={ TextButton(onClick=close,enabled=!busy){ Text("취소") } })
}
