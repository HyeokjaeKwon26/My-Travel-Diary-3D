package com.traveler.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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

@Composable fun TaskCenterButton(onOpenTrip: (String) -> Unit, trips: List<com.traveler.core.model.Trip>) {
    val context = LocalContext.current
    remember { TravelTasks.initialize(context); true }
    val tasks by TravelTasks.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        val request = (context as? android.app.Activity)?.intent
        if (request?.getBooleanExtra("showTasks", false) == true) {
            request.removeExtra("showTasks")
            open = true
        }
    }
    var error by remember { mutableStateOf("") }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    TextButton(onClick = { open = true; if (android.os.Build.VERSION.SDK_INT >= 33) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) { Text("작업${tasks.count { it.active }.takeIf { it > 0 }?.let { " $it" } ?: ""}") }
    var photos by remember { mutableStateOf(false) }
    var storage by remember { mutableStateOf(false) }
    if (storage) StorageShelf { storage=false; open=true }
    if (photos) RebuildDialog(trips,{ photos=false },onOpenTrip)
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("진행 중인 작업·완료 기록") },
        text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (trips.isNotEmpty() && tasks.none { it.photoAnalysis && it.active }) {
                OutlinedButton({ open=false;photos=true },Modifier.fillMaxWidth()) {
                    Text("여행별 일반 재분석 · 전체 재구성")
                }
                LibraryAnalysisCard(trips, manual = true)
            }
            FilledTonalButton({open=false; storage=true},Modifier.fillMaxWidth()){ Text("완성 영상과 저장 공간") }
            if (tasks.isEmpty()) Text("진행한 작업이 없습니다.")
            tasks.forEach { task ->
                Text(task.label, style = MaterialTheme.typography.titleSmall); Text(task.message)
                if (task.active) { LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth()); TextButton(onClick = { TravelTasks.cancel(context, task) }) { Text(if(task.photoAnalysis) "중단하고 진행 내용 저장" else "작업 중단") } }
                if (task.kind != "NOTICE" && task.kind != REANALYZE && task.status in setOf("FAILED", "INTERRUPTED", "CANCELLED")) TextButton(onClick = { runCatching { TravelTasks.retry(context, task) }.onFailure { error = it.message ?: "재시작하지 못했습니다." } }) { Text(if (task.kind == "VIDEO") "처음부터 다시 제작" else "완료된 항목 유지하고 다시 시작") }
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
            if (error.isNotBlank()) Text(error)
        } }, confirmButton = { TextButton(onClick = { open = false }) { Text("닫기") } })
}
