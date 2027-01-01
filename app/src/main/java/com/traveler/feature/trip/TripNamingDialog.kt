package com.traveler.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.traveler.core.model.Trip
import com.traveler.core.model.TripNaming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TripNamingDialog(
    trip: Trip, creating: Boolean = false, onClose: () -> Unit,
    onSave: suspend (String, String?, Boolean) -> Unit
) {
    val facts by produceState<TripNaming?>(null, trip) {
        value = withContext(Dispatchers.Default) { TripNaming.from(trip) }
    }
    var title by rememberSaveable(trip.id) { mutableStateOf(trip.title) }
    var manual by rememberSaveable(trip.id) { mutableStateOf(trip.bookEdits.tripSubtitle) }
    var en by rememberSaveable(trip.id) { mutableStateOf(trip.bookEdits.subtitleEnglish) }
    var page by rememberSaveable(trip.id) { mutableIntStateOf(0) }
    val preview = manual ?: facts?.subtitle(title, en).orEmpty()
    val ideas = remember(facts, en, page) { facts?.suggestions(en, page).orEmpty() }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val pine = Color(0xFF174D44)
    val paper = Color(0xFFFAF8F2)
    val ink = Color(0xFF1A342F)
    val muted = Color(0xFF536B64)
    val valid = title.isNotBlank() && (title.trim().length <= 100 || title.trim() == trip.title.trim())
    val subtitleValid = manual?.trim()?.let { it.length <= 100 || it == trip.bookEdits.tripSubtitle?.trim() } ?: true
    val host = androidx.compose.ui.platform.LocalView.current
    val bars = remember(host, androidx.compose.ui.platform.LocalConfiguration.current) {
        androidx.core.view.ViewCompat.getRootWindowInsets(host)?.getInsets(
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
    }
    val safeArea = WindowInsets(bars?.left ?: 0, bars?.top ?: 0, bars?.right ?: 0, bars?.bottom ?: 0)
    Dialog(onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        val focus = LocalFocusManager.current
        Surface(Modifier.widthIn(max = 570.dp).fillMaxSize().imePadding(), color = paper, contentColor = ink) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.union(safeArea))) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose, enabled = !busy) { Text(if (creating) "건너뛰기" else "취소", color = muted) }
                    Text("여행 제목", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Button(enabled = valid && subtitleValid && !busy && facts != null, colors = ButtonDefaults.buttonColors(containerColor = pine),
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    onSave(title.trim(), manual?.trim(), en)
                                    onClose()
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { error = "저장하지 못했어요. 다시 시도해 주세요."; busy = false }
                            }
                        }) { Text(if (busy) "저장 중" else "저장") }
                }
                error?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = Color(0xFF922C24)) }
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.fillMaxWidth().background(pine, RoundedCornerShape(18.dp)).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${trip.startDateIso}   —   ${trip.endDateIso}", color = Color(0xFFEBC696),
                            style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
                        Text(title.ifBlank { "여행 제목" }, color = paper, fontFamily = FontFamily.Serif,
                            fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium)
                        if (preview.isNotBlank()) Text(preview, color = Color(0xFFD8E7DF), fontSize = 14.sp)
                    }
                    val field = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = ink, unfocusedTextColor = ink, cursorColor = pine,
                        focusedBorderColor = pine, unfocusedBorderColor = Color(0xFF9CAFA7),
                        focusedLabelColor = pine, unfocusedLabelColor = muted)
                    OutlinedTextField(title, { title = it },
                        Modifier.fillMaxWidth().testTag("tripTitle"), singleLine = true, enabled = !busy,
                        colors = field, label = { Text(if (title.trim().length > 100 && !valid) "제목은 100자까지 입력하세요" else "제목") }, isError = !valid)
                    OutlinedTextField(preview, { manual = it },
                        Modifier.fillMaxWidth().testTag("tripSubtitle"), singleLine = true, enabled = !busy && facts != null,
                        colors = field, isError = !subtitleValid, label = { Text(if (!subtitleValid) "부제는 100자까지 입력하세요" else if (manual == null) "부제 · 자동" else "부제 · 직접 입력") })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !busy && manual != null, onClick = { manual = null }) {
                            Text("자동 생성", color = if (manual == null) muted else pine)
                        }
                        TextButton(enabled = !busy, onClick = { manual = "" }) { Text("부제 숨기기", color = pine) }
                    }
                    HorizontalDivider(color = Color(0xFFD5DDD6))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("제목 추천", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        listOf(false, true).forEach { english ->
                            val active = en == english
                            TextButton(enabled = !busy, onClick = { en = english; page = 0 },
                                colors = ButtonDefaults.textButtonColors(containerColor = if (active) pine else Color.Transparent)) {
                                Text(if (english) "English" else "한국어", color = if (active) paper else pine)
                            }
                        }
                    }
                    if (facts == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    ideas.forEachIndexed { index, idea ->
                        val active = title == idea.title
                        Row(Modifier.fillMaxWidth().background(if (active) Color(0xFFD1E6DD) else Color(0xFFF0EFE7),
                            RoundedCornerShape(12.dp)).testTag("idea$index").clickable(enabled = !busy) {
                                focus.clearFocus()
                                title = idea.title
                                scope.launch { scroll.animateScrollTo(0) }
                            }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(idea.style, Modifier.width(66.dp), fontSize = 12.sp, color = muted)
                            Text(idea.title, Modifier.weight(1f), color = ink, fontSize = 16.sp, lineHeight = 22.sp)
                            if (active) Text("✓", color = pine)
                        }
                    }
                    OutlinedButton(onClick = { page = (page + 1) % 3 }, enabled = !busy && ideas.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                        Text("다른 추천 보기   ${page + 1} / 3", color = pine)
                    }
                }
            }
        }
    }
}
