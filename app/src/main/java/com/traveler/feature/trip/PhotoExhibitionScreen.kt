package com.traveler.feature.trip

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.traveler.core.media.BackupCatalog
import com.traveler.core.tasks.TravelTask
import com.traveler.core.tasks.TravelTasks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun PhotoExhibitionScreen(book: PhotoBook, index: Int, onClose: () -> Unit) {
    ExhibitionDialog(book.chapters, index, listOf(book.trip.id), onClose, book = book)
}

@Composable
internal fun ExhibitionDialog(source: List<BookChapter>, index: Int, tripIds: List<String>, onClose: () -> Unit,
                              book: PhotoBook? = null, collectionTitle: String = "") {
    val context = LocalContext.current
    var one by rememberSaveable { mutableStateOf(false) }
    var writing by rememberSaveable { mutableStateOf(true) }
    var dates by rememberSaveable { mutableStateOf(false) }
    var places by rememberSaveable { mutableStateOf(false) }
    var music by rememberSaveable { mutableStateOf(true) }
    var selectedScore by rememberSaveable { mutableStateOf(PhotoExhibition.Score.WINDOW.name) }
    val score = PhotoExhibition.Score.valueOf(selectedScore)
    var viewing by rememberSaveable { mutableStateOf(false) }
    var cached by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf("") }
    var taskId by rememberSaveable { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    val tasks by TravelTasks.state.collectAsState()
    val task = tasks.firstOrNull { it.id == taskId }
    val size = PhotoExhibition.MAX_CHAPTERS
    val start = index / size * size
    val end = minOf(start + size, source.size)
    val chapters = if (one) listOf(source[index]) else source.subList(start, end)
    val options = ExhibitionOptions(writing, places, dates)
    val frames = remember(book, chapters, collectionTitle, options) {
        if (book == null) PhotoExhibition.collectionFrames(collectionTitle, chapters, options)
        else PhotoExhibition.frames(book, chapters, options)
    }
    val file = cached?.let(::File)?.takeIf(File::isFile)
    fun configure() { viewing = false; cached = null; error = ""; taskId = null }
    LaunchedEffect(viewing, frames) {
        if (!viewing || file != null) return@LaunchedEffect
        try {
            progress = 0
            val prepared = withContext(Dispatchers.IO) {
                PhotoExhibition.render(context, frames, music, score) { progress = it }
            }
            cached = prepared.absolutePath
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { viewing = false; error = e.message ?: "사진전을 만들 수 없습니다." }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null && file != null) runCatching {
            BackupCatalog.retain(context, uri, write = true)
            taskId = TravelTasks.enqueue(context, TravelTask(kind = "EXHIBITION", label = "사진전 HTML 저장",
                trips = tripIds, destination = uri.toString(), options = mapOf(
                    "writing" to writing.toString(), "places" to places.toString(), "dates" to dates.toString(),
                    "chapters" to chapters.joinToString(",") { it.key }, "preview" to file.parentFile!!.name)))
        }.onFailure { error = it.message ?: "저장을 시작할 수 없습니다." }
    }
    if (!viewing) {
        AlertDialog(onDismissRequest = onClose, title = { Text("여행 사진전") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (book != null && source.size > 1) {
                    FilterChip(!one, onClick = { one = false }, label = { Text(if (end - start == source.size) "사진책 전체" else "${start + 1}–${end}장") })
                    FilterChip(one, onClick = { one = true }, label = { Text("보고 있는 장만") })
                }
                ExhibitionOption(if (book == null) "모음집 제목·직접 쓴 글" else "사진책 제목·직접 쓴 글", writing) { writing = it }
                ExhibitionOption("방문 장소명", places) { places = it }
                ExhibitionOption("촬영 일정 날짜", dates) { dates = it }
                ExhibitionOption("배경음악", music) { music = it }
                if (music) {
                    ScorePicker(score) { selectedScore = it.name }
                    Text("자동 상영을 누르면 음악이 시작됩니다. 저장한 HTML에도 선택한 한 곡이 포함됩니다.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("표지 포함 ${frames.size}개 장면 · 미리본 그대로 HTML 파일 한 개에 저장합니다.",
                    style = MaterialTheme.typography.bodySmall)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { TextButton(onClick = { error = ""; viewing = true }) { Text("사진전 열기") } },
            dismissButton = { TextButton(onClick = onClose) { Text("닫기") } })
        return
    }
    val night = Color(0xff14211d)
    val cream = Color(0xfff5f1e5)
    Dialog(onDismissRequest = { configure() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(night)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { configure() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "사진전 설정", tint = cream) }
                Spacer(Modifier.weight(1f))
                TextButton(enabled = file != null && task?.active != true,
                    onClick = { picker.launch("여행-사진전.html") }) { Text("HTML 저장", color = cream) }
                TextButton(enabled = file != null, onClick = {
                    if (file != null) runCatching {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val send = Intent(Intent.ACTION_SEND).setType("text/html").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        send.clipData = ClipData.newRawUri("사진전", uri)
                        context.startActivity(Intent.createChooser(send, "사진전 파일 공유"))
                    }.onFailure { error = it.message ?: "공유할 수 없습니다." }
                }) { Text("파일 공유", color = cream) }
            }
            if (file == null) {
                LinearProgressIndicator(progress = { progress.toFloat() / frames.size }, modifier = Modifier.fillMaxWidth())
                Text("사진전 준비 중 · $progress / ${frames.size}", Modifier.padding(16.dp), color = cream)
            } else ExhibitionViewer(file, Modifier.weight(1f).fillMaxWidth())
            val status = if (task?.status == "DONE") "사진전 HTML을 저장했습니다." else task?.message.orEmpty()
            if (error.isNotEmpty() || status.isNotEmpty()) Text(error.ifEmpty { status },
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = cream, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ScorePicker(score: PhotoExhibition.Score, select: (PhotoExhibition.Score) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(playing, score, lifecycle) {
        val player = if (playing) runCatching { android.media.MediaPlayer.create(context, score.raw) }.getOrNull() else null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) playing = false
        }
        if (playing) {
            lifecycle.addObserver(observer)
            if (player == null) { failed = true; playing = false }
            else {
                player.setOnCompletionListener { playing = false }
                player.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
                player.setVolume(.55f, .55f)
                player.start()
            }
        }
        onDispose {
            lifecycle.removeObserver(observer)
            player?.release()
        }
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).padding(10.dp)) {
        PhotoExhibition.Score.entries.forEach { item ->
            Row(Modifier.fillMaxWidth().toggleable(score == item, role = Role.RadioButton) {
                failed = false
                select(item)
            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(score == item, onClick = null)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall)
                    Text(if (item == PhotoExhibition.Score.WINDOW) "Gemini 연주곡 · 2분 23초" else "피아노 · 1분 20초",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        TextButton(onClick = { failed = false; playing = !playing }) {
            Text(if (playing) "미리듣기 정지" else "미리듣기")
        }
        if (failed) Text("음악을 재생할 수 없습니다.", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun ExhibitionOption(label: String, selected: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(selected, onCheckedChange = null)
        Text(label, Modifier.padding(start = 10.dp))
    }
}

@Composable
internal fun ExhibitionViewer(file: File, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val web = remember(context, file) { galleryView(context, file) }
    DisposableEffect(web, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                web.evaluateJavascript("window.dispatchEvent(new Event('pagehide'))", null)
                web.onPause()
            } else if (event == Lifecycle.Event.ON_RESUME) web.onResume()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(factory = { web }, modifier = modifier, onRelease = { it.destroy() }, update = {})
}

@Suppress("SetJavaScriptEnabled")
private fun galleryView(context: Context, file: File): WebView = WebView(context).apply {
    val document = "https://appassets.androidplatform.net/exhibition"
    setBackgroundColor(android.graphics.Color.rgb(20, 33, 29))
    settings.javaScriptEnabled = true
    settings.useWideViewPort = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.blockNetworkLoads = true
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
            if (request.isForMainFrame && request.url.toString() == document && file.isFile)
                WebResourceResponse("text/html", "utf-8", file.inputStream())
            else WebResourceResponse("text/plain", "utf-8", null)
    }
    loadUrl(document)
}
