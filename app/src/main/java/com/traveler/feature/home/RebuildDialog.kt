package com.traveler.feature.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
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
internal fun RebuildDialog(trips: List<Trip>, dismiss: ()->Unit, openTrip: (String)->Unit,
                           initial: Trip?=null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedId by androidx.compose.runtime.saveable.rememberSaveable(initial?.id) { mutableStateOf(initial?.id) }
    val selected = initial ?: trips.firstOrNull { it.id == selectedId }
    var exact by remember(selected?.id) { mutableStateOf(false) }
    var excluded by remember { mutableStateOf(emptySet<String>()) }
    var confirmUndo by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<RebuildPreview?>(null) }
    var work by remember { mutableStateOf<Job?>(null) }
    var saving by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var requestedTrip by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun cancel() {
        if (saving) return
        when {
            work != null -> work?.cancel()
            preview != null -> { preview = null; excluded = emptySet(); error = "" }
            initial == null && selected != null -> { selectedId = null; error = ""; requestedTrip = null }
            else -> dismiss()
        }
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
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (MediaAccessCapabilities.checkCapabilities(context).images == MediaAccessCapabilities.AccessLevel.DENIED)
            error = "사진 접근이 꺼져 있습니다. 설정에서 사진과 동영상 접근을 허용한 뒤 다시 시도하세요."
        else scan()
    }
    fun inspect() {
        if (MediaAccessCapabilities.checkCapabilities(context).images != MediaAccessCapabilities.AccessLevel.DENIED) scan()
        else permission.launch(buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.READ_MEDIA_IMAGES)
            else add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }.toTypedArray())
    }
    var route by remember { mutableStateOf<RoutePreview?>(null) }
    fun compare(id:String,uri:android.net.Uri?) {
        if(work!=null || selected?.id!=id)return
        progress="타임라인과 저장된 이동 구간을 비교합니다."
        error=""
        work=scope.launch {
            try { route=TimelineRepair.preview(context.applicationContext,id,uri) }
            catch(e:CancellationException){ throw e }
            catch(e:Exception) { error=if(e is IllegalStateException && e.message?.any { it in '가'..'힣' }==true)
                e.message!! else "경로를 읽지 못했습니다. 저장한 여행은 유지됩니다." }
            finally {work=null}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id=requestedTrip
        requestedTrip=null
        if(uri!=null && id!=null)compare(id,uri)
    }
    val review=route
    if(review!=null && selected != null) {
        AlertDialog(onDismissRequest={if(!saving)route=null},
            title={Text(if(review.undo)"이전 경로로 복원" else "타임라인 비교")},
            text={LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)){
                item {
                    Text("%.2f km → %.2f km".format(review.before/1000,review.after/1000),style=MaterialTheme.typography.titleLarge)
                    Text("사진 ${review.media}개와 일기, 방문지, 직접 편집한 이동은 유지합니다.")
                    if(!review.undo)Text("변경 ${review.changes.size}구간 · 유지 ${review.kept}구간. 적용 후 직전 경로로 되돌릴 수 있습니다.")
                    if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
                    if(saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                items(review.changes){Text(it,style=MaterialTheme.typography.bodyMedium)}
            }},
            confirmButton={Button(enabled=!saving,onClick={
                val id=selected.id
                saving=true
                work=scope.launch {
                    try { review.apply.invoke();dismiss();openTrip(id) }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){error="변경 사항을 저장하지 못했습니다. 여행을 다시 열어 확인하세요."}
                    finally {saving=false;work=null}
                }
            }){Text(if(review.undo)"복원" else "경로 적용")}},
            dismissButton={TextButton(enabled=!saving,onClick={route=null;error=""}){Text("취소")}})
        return
    }
    if (confirmUndo && selected != null) AlertDialog(onDismissRequest={confirmUndo=false},title={Text("이전 사진 구성으로 되돌릴까요?")},
        text={Text("직전 분석 또는 재구성 전의 추천과 사진 배치를 복원합니다. 갤러리 원본, 여행 일기와 경로는 그대로 남습니다.")},
        confirmButton={TextButton({
            confirmUndo=false
            val id=selected.id
            saving=true
            work=scope.launch {
                try { PhotoHistory.undo(context,id); dismiss();openTrip(id) }
                catch (e:CancellationException) {throw e}
                catch(e:Exception){error=e.message ?: "복원할 수 없습니다."}
                finally {saving=false;work=null}
            }
        }){Text("되돌리기")}},dismissButton={TextButton({confirmUndo=false}){Text("취소")}})
    val result=preview
    val selectedCount = result?.changes?.count { it.id !in excluded } ?: 0
    val additions = remember(result) {
        if (result == null) emptySet<String>() else {
            val ids = result.original.allMedia().mapTo(hashSetOf()) { it.id }
            result.changes.mapNotNullTo(hashSetOf<String>()) { if (it.id !in ids) it.id else null }
        }
    }
    AlertDialog(onDismissRequest=::cancel, title={ Text(if (result!=null) "변경안 확인" else "여행 경로·사진 관리") },
        text={
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=500.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                selected?.let { trip ->
                    item {
                        Text(trip.title,style=MaterialTheme.typography.titleMedium)
                        Text("${trip.startDateIso}  –  ${trip.endDateIso}")
                    }
                }
                if (error.isNotBlank()) item {
                Text(error,color=MaterialTheme.colorScheme.error)
                if (error.startsWith("사진 접근이") && MediaAccessCapabilities.checkCapabilities(context).images == MediaAccessCapabilities.AccessLevel.DENIED)
                    TextButton({ com.traveler.feature.importtrip.openPhotoSettings(context) }) { Text("앱 설정 열기") }
            }
                when {
                    work!=null -> item {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(progress)
                    }
                    selected==null -> {
                        item { Text("경로나 사진을 다시 분석할 여행을 선택하세요.") }
                        items(trips,key={it.id}) { trip ->
                            OutlinedButton(onClick={ selectedId=trip.id },modifier=Modifier.fillMaxWidth()) {
                                Text("${trip.title}\n${trip.startDateIso} · ${trip.totalMediaCount}개")
                            }
                        }
                    }
                    result==null -> {
                        item {
                            val id=selected.id
                            val undo by produceState(false,id) { value=withContext(Dispatchers.IO){ TimelineRepair.hasUndo(context,id) } }
                            Text("이동 경로",style=MaterialTheme.typography.titleSmall)
                            Text("원본 타임라인 JSON을 골라 경로만 비교하세요. 확인 전에는 저장하지 않습니다.",
                                style=MaterialTheme.typography.bodySmall)
                            OutlinedButton({
                                requestedTrip=id
                                picker.launch(arrayOf("application/json","text/plain","application/octet-stream"))
                            },Modifier.fillMaxWidth().testTag("timeline-review")){Text("타임라인 다시 분석")}
                            if(undo) TextButton({compare(id,null)}){Text("분석 전 경로로 되돌리기")}
                            HorizontalDivider()
                        }
                        item {
                        val id=selected.id
                        var info by remember(id,exact) { mutableStateOf<AnalysisPreview?>(null) }
                        var failed by remember(id,exact) { mutableStateOf(false) }
                        LaunchedEffect(id,exact) {
                            try { info=previewAnalysis(context,id,exact) }
                            catch(e:CancellationException){ throw e }
                            catch(_:Exception){ failed=true }
                        }
                        fun queue(label:String,options:Map<String,String>) {
                            runCatching {
                                TravelTasks.enqueue(context,TravelTask(kind=SINGLE_ANALYSIS,label="$label · ${selected.title}",
                                    options=options, trips=listOf(id)))
                                dismiss()
                            }.onFailure { error=it.message ?: "다시 시도하세요." }
                        }
                        val forecast=info
                        Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                            color=MaterialTheme.colorScheme.secondaryContainer) {
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                if(forecast==null) Text(if(failed) "작업량을 미리 확인하지 못했습니다." else "사진 변경 내역 확인 중")
                                else {
                                    Text("사진 ${forecast.photos}장",style=MaterialTheme.typography.titleMedium)
                                    Text("재사용 예상 ${forecast.valid}장 · 명소만 ${forecast.sightOnly}장")
                                    Text("추가 확인 ${forecast.unknown}장", style=MaterialTheme.typography.bodySmall)
                                    Text(if(forecast.regions.isEmpty()) "추가 다운로드 없음" else
                                        forecast.regions.joinToString { it.title }+" 모델 약 ${forecast.downloadMb} MB",
                                        style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (forecast?.photos == 0 || selected.totalMediaCount == 0) {
                            Text("분석할 사진이 없습니다. 일기에서 사진을 추가하거나 갤러리에서 찾아보세요.")
                        } else {
                        OutlinedButton({ queue("사진만 다시 고르기",mapOf("ranking" to "true")) },
                            Modifier.fillMaxWidth().testTag("rank-only"),enabled=forecast?.ranked==true) { Text("사진만 다시 고르기") }
                        Text(if(forecast?.ranked==false) "저장된 분석이 부족합니다. 일반 재분석을 먼저 실행하세요."
                            else "저장된 결과와 현재 취향으로 추천만 바꿉니다. 원본을 열거나 모델을 받지 않습니다.",
                            style=MaterialTheme.typography.bodySmall)
                        HorizontalDivider(Modifier.padding(vertical=12.dp))
                        Text("일반 재분석은 등록된 사진만 확인합니다. 필요한 모델을 받고 바뀐 부분만 분석합니다.")
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,
                            modifier=Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("정밀 분석",style=MaterialTheme.typography.titleSmall)
                                Text("간단히 검사한 사진까지 얼굴과 명소를 자세히 확인합니다. 시간이 더 걸릴 수 있어요.",
                                    style=MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked=exact,onCheckedChange={exact=it},modifier=Modifier.testTag("precision-pass"))
                        }
                        Button({ queue(if(exact) "정밀 분석" else "일반 재분석",mapOf("precision" to exact.toString())) },
                            Modifier.fillMaxWidth()) { Text(if (exact) "정밀 분석 시작" else "일반 재분석") }
                        if(forecast!=null && forecast.sightOnly>0 && forecast.unknown==0 && !exact)
                            OutlinedButton({ queue("명소 인식 강화",mapOf("sights" to "true")) },
                                Modifier.fillMaxWidth().testTag("sights-only")) { Text("명소만 추가 확인 · ${forecast.sightOnly}장") }
                        if(forecast?.regions?.isNotEmpty()==true && !exact)
                            TextButton({queue("기기 내 분석",mapOf("local" to "true"))},Modifier.fillMaxWidth()) {
                                Text("모델을 받지 않고 분석")
                            }
                        HorizontalDivider(Modifier.padding(vertical=14.dp))
                        }
                        Text("갤러리에서 여행 기간에 찍은 사진을 다시 찾고 시간과 위치로 배치를 제안합니다. 변경안을 확인한 뒤 적용할 수 있습니다.")
                        OutlinedButton(::inspect,Modifier.fillMaxWidth().testTag("rebuild-preview")) { Text("전체 재구성 · 변경안 만들기") }
                        if (remember(selected.id){PhotoHistory.available(context,selected.id)}) {
                            TextButton({confirmUndo=true},Modifier.fillMaxWidth()){Text("직전 사진 구성으로 되돌리기")}
                        }
                        Text("일반 재분석과 전체 재구성은 필요한 명소 모델을 받습니다. 대륙당 약 23~51MB이며 모바일 데이터를 쓸 수 있습니다.",style=MaterialTheme.typography.bodySmall)
                    }
                    }
                    else -> {
                        item {
                            val before=result.original.allMedia().count { !it.isVideo }
                            val after=DiaryReviewRules.resultingCount(before, additions, excluded)
                            Text("사진 ${before}장 → ${after}장 · 중복 제외 ${result.duplicates}장")
                            if (result.partial) Text("접근이 허용된 사진만 검색했습니다.")
                            Text("경로, 일기와 직접 정한 대표 사진은 유지됩니다.")
                            if (excluded.isNotEmpty()) {
                                Text("변경 후보 "+result.changes.size+"개 중 "+selectedCount+"개 선택 · 선택한 사진으로 추천을 다시 계산합니다.")
                            } else {
                            for ((i,profile) in StoryDurationProfile.entries.withIndex()) {
                                val old=result.previous[profile.name]
                                val next=result.proposed.memorySnapshot?.selections?.get(profile.name).orEmpty()
                                val added=next.count { m -> old?.none { it.mediaId==m.mediaId } != false }
                                val name=listOf("짧게","표준","길게")[i]
                                Text("$name  ${old?.size ?: "기록 없음"} → ${next.size}장 · 새 추천 ${added}장")
                            }
                            val profile=StoryDurationProfile.STANDARD.name
                            val left=result.previous[profile].orEmpty()
                            val right=result.proposed.memorySnapshot?.selections?.get(profile).orEmpty()
                            Text("기본 영상 · 현재와 변경안",style=MaterialTheme.typography.titleMedium)
                            for ((title,photos) in listOf("현재" to left,"변경안" to right)) {
                                Text(title+"  ·  "+photos.size+"장",style=MaterialTheme.typography.labelMedium)
                                LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    items(photos) { moment ->
                                        val photo=moment.photo
                                        Column(Modifier.width(94.dp)){
                                            AsyncImage(remember(photo){TripMediaFiles.resolveMedia(context,result.original.id,photo).contentUriString},
                                                photo.fileName,Modifier.size(94.dp),contentScale=ContentScale.Crop)
                                            Text(when {
                                                photo.id in excluded -> "적용 제외"
                                                left.none { it.mediaId==photo.id } -> "새 추천"
                                                right.none { it.mediaId==photo.id } -> "추천 제외"
                                                else -> "유지"
                                            },style=MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            }
                            if(result.changes.isEmpty()) Text("변경할 사진이 없습니다.")
                            if(result.changes.isNotEmpty()) Text("적용할 사진을 체크하세요. 일부를 빼면 추천을 다시 계산합니다.")
                            Text("사진별 변경 ${result.changes.size}건",style=MaterialTheme.typography.titleMedium)
                        }
                        items(result.changes) { row ->
                            Row(Modifier.fillMaxWidth()) {
                                AsyncImage(row.uri,row.title,Modifier.size(58.dp),contentScale=ContentScale.Crop)
                                Column(Modifier.weight(1f).padding(horizontal=6.dp)) {
                                    Text(row.title,style=MaterialTheme.typography.labelLarge)
                                    Text("${row.before} → ${row.after}",style=MaterialTheme.typography.bodySmall)
                                }
                                Checkbox(row.id !in excluded,{checked->excluded=if(checked) excluded-row.id else excluded+row.id})
                            }
                        }
                    }
                }
            }
        },confirmButton={
            if (result!=null) Button(enabled=work==null && selectedCount>0,onClick={
                saving=true
                progress="변경 내용 저장 중"
                work=scope.launch {
                    try {
                        result.applyConfirmed(result.changes.map { it.id }.toSet() - excluded)
                        dismiss()
                        openTrip(result.original.id)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error=e.message ?: "변경 사항을 저장하지 못했습니다." }
                    finally { saving=false;work=null }
                }
            },modifier=Modifier.testTag("rebuild-apply")) { Text("변경안 적용 · "+selectedCount+"개") }
        },dismissButton={ TextButton(::cancel,enabled=!saving) { Text(when {
            work != null || result != null -> "취소"
            initial == null && selected != null -> "여행 목록"
            else -> "닫기"
        }) } })
}
