package com.traveler.feature.atlas

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.*
import java.util.Locale

/** Ground every sentence in the time index or in visual labels already on the device. */
internal data class Memoir(val draft:String, val evidence:String, val shots:List<Plate>)
internal fun TravelArchive.memoir(year:String?, byMonth:Boolean):Memoir {
    val selected=highlights()
    val categories=mapOf("people" to "인물", "scenery" to "풍경", "food" to "음식",
        "activity" to "이동과 활동", "places" to "건축물과 거리")
    val labels=selected.mapNotNull { p -> categories[p.photo.visualFeatures?.category] }
    val ranked=labels.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    val months=days.filter { it.year!=null }.groupBy { it.date.take(7) }.toSortedMap()
    val shots=if (byMonth) selected.distinctBy { it.day.take(7) } else selected.sortedByDescending { it.rank }.distinctBy { it.trip }
    val text=buildString {
        append(if(year!=null) "${year}년, " else "여행을 돌아보며\n")
        append("${trips.size}번의 여행을 기록했다.")
        if (dates>0) append(" 여행 기록이 남은 날은 모두 ${dates}일이다.")
        if (meters>0) append(" 기록에 남은 이동 거리는 "+String.format(Locale.KOREA,"%,.1f",meters/1000)+"km다.")
        if (byMonth) {
            for ((key,rows) in months) {
                val count=rows.map { it.date }.distinct().size
                append("\n\n${key.take(4)}년 ${key.takeLast(2).toIntOrNull() ?: key.takeLast(2)}월\n")
                append("${count}일 동안 방문 기록 ${rows.sumOf { it.visits }}건과 사진·영상 ${rows.sumOf { it.media }}개를 남겼다.")
            }
        } else {
            val busiest=months.maxByOrNull { it.value.sumOf { d -> d.media } }
            if (busiest!=null && busiest.value.sumOf { it.media }>0) {
                val key=busiest.key
                append("\n\n사진과 영상을 가장 많이 남긴 달은 ${key.take(4)}년 ${key.takeLast(2).toIntOrNull() ?: key.takeLast(2)}월이었다.")
            }
            if (ranked.isNotEmpty()) {
                val list=ranked.take(3).joinToString(", ") { "${it.key} ${it.value}장" }
                append("\n추천 사진 중에는 ${list} 등이 있다.")
            }
        }
    }
    return Memoir(text,"여행 ${trips.size}개 · 추천 사진 ${selected.size}장 · 주제 분류 ${labels.size}장",shots.take(12))
}

@Composable internal fun MemoirEditor(data:TravelArchive, year:String?, close:()->Unit) {
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var monthly by rememberSaveable(year) { mutableStateOf(false) }
    val summary=remember(data,monthly) { data.memoir(year,monthly) }
    var short by rememberSaveable(year) { mutableStateOf<String?>(null) }
    var month by rememberSaveable(year) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val draft=(if(monthly) month else short) ?: summary.draft
    var note by remember(draft, monthly) { mutableStateOf("") }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri!=null) scope.launch {
            busy=true
            try {
                withContext(Dispatchers.IO) { checkNotNull(c.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(draft) } }
                note="회고 글을 저장했습니다."
            } catch (e:CancellationException) { throw e }
            catch (_:Exception) { note="저장할 위치와 기기 용량을 확인해 주세요." }
            finally { busy=false }
        }
    }
    AlertDialog(onDismissRequest={if(!busy) close()},title={Text(year?.let { "${it}년 여행 회고" } ?: "내 여행 회고")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(summary.evidence,color=Atlas.copper,fontSize=13.sp)
                if(summary.shots.isNotEmpty()) LazyRow(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    items(summary.shots,key={it.key}) { frame ->
                        AsyncImage(frame.photo.contentUriString,"추천 사진",Modifier.size(92.dp,106.dp),contentScale=ContentScale.Crop)
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    FilterChip(!monthly,{monthly=false},{Text("사진 중심")},enabled=!busy)
                    FilterChip(monthly,{monthly=true},{Text("월별 기록")},enabled=!busy)
                }
                OutlinedTextField(value=draft,onValueChange={if(monthly) month=it else short=it},
                    label={Text("회고 초안")},modifier=Modifier.fillMaxWidth(),minLines=5,maxLines=10,enabled=!busy)
                Text("기기에서 여행 통계와 사진 분석 결과를 조합했습니다. 사진 분류가 틀릴 수 있습니다. 수정한 글은 파일로 저장하세요. 닫으면 편집 내용이 사라집니다.",style=MaterialTheme.typography.bodySmall)
                if(note.isNotBlank()) Text(note)
            }
        },
        confirmButton={ Button({save.launch("travel-memoir.txt")},enabled=!busy && draft.isNotBlank()) { Text("글 저장") } },
        dismissButton={ TextButton(close,enabled=!busy) { Text("닫기") } })
}
