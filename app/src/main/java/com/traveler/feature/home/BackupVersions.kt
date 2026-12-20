package com.traveler.feature.home

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.media.BackupReceipt
import com.traveler.core.tasks.TravelTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

internal fun BackupReceipt.restoreTask(): TravelTask =
    if (manifest == null) TravelTask(
        kind = "RESTORE", label = "이전 ZIP 복원", uris = listOf(uri),
        options = mapOf(uri to digest, "allowDuplicate" to "true")
    ) else TravelTask(
        kind = "PARTS_RESTORE", label = "이전 분할 백업 복원", destination = uri,
        options = mapOf("book" to manifest)
    )

@Composable internal fun BackupVersions(
    title: String, versions: List<BackupReceipt>, submit: (TravelTask) -> Boolean, close: () -> Unit
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var selected by remember { mutableStateOf<BackupReceipt?>(null) }
    var checking by remember { mutableStateOf<BackupReceipt?>(null) }
    val checks = remember { mutableStateMapOf<BackupReceipt,String>() }
    val format = remember { DateFormat.getDateTimeInstance() }
    fun time(item: BackupReceipt) = format.format(Date(item.writtenAt))

    AlertDialog(
        onDismissRequest = close,
        title = { Text("이전 백업 확인") },
        text = {
            Column(Modifier.heightIn(max = 510.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text("이 기기에서 저장을 검증한 최근 5개 위치입니다. 앱은 외부 백업 파일을 삭제하지 않습니다. 클라우드에서 확인할 때 데이터가 사용될 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall)
                versions.forEach { item ->
                    HorizontalDivider()
                    Text(time(item), style = MaterialTheme.typography.titleMedium)
                    Text("${item.kind} · ${item.photos}개 · ${Formatter.formatFileSize(c,item.bytes)}",
                        style = MaterialTheme.typography.bodySmall)
                    checks[item]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (checking == item) {
                            TextButton(onClick = { job?.cancel() }) { Text("검사 취소") }
                        } else OutlinedButton(enabled = checking == null, onClick = {
                            checking = item
                            job = scope.launch {
                                checks[item] = "백업 파일을 읽는 중…"
                                try {
                                    item.verify(c)
                                    checks[item] = "저장한 파일과 일치합니다."
                                } catch (e: CancellationException) {
                                    checks[item] = "검사를 중단했습니다."
                                    throw e
                                } catch (_: Exception) {
                                    checks[item] = "확인할 수 없습니다. 저장 위치와 권한, 파일 손상을 확인하세요."
                                } finally { checking = null }
                            }
                        }) { Text("파일 검사") }
                        TextButton(enabled = checking == null, onClick = { selected = item }) { Text("복원") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("닫기") } }
    )
    selected?.let { item ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("새 여행으로 복원할까요?") },
            text = { Text("${time(item)} · ${item.kind} · 미디어 ${item.photos}개\n저장 시점과 같은 파일인지 다시 검사합니다. 현재 여행과 편집 내용은 그대로 유지합니다.") },
            confirmButton = { Button(onClick = {
                selected = null
                if (submit(item.restoreTask())) close()
                else checks[item] = "작업을 시작하지 못했습니다. 진행 중인 작업을 확인하세요."
            }) { Text("새 여행으로 복원") } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("취소") } }
        )
    }
}
