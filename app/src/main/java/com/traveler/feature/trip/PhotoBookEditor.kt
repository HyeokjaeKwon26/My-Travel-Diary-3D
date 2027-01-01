package com.traveler.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.traveler.core.model.BookEdits
import com.traveler.core.model.ChapterEdit
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PhotoBookEditor(book: PhotoBook, chapter: BookChapter,
                            onSave: suspend ((BookEdits) -> BookEdits) -> Unit, draftLanguage:Writing?=null, onClose: () -> Unit) {
    val initial = book.trip.bookEdits
    var coverTab by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var cover by rememberSaveable { mutableStateOf(initial.coverId) }
    var heading by rememberSaveable { mutableStateOf(chapter.edit.title) }
    var note by rememberSaveable { mutableStateOf(chapter.edit.note) }
    var manual by rememberSaveable { mutableStateOf(chapter.edit.photoIds != null) }
    var picks by rememberSaveable { mutableStateOf(ArrayList(chapter.spread.map { it.id })) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val edit = ChapterEdit(heading.trim(), note.trim(), if (manual) picks.toList() else null)
    val changed = edit != chapter.edit || title.trim() != initial.title || cover != initial.coverId
    fun close() { if (!busy) { if (changed) confirmExit = true else onClose() } }
    val mediaById = remember(book) { book.chapters.flatMap { it.media }.associateBy { it.id } }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = paper, contentColor = ink) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::close, enabled = !busy) { Text("닫기") }
                    Text("사진책 편집", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Button(enabled = changed && !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                onSave { current ->
                                    var next = current
                                    if (title.trim() != initial.title) next = next.copy(title = title.trim())
                                    if (cover != initial.coverId) next = next.copy(coverId = cover)
                                    if (edit != chapter.edit) next = next.withChapter(chapter.key, edit)
                                    next
                                }
                                onClose()
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (failure: Exception) { error = failure.message ?: "저장할 수 없습니다."; busy = false }
                        }
                    }) { Text("저장") }
                }
                TabRow(selectedTabIndex = if (coverTab) 1 else 0, containerColor = paper) {
                    Tab(selected = !coverTab, onClick = { coverTab = false }, text = { Text("이 장") })
                    Tab(selected = coverTab, onClick = { coverTab = true }, text = { Text("표지") })
                }
                key(coverTab) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (coverTab) {
                            OutlinedTextField(title, { if (it.length <= 80) title = it }, Modifier.fillMaxWidth(),
                                label = { Text("사진책 제목") }, placeholder = { Text(book.trip.title) }, singleLine = true)
                            (mediaById[cover] ?: book.chapters.mapNotNull { it.spread.firstOrNull() }
                                .maxByOrNull(com.traveler.core.media.RepresentativeMediaSelector::scorePhoto))?.let {
                                BookImage(it, Modifier.fillMaxWidth().height(190.dp).clip(MaterialTheme.shapes.medium))
                            }
                            Button(enabled = mediaById.isNotEmpty(), onClick = { picker = true }) { Text("표지 사진 고르기") }
                            if (cover != null) TextButton(onClick = { cover = null }) { Text("표지 사진 자동 선택") }
                        } else {
                            Text(chapter.dateLabel, color = fern, style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(heading, { if (it.length <= 80) heading = it }, Modifier.fillMaxWidth(),
                                label = { Text("장 제목") }, placeholder = { Text(chapter.dateLabel) }, singleLine = true)
                            OutlinedTextField(note, { if (it.length <= 240) note = it }, Modifier.fillMaxWidth(),
                                label = { Text("이 날의 이야기") }, supportingText = { Text("${note.length} / 240") },
                                minLines = 2, maxLines = 5)
                            EntryDraft(book,chapter,note,draftLanguage) { note=it }
                            Text("사진 순서", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            picks.mapNotNull(mediaById::get).forEachIndexed { index, m ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BookImage(m, Modifier.size(48.dp).clip(MaterialTheme.shapes.small))
                                    Text("${index + 1}. ${m.fileName}", Modifier.weight(1f).padding(horizontal = 8.dp),
                                        maxLines = 2, style = MaterialTheme.typography.bodySmall)
                                    if (index > 0) TextButton(onClick = {
                                        manual = true
                                        picks = ArrayList(picks).apply { add(index - 1, removeAt(index)) }
                                    }) { Text("앞으로") }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(enabled = chapter.media.isNotEmpty(), onClick = { picker = true }) { Text("사진 고르기") }
                                if (manual) TextButton(onClick = {
                                    manual = false
                                    picks = ArrayList(PhotoBook.automaticSpread(chapter.media).map { it.id })
                                }) { Text("자동 선택") }
                            }
                        }
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (picker) {
        val media = if (coverTab) remember(book) { book.chapters.flatMap { it.media } } else chapter.media
        BookPhotoPicker(media, if (coverTab) listOfNotNull(cover) else picks, if (coverTab) 1 else 3,
            onCancel = { picker = false }) { selection ->
            if (coverTab) cover = selection.firstOrNull()
            else { manual = true; picks = ArrayList(selection) }
            picker = false
        }
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text("편집을 마칠까요?") },
        text = { Text("저장하지 않은 변경사항이 있습니다.") },
        confirmButton = { TextButton(onClick = onClose) { Text("변경 취소") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("계속 편집") } })
}

@Composable
internal fun BookPhotoPicker(media: List<MediaItem>, initial: List<String>, limit: Int,
                            onCancel: () -> Unit, onDone: (List<String>) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(ArrayList(initial)) }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = paper, contentColor = ink) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text("취소") }
                    Text(if (limit == 1) "표지 사진" else "사진 ${selected.size} / $limit", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { onDone(selected) }) { Text("선택 완료") }
                }
                Text(if (limit == 1) "서재와 사진책에 쓸 표지를 고르세요. 선택을 풀면 자동으로 고릅니다." else "고른 순서대로 실립니다. 첫 번째 사진은 크게 보입니다.",
                    Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                LazyVerticalGrid(GridCells.Adaptive(98.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(media, key = { it.id }) { m ->
                        val position = selected.indexOf(m.id)
                        val enabled = limit == 1 || position >= 0 || selected.size < limit
                        Box(Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.small).clickable(enabled = enabled) {
                            selected = ArrayList(when {
                                position >= 0 -> selected - m.id
                                limit == 1 -> listOf(m.id)
                                else -> selected + m.id
                            })
                        }.semantics { contentDescription = m.fileName + if (position >= 0) " · 선택 ${position + 1}" else "" }) {
                            BookImage(m, Modifier.fillMaxSize(), decorative = true)
                            if (!enabled) Box(Modifier.fillMaxSize().background(ink.copy(alpha = .48f)))
                            if (position >= 0) Surface(Modifier.align(Alignment.TopEnd).padding(4.dp),
                                shape = MaterialTheme.shapes.small, color = fern, contentColor = Color.White) {
                                Text("${position + 1}", Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
