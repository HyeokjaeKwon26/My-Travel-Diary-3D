package com.traveler.feature.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.traveler.core.media.*
import com.traveler.core.model.Trip
import com.traveler.core.tasks.*
import kotlinx.coroutines.*

@Composable
internal fun RebuildDialog(trips: List<Trip>, dismiss: ()->Unit, openTrip: (String)->Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Trip?>(null) }
    var preview by remember { mutableStateOf<RebuildPreview?>(null) }
    var work by remember { mutableStateOf<Job?>(null) }
    var saving by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    fun cancel() {
        if (!saving) { work?.cancel(); dismiss() }
    }
    fun scan() {
        val trip = selected ?: return
        if (work != null) return
        error = ""
        progress = "사진 접근 권한 확인 중"
        work = scope.launch {
            try { preview=TripRebuild.preview(context.applicationContext,trip.id,{ progress=it }) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error=e.message ?: "사진을 읽지 못했습니다. 기존 기록은 유지됩니다." }
            finally { work=null }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { scan() }
    fun inspect() {
        if (MediaAccessCapabilities.checkCapabilities(context).images != MediaAccessCapabilities.AccessLevel.DENIED) scan()
        else permission.launch(buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.READ_MEDIA_IMAGES)
            else add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }.toTypedArray())
    }
    val result=preview
    AlertDialog(onDismissRequest=::cancel, title={ Text(if (result!=null) "변경안 확인" else "여행 사진 관리") },
        text={
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=500.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                selected?.let { trip ->
                    item {
                        Text(trip.title,style=MaterialTheme.typography.titleMedium)
                        Text("${trip.startDateIso}  –  ${trip.endDateIso}")
                    }
                }
                if (error.isNotBlank()) item { Text(error,color=MaterialTheme.colorScheme.error) }
                when {
                    work!=null -> item {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(progress)
                    }
                    selected==null -> {
                        item { Text("일반 재분석 또는 전체 재구성을 진행할 여행을 선택하세요.") }
                        items(trips,key={it.id}) { trip ->
                            OutlinedButton(onClick={ selected=trip },modifier=Modifier.fillMaxWidth()) {
                                Text("${trip.title}\n${trip.startDateIso} · ${trip.totalMediaCount}개")
                            }
                        }
                    }
                    result==null -> item {
                        Text("등록된 사진의 품질과 명소를 다시 분석하고 영상 길이별 추천을 바꿉니다. 갤러리를 검색하지 않습니다.")
                        Button({
                            runCatching {
                                TravelTasks.enqueue(context,TravelTask(kind=SINGLE_ANALYSIS, label="일반 재분석 · ${selected!!.title}",
                                    trips=listOf(selected!!.id)))
                                dismiss()
                            }.onFailure { error=it.message ?: "다시 시도하세요." }
                        },Modifier.fillMaxWidth()) { Text("일반 재분석") }
                        HorizontalDivider(Modifier.padding(vertical=14.dp))
                        Text("갤러리에서 여행 기간에 찍은 사진을 다시 찾고 시간과 위치로 배치를 제안합니다. 변경안을 확인한 뒤 적용할 수 있습니다.")
                        OutlinedButton(::inspect,Modifier.fillMaxWidth().testTag("rebuild-preview")) { Text("전체 재구성 · 변경안 만들기") }
                        Text("두 방식 모두 필요한 명소 모델을 받습니다. 대륙당 약 23~51MB이며 모바일 데이터를 쓸 수 있습니다.",style=MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        item {
                            val before=result.original.allMedia().count { !it.isVideo }
                            val after=result.proposed.allMedia().count { !it.isVideo }
                            Text("사진 ${before}장 → ${after}장 · 중복 제외 ${result.duplicates}장")
                            if (result.partial) Text("접근이 허용된 사진만 검색했습니다.")
                            Text("경로, 일기와 직접 정한 대표 사진은 유지됩니다.")
                            for ((i,profile) in StoryDurationProfile.entries.withIndex()) {
                                val old=result.previous[profile.name]
                                val next=result.proposed.memorySnapshot?.selections?.get(profile.name).orEmpty()
                                val added=next.count { m -> old?.none { it.mediaId==m.mediaId } != false }
                                val name=listOf("짧게","표준","길게")[i]
                                Text("$name  ${old?.size ?: "기록 없음"} → ${next.size}장 · 새 추천 ${added}장")
                            }
                            Text("사진별 변경 ${result.changes.size}건",style=MaterialTheme.typography.titleMedium)
                        }
                        items(result.changes) { row ->
                            Text(row.title,style=MaterialTheme.typography.labelLarge)
                            Text("${row.before} → ${row.after}",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },confirmButton={
            if (result!=null) Button(enabled=work==null,onClick={
                saving=true
                progress="변경 내용 저장 중"
                work=scope.launch {
                    try {
                        result.applyConfirmed()
                        dismiss()
                        openTrip(result.original.id)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error=e.message ?: "변경 사항을 저장하지 못했습니다." }
                    finally { saving=false;work=null }
                }
            },modifier=Modifier.testTag("rebuild-apply")) { Text("변경안 적용") }
        },dismissButton={ TextButton(::cancel,enabled=!saving) { Text(if (work==null && result==null) "닫기" else "취소") } })
}
