package com.traveler.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.tasks.*
import com.traveler.core.media.TripMediaFiles
import android.content.Intent
import android.net.Uri
import java.io.File

@Composable fun TaskCenterButton(onOpenTrip: (String) -> Unit, trips: List<com.traveler.core.model.Trip>, compact: Boolean = false) {
    val context = LocalContext.current
    remember { TravelTasks.initialize(context); true }
    val tasks by TravelTasks.state.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(context) {
        val request = (context as? android.app.Activity)?.intent
        if (request?.getBooleanExtra("showTasks", false) == true) {
            request.removeExtra("showTasks")
            open = true
        }
    }
    var error by remember { mutableStateOf("") }
    var requestAlerts by remember {
        mutableStateOf(android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { requestAlerts = !it }
    TaskButton(tasks.count { it.active }, compact) { open = true }
    var photos by rememberSaveable { mutableStateOf(false) }
    var storage by rememberSaveable { mutableStateOf(false) }
    if (storage) StorageShelf { storage=false; open=true }
    if (photos) RebuildDialog(trips,{ photos=false },onOpenTrip)
    val ordered = remember(tasks) {
        val newest = tasks.filter { it.kind == REANALYZE }.groupBy { it.operationId }.mapValues { it.value.first().id }
        orderTaskHistory(tasks.filter { it.kind != REANALYZE || newest[it.operationId] == it.id })
    }
    if (open) RecoveryDialog("작업과 완료 기록", { open = false }) {
        item(key = "tools") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (requestAlerts && android.os.Build.VERSION.SDK_INT >= 33) {
                TextButton({ notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) { Text("작업 알림 허용") }
            }
            if (trips.isNotEmpty() && tasks.none { it.photoAnalysis && it.active }) {
                OutlinedButton({ open=false;photos=true },Modifier.fillMaxWidth()) {
                    Text("여행별 경로·사진 관리")
                }
                LibraryAnalysisCard(trips, manual = true)
            }
            FilledTonalButton({open=false; storage=true},Modifier.fillMaxWidth()){ Text("완성 영상과 저장 공간") }
            if (tasks.isEmpty()) Text("아직 작업이 없습니다. 백업이나 영상 제작을 시작하면 여기에서 진행 상태를 확인할 수 있습니다.")
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        } }
        items(ordered, key = { it.id }) { task ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(when (task.label) {
                    "사진 고르는 중" -> "사진 분석"
                    "여행에 사진 추가" -> "사진·동영상 추가"
                    else -> task.label
                }, style = MaterialTheme.typography.titleSmall)
                Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT,
                    java.util.Locale.KOREA).format(java.util.Date(task.created)),style=MaterialTheme.typography.bodySmall)
                Text(task.message)
                if (task.active) { LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth()); TextButton(onClick = { TravelTasks.cancel(context, task) }) { Text(if(task.photoAnalysis) "중단하고 진행 내용 저장" else "작업 중단") } }
                if (canRetryTask(task, tasks)) TextButton(onClick = { runCatching { TravelTasks.retry(context, task) }.onFailure { error = it.message ?: "재시작하지 못했습니다." } }) { Text(if (task.kind == "VIDEO") "완성본 확인 후 다시 시도" else "완료된 항목 유지하고 다시 시작") }
                task.outputs.distinct().filterNot { it.startsWith("/") && !File(it).exists() }.forEach { output -> TextButton(onClick = {
                    runCatching {
                        if (output.startsWith("trip:")) { open = false; onOpenTrip(output.removePrefix("trip:")) }
                        else {
                            val video = output.startsWith("/") || output.startsWith(context.filesDir.absolutePath)
                            val uri = if (video) { val file = File(output); check(file.exists()) { "파일이 없습니다." }; Uri.parse(TripMediaFiles.uri(context, file)) } else Uri.parse(output)
                            if (video) context.startActivity(Intent(context, com.traveler.feature.video.VideoPlayerActivity::class.java).putExtra("videoPath", output))
                            else context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,
                                when (task.kind) {
                                    "PHOTO_BOOK" -> "application/pdf"
                                    "EXHIBITION" -> "text/html"
                                    else -> "application/zip"
                                }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        }
                    }.onFailure { error = it.message ?: "열 수 있는 앱이 없습니다." }
                }) { Text(when {
                    output.startsWith("trip:") -> "여행 열기"
                    task.kind == "VIDEO" -> "완성 영상 보기"
                    task.kind == "PHOTO_BOOK" -> "사진책 열기"
                    task.kind == "EXHIBITION" -> "사진전 열기"
                    else -> "백업 파일 열기"
                }) } }
                HorizontalDivider()
            }
        }
    }
}

internal fun canRetryTask(task: TravelTask, history: List<TravelTask>) =
    task.kind != "NOTICE" && task.kind != REANALYZE && task.status in setOf("FAILED", "INTERRUPTED", "CANCELLED") &&
        history.firstOrNull { it.operationId == task.operationId }?.id == task.id

/** Preserve the original newest-first history within each group. */
internal fun orderTaskHistory(tasks: List<TravelTask>) = tasks.sortedBy {
    when {
        it.active -> 0
        it.status != "CANCELLED" && canRetryTask(it, tasks) -> 1
        else -> 2
    }
}
