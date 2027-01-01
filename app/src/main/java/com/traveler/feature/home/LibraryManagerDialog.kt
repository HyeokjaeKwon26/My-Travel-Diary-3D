package com.traveler.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import com.traveler.core.model.Trip
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.*
import com.traveler.core.tasks.*
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LibraryManagerDialog(onOpenTrip: (String) -> Unit, onDismiss: () -> Unit,
    initialPage: LibrarySection = LibrarySection.RESTORE) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    val list = rememberLazyListState()
    val context = LocalContext.current
    val repo = remember { TripRepositoryImpl(TravelerDatabase.getDatabase(context)) }
    var restart by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val records by produceState<List<Trip>?>(null,restart) {
        failed = false
        try { repo.getAllTrips().collect { value = it } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val all = records.orEmpty()
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var previews by remember { mutableStateOf<List<BackupPreview>>(emptyList()) }
    var restoreSelected by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var trash by remember { mutableStateOf(TripTrash.ids(context)) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val tasks by TravelTasks.state.collectAsState()
    val automatic by AutomaticBackup.progress.collectAsState()
    val finished = tasks.filterNot { it.active }.map { it.id } to (automatic == null)
    var checks by remember(all, finished) { mutableStateOf<Map<String, BackupCheck>>(emptyMap()) }
    fun submit(task: TravelTask): Boolean = runCatching {
        TravelTasks.enqueue(context, task)
        message = "작업을 시작했습니다. 첫 화면의 작업에서 확인할 수 있습니다."
    }.onFailure { message = it.message ?: "시작하지 못했습니다." }.isSuccess
    var versions by remember { mutableStateOf<Pair<String,List<BackupReceipt>>?>(null) }
    versions?.let { (title, copies) ->
        BackupVersions(title, copies, { submit(it) }) { versions = null }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && selected.isNotEmpty()) { BackupCatalog.retain(context, uri, true); submit(TravelTask(kind = "BACKUP", label = "여러 여행 백업", trips = selected.toList(), destination = uri.toString())) }
    }
    var parts by remember { mutableStateOf(emptyList<FolderCopy>()) }
    var source by remember { mutableStateOf<android.net.Uri?>(null) }
    var verifying by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var selectedCopy by remember { mutableStateOf<FolderCopy?>(null) }
    val partsFolder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if(tree!=null && selected.isNotEmpty()){
            BackupCatalog.retain(context,tree,true)
            submit(TravelTask(kind="PARTS",label="분할 백업 · ${selected.size}개 여행",trips=selected.toList(),destination=tree.toString()))
        }
    }
    fun listParts(tree: android.net.Uri) {
        page = LibrarySection.RESTORE
        scope.launch {
            list.scrollToItem(0)
            busy=true
            parts=emptyList()
            source=tree
            try {
                parts=FolderArchive(context,tree).list()
                message=if(parts.isEmpty()) "이 폴더에 읽을 수 있는 분할 백업이 없습니다." else "아래 분할 백업 목록에서 복원할 버전을 누르세요."
            } catch(e:CancellationException){throw e}
            catch(e:Exception){message="분할 백업 폴더와 조각을 확인하세요."}
            finally {busy=false}
        }
    }
    val readFolder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            BackupCatalog.retain(context,tree)
            listParts(tree)
        }
    }
    if (selectedCopy!=null) {
        val copy=selectedCopy!!
        AlertDialog(onDismissRequest={selectedCopy=null},title={Text("새 여행으로 복원할까요?")},text={Text(copy.title+" · 미디어 ${copy.photos}개\n모든 조각을 검증하고 복원합니다. 기존 여행은 유지됩니다.")},
            dismissButton={TextButton({selectedCopy=null}){Text("취소")}},
            confirmButton={Button({
                submit(TravelTask(kind="PARTS_RESTORE",label="분할 복원 · "+copy.title,destination=source.toString(),options=mapOf("book" to copy.name)))
                selectedCopy=null
            }){Text("복원")}})
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size > 50) {
            message = "한 번에 최대 50개를 선택하세요. 기존 선택은 유지됩니다."
        } else if (uris.isNotEmpty()) scope.launch {
            busy = true
            message = "백업 내용을 확인하고 있습니다. 큰 파일은 시간이 걸릴 수 있습니다."
            try {
                val filesToCheck = uris.distinct()
                val valid = withContext(Dispatchers.IO) {
                    filesToCheck.mapNotNull { uri ->
                        try {
                            BackupCatalog.retain(context, uri)
                            BackupCatalog.preview(context, uri, all)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { null }
                    }
                }
                if (valid.isEmpty()) {
                    message = "선택한 백업을 읽을 수 없습니다. 파일과 권한을 확인하세요." +
                        if (previews.isEmpty()) "" else " 이전 복원 후보를 유지합니다."
                } else {
                    val choices = valid.distinctBy { it.digest }.filterNot {
                        it.similar || BackupCatalog.recordedImport(context, it.digest) != null
                    }.map { it.uri }.toSet()
                    previews = valid
                    restoreSelected = if (valid.size == filesToCheck.size) choices else emptySet()
                    val skipped = filesToCheck.size - valid.size
                    message = if (skipped > 0) "읽지 못한 파일 ${skipped}개를 제외했습니다. 검사된 여행 ${valid.size}개 중 복원할 항목을 직접 선택하세요."
                        else "복원할 여행을 확인하세요. JSON은 사진 원본을 포함하지 않습니다. 중복 표시된 항목을 선택하면 새 여행으로 복원합니다."
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "백업을 읽을 수 없습니다. 파일이 손상됐거나 접근할 수 없습니다. 원본 ZIP 또는 JSON을 다시 선택하세요." }
            finally { busy = false }
        }
    }
    LaunchedEffect(busy, message.isNotBlank()) {
        if (busy || message.isNotBlank()) list.scrollToItem(0)
    }
    RecoveryDialog("백업·복원·휴지통", onDismiss, list) {
        item(key = "tabs") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LibrarySections(page,busy) {
                    page = it
                    message = ""
                    scope.launch { list.scrollToItem(0) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message,style = MaterialTheme.typography.bodySmall)
                if (verifying != null) TextButton({ verifying?.cancel() }) { Text("검사 취소") }
            }
        }
        if (failed) item {
            Text("여행 목록을 불러올 수 없습니다. 기록은 삭제되지 않았습니다.")
            TextButton({ restart++ }) { Text("다시 시도") }
        } else if (records == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else when (page) {
            LibrarySection.BACKUP -> {
                item(key = "selection") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (all.none { it.id !in trash }) {
                        Text(if (trash.isEmpty()) "백업할 여행이 없습니다. 저장한 파일이 있다면 복원에서 불러오세요."
                            else "모든 여행이 휴지통에 있습니다. 되살린 뒤 백업하세요.")
                    }
                    AutomaticBackupSettings(::listParts)
                    Text("사진 포함 백업은 선택한 폴더에 여행별 ZIP으로 저장합니다. 완료된 여행부터 백업 날짜가 기록됩니다.")
                    FlowRow { TextButton(onClick = { selected = all.filterNot { it.id in trash }.map { it.id }.toSet() }) { Text("전체 선택") }; TextButton(onClick = { selected = emptySet() }) { Text("해제") } }
                    Text("저장 시 검증한 파일도 옮기거나 삭제하면 복원할 수 없습니다. 아래 검사는 최근 백업과 사진 원본을 다시 읽습니다. 클라우드 파일은 데이터가 사용될 수 있습니다.",
                        style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy && all.any { it.id !in trash }, onClick = {
                        busy = true
                        checks = emptyMap()
                        verifying = scope.launch {
                            try {
                                val active = all.filterNot { it.id in trash }
                                val results = linkedMapOf<String, BackupCheck>()
                                for ((i,row) in active.withIndex()) {
                                    ensureActive()
                                    message = "원본과 최근 백업 검사 · ${i+1} / ${active.size}"
                                    results[row.id] = try {
                                        val trip = requireNotNull(repo.getTripById(row.id))
                                        BackupCatalog.inspect(context, trip)
                                    } catch (e: CancellationException) { throw e }
                                      catch (_: Exception) { BackupCheck.UNKNOWN }
                                }
                                ensureActive()
                                checks = results
                                selected = results.filterValues { it != BackupCheck.CURRENT }.keys
                                val missing = results.values.count { it == BackupCheck.DESTINATION || it == BackupCheck.UNKNOWN }
                                message = "백업이 필요한 여행 ${selected.size}개 선택 · 파일이나 권한 확인 필요 ${missing}개"
                            } catch (e: CancellationException) { message = "검사 취소 · 기존 선택을 유지했습니다."; throw e }
                            finally { busy = false; verifying = null }
                        }
                    }) { Text("미백업 · 변경 · 미검증 여행만 선택") }
                } }
                items(all.filterNot { it.id in trash }, key = { "trip-"+it.id }) { trip ->
                    Row {
                        Checkbox(checked = trip.id in selected, onCheckedChange = { selected = if (it) selected + trip.id else selected - trip.id })
                        Column(Modifier.weight(1f)) {
                            Text(copyTitle(trip)); Text("${trip.startDateIso} ~ ${trip.endDateIso} · 미디어 ${trip.totalMediaCount}개", style = MaterialTheme.typography.bodySmall)
                            val receipt by produceState("백업 상태 확인 중", trip, finished) {
                                value = withContext(Dispatchers.IO) {
                                    try {
                                        val full = if (BackupCatalog.lastBackup(context,trip.id)>0) repo.getTripById(trip.id) else null
                                        BackupCatalog.status(context,trip.id,full)
                                    } catch (e: CancellationException) { throw e }
                                      catch (_: Exception) { "백업 상태를 확인할 수 없습니다." }
                                }
                            }
                            Text(receipt, style = MaterialTheme.typography.bodySmall)
                            val copies by produceState(emptyList<BackupReceipt>(), trip.id, finished) {
                                value = withContext(Dispatchers.IO) { BackupCatalog.history(context,trip.id) }
                            }
                            copies.firstOrNull()?.let { last ->
                                Text("최근 검증본 · 미디어 "+last.photos+"개 · "+android.text.format.Formatter.formatFileSize(context,last.bytes),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (copies.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                                versions = trip.title to copies
                            }) { Text("이전 백업 ${copies.size}개 · 검사와 복원") }
                            checks[trip.id]?.let { result ->
                                if (result == BackupCheck.ORIGINAL) TextButton(onClick = {
                                    onDismiss()
                                    onOpenTrip(trip.id)
                                }) { Text("일기에서 원본 연결 확인") }
                                Text("최근 검사 · ${result.text}", style = MaterialTheme.typography.bodySmall,
                                    color = if (result == BackupCheck.CURRENT) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                item(key = "save") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(selected.isNotEmpty()) {
                        val size by produceState<String?>(null,selected,tasks.count { !it.active }){
                            val ids=selected
                            value=withContext(Dispatchers.IO){
                                var total=0L
                                var unknown=0
                                var missing=0
                                var large=false
                                for(id in ids) {
                                    val trip=repo.getTripById(id) ?: continue
                                    var journey=0L
                                    for(media in TripMediaFiles.resolve(context,trip).allMedia()){
                                        ensureActive()
                                        val bytes=runCatching { context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(media.contentUriString),"r")?.use { it.length } }.getOrNull()
                                        if(bytes==null || bytes==0L) missing++ else if(bytes<0) unknown++
                                        else {journey+=bytes; if(bytes>TripMediaFiles.MAX_FILE_BYTES) large=true}
                                    }
                                    total+=journey
                                    if(journey>TripMediaFiles.MAX_TOTAL_BYTES) large=true
                                }
                                "크기를 확인한 원본만 약 "+android.text.format.Formatter.formatFileSize(context,total)+
                                    (if(missing>0) " · 용량 추정 제외 ${missing}개 (백업 검증과 별도)" else "")+
                                    (if(unknown>0) " · 크기 미확인 ${unknown}개" else "")+
                                    (if(large) "\nZIP 한도를 넘는 여행은 분할 백업을 이용하세요." else "")
                            }
                        }
                        Text(size ?: "필요한 용량을 확인하고 있습니다.")
                    }
                    Button(enabled = selected.isNotEmpty() && !busy, onClick = { folder.launch(null) }) { Text("${selected.size}개 여행 사진 포함 백업") }
                    Text("대용량 분할 백업",style=MaterialTheme.typography.titleMedium)
                    Text("여행당 32 GiB까지 지원합니다. 같은 폴더에 다시 백업하면 검증한 조각은 재사용합니다. 전용 폴더를 선택하고 목록과 조각을 함께 보관하세요. 원본 위치 정보가 포함되며 암호화되지 않습니다.",style=MaterialTheme.typography.bodySmall)
                    FilledTonalButton({partsFolder.launch(null)},enabled=selected.isNotEmpty() && !busy) { Text("분할 백업") }
                    OutlinedButton(enabled = selected.isNotEmpty() && !busy, onClick = { submit(TravelTask(kind = "KEEP", label = "선택 여행 사진 보관", trips = selected.toList())) }) { Text("선택한 여행 사진 모두 보관") }
                    OutlinedButton(enabled = selected.isNotEmpty() && !busy, onClick = { submit(TravelTask(kind = "VERIFY", label = "사진 연결 검사", trips = selected.toList())) }) { Text("사진 연결 검사") }
                } }
            }
            LibrarySection.RESTORE -> {
                item(key = "restore") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("파일을 검사한 뒤 새 여행으로 복원합니다. 기존 여행은 그대로 유지합니다.")
                    Button(enabled = !busy, onClick = { files.launch(arrayOf("application/json", "application/zip", "application/x-zip-compressed", "application/octet-stream")) }) { Text("ZIP · JSON 검사 및 복원") }
                    previews.forEach { preview -> Row {
                        Checkbox(checked = preview.uri in restoreSelected, onCheckedChange = { restoreSelected = if (it) restoreSelected + preview.uri else restoreSelected - preview.uri })
                        Column(Modifier.weight(1f)) {
                            if (preview.movieDrafts > 0) Text("저장한 영상 편집본 ${preview.movieDrafts}개 포함")
                            Text(preview.title); Text("${preview.start} ~ ${preview.end}\n미디어 ${preview.photos}개 · ${if (preview.containsMedia) "원본 무결성 확인" else "기록만 포함"}")
                            if (preview.similar || BackupCatalog.recordedImport(context, preview.digest) != null) Text("같거나 비슷한 여행이 있습니다.", color = MaterialTheme.colorScheme.error)
                        }
                    } }
                    val required = previews.filter { it.uri in restoreSelected }.sumOf { it.mediaBytes }
                    val free by produceState(0L,required) { value=withContext(Dispatchers.IO){context.filesDir.usableSpace} }
                    val tooLarge=required>0 && free>0 && required+33554432L>free
                    if (tooLarge) Text("복원 공간이 부족합니다. 선택한 여행 수를 줄이거나 기기 저장 공간을 확보하세요.",color=MaterialTheme.colorScheme.error)
                    if (previews.isNotEmpty()) Button(enabled = restoreSelected.isNotEmpty() && !busy && !tooLarge, onClick = {
                        val chosen = previews.filter { it.uri in restoreSelected }
                        submit(TravelTask(kind = "RESTORE", label = "여행 복원", uris = chosen.map { it.uri }, options = chosen.associate { it.uri to it.digest } + ("allowDuplicate" to "true")))
                        previews = emptyList(); restoreSelected = emptySet()
                    }) { Text("선택한 ${restoreSelected.size}개 여행 복원") }
                    HorizontalDivider()
                    Text("분할 백업은 목록과 조각이 함께 들어 있는 폴더를 선택하세요.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton({readFolder.launch(null)},enabled=!busy) { Text("폴더 복원") }
                } }
                items(parts, key = { "part-"+it.name }) { item ->
                    OutlinedButton({selectedCopy=item},Modifier.fillMaxWidth(),enabled=!busy) {
                        Text(item.title+"\n"+android.text.format.Formatter.formatFileSize(context,item.size)+" · "+item.name.take(12))
                    }
                    TextButton(enabled=!busy,onClick={
                        val tree=source ?: return@TextButton
                        busy=true
                        message="분할 백업 검사 중"
                        verifying=scope.launch {
                            try {
                                FolderArchive(context,tree).verify(item.name) { n,total ->
                                    withContext(Dispatchers.Main) { message="검사 중 · $n / $total" }
                                }
                                message="${item.title} · 미디어 ${item.photos}개와 모든 조각을 확인했습니다."
                            } catch(e:CancellationException){message="검사를 중단했습니다.";throw e}
                            catch(e:Exception){message="백업을 검사하지 못했습니다. 파일과 읽기 권한을 확인하세요."}
                            finally {busy=false;verifying=null}
                        }
                    }) {Text("복원 없이 무결성 검사")}
                }
            }
            LibrarySection.TRASH -> {
                item {
                    Text(if (trash.isEmpty()) "휴지통이 비어 있습니다." else "여행 ${trash.size}개 · 기록과 앱 보관 사진을 유지하고 있습니다.")
                    Text("되살리면 서재로 돌아갑니다. 영구 삭제하면 앱에 보관한 사진도 삭제됩니다.",
                        style = MaterialTheme.typography.bodySmall)
                }
                items(all.filter { it.id in trash }, key = { "trash-"+it.id }) { trip -> Column {
                    Text(copyTitle(trip))
                    FlowRow { TextButton(enabled = !busy, onClick = { TripTrash.restore(context, trip.id); trash = TripTrash.ids(context) }) { Text("되살리기") }
                        TextButton(enabled = !busy && tasks.none { it.active && trip.id in it.trips }, onClick = { deleting = trip.id }) { Text("영구 삭제") } }
                } }
            }
        }
    }
    deleting?.let { id -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("영구 삭제할까요?") }, text = { Text("이 여행과 앱에 보관한 사진을 복구할 수 없습니다. 갤러리 원본과 외부 백업은 유지됩니다.") },
        confirmButton = { TextButton(onClick = { deleting = null; busy = true
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    TripPurge.remove(context, id)
                    trash = TripTrash.ids(context)
                } catch (e: Exception) { message = e.message ?: "삭제 상태를 확인하세요." }
                finally { busy = false }
        } }) { Text("영구 삭제") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } }) }
}
