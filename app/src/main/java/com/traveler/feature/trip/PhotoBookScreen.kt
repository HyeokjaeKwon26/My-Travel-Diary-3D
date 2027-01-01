package com.traveler.feature.trip

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.traveler.core.media.BackupCatalog
import com.traveler.core.model.MediaItem
import com.traveler.core.model.BookEdits
import com.traveler.core.tasks.TravelTask
import com.traveler.core.tasks.TravelTasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val paper = Color(0xFFF9F7F0)
internal val ink = Color(0xFF1B332B)
internal val fern = Color(0xFF3D6555)
private val rust = Color(0xFF9C4D30)

@Composable
internal fun PhotoBookButton(book: PhotoBook, onClick: () -> Unit) {
    Surface(onClick = onClick, color = com.traveler.feature.map.Atlas.pine, contentColor = paper, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 78.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(7.dp).height(78.dp).background(com.traveler.feature.map.Atlas.deep))
            Spacer(Modifier.width(2.dp).height(78.dp).background(com.traveler.feature.map.Atlas.brass))
            book.cover?.let { BookImage(it, Modifier.size(78.dp), decorative = true) }
                ?: Icon(Icons.Default.CollectionsBookmark, null, Modifier.padding(18.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("여행 사진책", style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
                Text(book.trip.bookEdits.title.ifBlank { "기록이 담긴 장 ${book.chapters.size}개" }, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(end = 16.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoBookScreen(book: PhotoBook, initialChapter: String? = null, onBack: () -> Unit, onDiary: (BookChapter) -> Unit,
                            onMedia: (MediaItem) -> Unit, onSave: suspend ((BookEdits) -> BookEdits) -> Unit) {
    BackHandler(onBack = onBack)
    val chapters = book.chapters
    val context = LocalContext.current
    val bookmarks = remember(context) { context.getSharedPreferences("photo_book_reading", 0) }
    val start = remember(book) {
        val saved = initialChapter ?: bookmarks.getString(book.trip.id, null)
        chapters.indexOfFirst { it.key == saved }.coerceAtLeast(0)
    }
    val pager = rememberPagerState(initialPage = start) { chapters.size }
    LaunchedEffect(book, pager.settledPage) {
        chapters.getOrNull(pager.settledPage)?.let { bookmarks.edit().putString(book.trip.id, it.key).apply() }
    }
    val scope = rememberCoroutineScope()
    var indexOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var exhibitionOpen by rememberSaveable { mutableStateOf(false) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(paper)) {
        Surface(color = paper, contentColor = ink) {
            Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "사진책 닫기") }
                Text(book.title, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { editorOpen = true }) { Text("편집", color = fern) }
                TextButton(onClick = { indexOpen = true }) { Text("목차", color = fern) }
                BookTools(book,{ exportOpen=true },onSave)
            }
        }
        if (book.subtitle.isNotBlank()) Text(book.subtitle, Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            color = fern, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        HorizontalPager(state = pager, key = { chapters[it].key }, modifier = Modifier.fillMaxWidth().weight(1f),
            verticalAlignment = Alignment.Top) { index ->
            val ch = chapters[index]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(ch.dayNumber?.let { "DAY  %02d     /     ${ch.dateLabel}".format(it) } ?: ch.dateLabel,
                    color = rust, style = MaterialTheme.typography.labelLarge, letterSpacing = 1.sp)
                Text(ch.heading, color = ink, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium)
                if (ch.stats.isNotEmpty()) Text(ch.stats, color = fern, style = MaterialTheme.typography.bodyMedium)
                if (ch.edit.note.isNotBlank()) Text(ch.edit.note, color = ink, style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Serif)
                if (ch.spread.isNotEmpty()) {
                    val hero = ch.spread.first()
                    BookImage(hero, Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(1.48f)
                        .clip(RoundedCornerShape(6.dp)).clickable { onMedia(hero) })
                    if (ch.spread.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ch.spread.drop(1).forEach { m ->
                            BookImage(m, Modifier.weight(1f).height(112.dp).clip(RoundedCornerShape(4.dp)).clickable { onMedia(m) })
                        }
                    }
                }
                if (ch.places.any { it != ch.heading }) {
                    HorizontalDivider(color = fern.copy(alpha = .25f))
                    Text("방문한 곳", color = fern, style = MaterialTheme.typography.labelLarge)
                    val otherPlaces = ch.places.filter { it != ch.heading }
                    Text(otherPlaces.take(8).joinToString("  ·  ") + if (otherPlaces.size > 8) "  외 ${otherPlaces.size - 8}곳" else "",
                        color = ink, style = MaterialTheme.typography.bodyLarge)
                }
                if (ch.media.size > ch.spread.size) {
                    Text("전체 사진·동영상 ${ch.media.size}개", color = fern, style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ch.media, key = { it.id }) { m ->
                            BookImage(m, Modifier.size(72.dp).clip(RoundedCornerShape(4.dp)).clickable { onMedia(m) })
                        }
                    }
                }
                OutlinedButton(onClick = { onDiary(ch) }) { Text("일지에서 보기", color = ink) }
            }
        }
        HorizontalDivider(color = fern.copy(alpha = .25f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(enabled = pager.currentPage > 0, onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "이전 장", tint = if (pager.currentPage > 0) ink else Color.Gray)
            }
            Text("${pager.currentPage + 1}  /  ${chapters.size}", color = ink, style = MaterialTheme.typography.labelLarge)
            FilledTonalButton(onClick = { exhibitionOpen = true }) { Text("사진전 상영") }
            IconButton(enabled = pager.currentPage < chapters.lastIndex, onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, "다음 장", tint = if (pager.currentPage < chapters.lastIndex) ink else Color.Gray)
            }
        }
    }
    if (indexOpen) ChapterIndex(chapters, onClose = { indexOpen = false }) { target ->
        indexOpen = false
        scope.launch { pager.scrollToPage(chapters.indexOf(target)) }
    }
    if (exportOpen) PhotoBookExport(book, pager.currentPage) { exportOpen = false }
    if (exhibitionOpen) PhotoExhibitionScreen(book, pager.currentPage) { exhibitionOpen = false }
    if (editorOpen) PhotoBookEditor(book, chapters[pager.currentPage], onSave) { editorOpen = false }
}

@Composable
internal fun BookImage(media: MediaItem, modifier: Modifier, decorative: Boolean = false) {
    Box(modifier.background(Color(0xFFDAE2D9)), contentAlignment = Alignment.Center) {
        if (decorative) {
            var unavailable by remember(media.contentUriString) { mutableStateOf(false) }
            coil.compose.AsyncImage(model = media.contentUriString, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { unavailable = true }, onSuccess = { unavailable = false })
            if (unavailable) Text("미리보기 없음", color = ink, fontSize = 11.sp)
        } else SubcomposeAsyncImage(model = media.contentUriString, contentDescription = media.fileName,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            error = { Box(contentAlignment = Alignment.Center) { Text("미리보기 없음", color = ink, fontSize = 11.sp) } })
        if (media.isVideo && !decorative) Surface(Modifier.align(Alignment.BottomStart).padding(5.dp),
            color = ink, contentColor = paper, shape = RoundedCornerShape(4.dp)) {
            Text("동영상", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ChapterIndex(chapters: List<BookChapter>, onClose: () -> Unit, onSelect: (BookChapter) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val term = com.traveler.feature.home.appliedSearch(query, chapters.size)
    val results by androidx.compose.runtime.key(chapters, term) {
        produceState(if (term.isBlank()) chapters else emptyList(), chapters, term) {
            if (term.isNotBlank()) value = withContext(Dispatchers.Default) { chapters.filter { it.matches(term) } }
        }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("사진책 목차") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("날짜 · 장소 · 파일명 · 이야기") })
            if (results.isEmpty()) Text("일치하는 장이 없습니다.")
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(results, key = { it.key }) { ch ->
                    Column(Modifier.fillMaxWidth().clickable { onSelect(ch) }.padding(vertical = 10.dp)) {
                        Text(ch.dateLabel, style = MaterialTheme.typography.labelMedium, color = fern)
                        if (ch.heading != ch.dateLabel) Text(ch.heading, fontWeight = FontWeight.SemiBold)
                        if (ch.stats.isNotEmpty()) Text(ch.stats, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("닫기") } })
}

@Composable
private fun PhotoBookExport(book: PhotoBook, index: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val size = PhotoBookPdf.CHAPTERS_PER_VOLUME
    val first = index / size * size
    val end = minOf(first + size, book.chapters.size)
    var one by rememberSaveable { mutableStateOf(false) }
    var places by rememberSaveable { mutableStateOf(false) }
    var route by rememberSaveable { mutableStateOf(false) }
    var writing by rememberSaveable { mutableStateOf(true) }
    var message by rememberSaveable { mutableStateOf("") }
    var taskId by rememberSaveable { mutableStateOf<String?>(null) }
    val tasks by TravelTasks.state.collectAsState()
    val task = tasks.firstOrNull { it.id == taskId }
    val selection = if (one) listOf(book.chapters[index]) else book.chapters.subList(first, end)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) runCatching {
            BackupCatalog.retain(context, uri, write = true)
            taskId = TravelTasks.enqueue(context, TravelTask(kind = "PHOTO_BOOK", label = "${book.trip.title} 사진책",
                trips = listOf(book.trip.id), destination = uri.toString(),
                options = mapOf("route" to (places && route).toString(), "places" to places.toString(), "writing" to writing.toString(),
                    "chapters" to selection.joinToString(",") { it.key })))
        }.onFailure { message = it.message ?: "저장을 시작할 수 없습니다." }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("사진책 PDF 저장") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("표지와 장마다 대표 사진·동영상 스틸 최대 3개를 담습니다.")
            if (book.chapters.size > 1) {
                val group = if (book.chapters.size <= size) "사진책 전체" else "현재 묶음 · ${first + 1}–${end}장"
                FilterChip(selected = !one, onClick = { one = false }, label = { Text(group) })
                FilterChip(selected = one, onClick = { one = true }, label = { Text("보고 있는 장만") })
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = places,
                    role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { places = it; if (!it) route=false }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = places, onCheckedChange = null, modifier = Modifier.padding(end=12.dp))
                    Text("방문지 목록 포함")
            }
            if (places) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = route,
                    role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { route=it }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = route, onCheckedChange = null, modifier = Modifier.padding(end=12.dp))
                    Text("여정 요약 지도 추가")
                }
                Text("선택한 장에서 위치가 다른 공개 방문지가 두 곳 이상일 때만 대략적인 지도를 넣습니다.",style=MaterialTheme.typography.bodySmall)
            }
            if (!places && !book.trip.bookEdits.tripSubtitle.isNullOrBlank())
                Text("방문지 목록 포함을 끄면 직접 쓴 부제도 제외합니다.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = writing,
                    role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { writing = it }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = writing, onCheckedChange = null, modifier = Modifier.padding(end=12.dp))
                    Text("여행 제목과 직접 쓴 글 포함")
            }
            if (!places && writing) Text("방문지 목록만 제외됩니다. 제목과 일기 초안에 남은 지명을 빼려면 글 포함도 꺼 주세요.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text("저장 항목 · 사진과 날짜" + (if (places) " · 방문지 목록" else "") +
                (if (places && route) " · 지도" else "") + (if (writing) " · 제목과 일기" else ""))
            Text("선택한 ${selection.size}개 장의 사진으로 표지를 만듭니다. 공유 전에 사진과 글에 개인 정보가 없는지 확인하세요.", style = MaterialTheme.typography.bodySmall)
            if (task != null) {
                if (task.active) LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
                Text(if (task.status == "DONE") "선택한 위치에 PDF를 저장했습니다." else task.message)
            }
            if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton(enabled = task?.active != true, onClick = {
            val title = (if (writing) book.title else "여행 사진책").filter { it.isLetterOrDigit() || it in " -_" }.take(55).trim().ifEmpty { "여행" }
            picker.launch("$title-${selection.first().dateLabel}.pdf")
        }) { Text("저장 위치 선택") }
    }, dismissButton = { TextButton(onClick = onClose) { Text("닫기") } })
}
