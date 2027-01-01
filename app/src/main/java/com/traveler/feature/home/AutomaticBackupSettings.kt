package com.traveler.feature.home

import android.content.SharedPreferences
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.media.AutomaticBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable internal fun AutomaticBackupSettings(onBrowse: (Uri) -> Unit) {
    val c = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val prefs = remember { AutomaticBackup.settings(c) }
    var config by remember { mutableStateOf(prefs.all) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ -> config = p.all }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val root = config["folder"] as? String
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    var granted by remember(root) { mutableStateOf<Boolean?>(null) }
    DisposableEffect(lifecycle, root) {
        fun refresh() {
            granted = root != null && runCatching { AutomaticBackup.persistentGrant(c, Uri.parse(root)) }.getOrDefault(false)
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycle.addObserver(observer)
        refresh()
        onDispose { lifecycle.removeObserver(observer) }
    }
    val progress by AutomaticBackup.progress.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var unmetered by rememberSaveable(root) { mutableStateOf(config["unmetered"] == true) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            busy = true
            error = ""
            try { AutomaticBackup.enable(c,tree,unmetered) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "폴더를 설정하지 못했습니다. 읽기와 쓰기를 허용하는 다른 위치를 선택하세요." }
            finally { busy = false }
        }
    }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(when {
            root == null -> "자동 백업 설정"
            granted == false -> "자동 백업 · 폴더 권한 필요"
            granted == null -> "자동 백업 확인 중"
            else -> progress ?: "자동 백업 · 켜짐"
        })
    }
    if (!open) return
    AlertDialog(onDismissRequest = { if (!busy) open = false }, title = { Text("자동 백업") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (root != null) {
                    Text(if (granted == false) "저장 폴더에 접근할 수 없습니다. 폴더를 다시 선택하세요." else progress ?: (config["status"] as? String).orEmpty(), style = MaterialTheme.typography.titleSmall)
                    (config["last"] as? Long)?.let { Text("마지막 확인 · " + DateFormat.getDateTimeInstance().format(Date(it))) }
                    Text("저장 위치 · " + runCatching {
                        val tree = Uri.parse(root)
                        "${tree.authority} · ${android.provider.DocumentsContract.getTreeDocumentId(tree)}"
                    }.getOrDefault("폴더를 다시 선택하세요"),
                        style = MaterialTheme.typography.bodySmall)
                    Button(enabled = !busy && granted == true && progress == null, onClick = {
                        error = ""
                        runCatching { AutomaticBackup.now(c) }.onFailure { error = "요청을 등록하지 못했습니다." }
                    }) { Text("지금 백업 요청") }
                    TextButton(enabled = !busy && granted == true, onClick = { open = false; onBrowse(Uri.parse(root)) }) {
                        Text("자동 백업 목록과 복원 보기")
                    }
                    HorizontalDivider()
                }
                Text("휴지통을 제외한 모든 여행이 대상입니다. 하루에 한 번 충전 중 변경된 여행을 저장하고 복원할 여행과 영상 편집 정보의 구조를 확인합니다. 일주일마다 사진 원본과 백업을 대조합니다. 기기 상태에 따라 실행이 늦어질 수 있습니다.")
                Text("선택한 폴더 아래 ${AutomaticBackup.name(c)}에 사진과 위치를 암호화 없이 저장합니다. 클라우드 폴더에는 원본이 업로드될 수 있습니다. 같은 기기에만 저장하면 분실에 대비할 수 없습니다.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("데이터 요금이 없는 연결에서만", Modifier.weight(1f))
                    Switch(unmetered, { unmetered = it }, enabled = !busy)
                }
                if (root != null && unmetered != (config["unmetered"] == true))
                    Text("폴더를 선택하면 새 조건이 적용됩니다.",style = MaterialTheme.typography.bodySmall)
                Button(onClick = { choose.launch(null) }, enabled = !busy) {
                    Text(if (busy) "폴더 확인 중" else if (root == null) "폴더 선택하고 켜기" else "폴더 선택 및 설정 변경")
                }
                if (root != null) TextButton(onClick = { AutomaticBackup.disable(c); error = "" }, enabled = !busy) {
                    Text("자동 백업 끄기 · 이전 파일 유지")
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton({ open = false }, enabled = !busy) { Text("닫기") } }
    )
}
