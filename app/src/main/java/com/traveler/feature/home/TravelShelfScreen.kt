package com.traveler.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.core.model.Trip
import com.traveler.feature.trip.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable
internal fun TravelShelfScreen(viewModel: HomeViewModel, trips: List<Trip>,
                               close: () -> Unit, open: (String, String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("travel_shelf", 0) }
    var draft by remember {
        mutableStateOf(runCatching { Json.decodeFromString<ShelfDraft>(prefs.getString("draft", null).orEmpty()) }
            .getOrDefault(ShelfDraft()))
    }
    fun save(value: ShelfDraft) {
        draft = value
        prefs.edit().putString("draft", Json.encodeToString(value)).apply()
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var showing by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ShelfFilter.ALL) }
    var year by rememberSaveable { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    val index by produceState<ShelfIndex?>(null, trips, refresh) {
        value = null
        progress = 0
        value = viewModel.shelf(trips) { progress = it }
    }
    val grid = rememberLazyGridState()
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val today = remember { java.time.LocalDate.now() }
    var submitted by remember { mutableIntStateOf(0) }
    val term = appliedSearch(query, index?.days?.size ?: 0, Triple(year,filter,submitted))
    val interpretation = remember(term,today) { MemoryQuery(term,today).interpretation.distinct() }
    val results by androidx.compose.runtime.key(index, term, year, filter, today) {
        produceState(emptyList<ShelfDay>(), index, term, year, filter, today) {
            val catalog = index
            value = withContext(Dispatchers.Default) {
                com.traveler.core.diagnostics.SessionMetrics.measure(com.traveler.core.diagnostics.Operation.SEARCH) {
                    catalog?.search(term, year, filter,today).orEmpty()
                }
            }
        }
    }
    LaunchedEffect(term,year,filter) { grid.scrollToItem(0) }
    var excluded by remember { mutableStateOf(prefs.getStringSet("memory_hidden",emptySet()).orEmpty().toSet()) }
    var showMemories by remember { mutableStateOf(prefs.getBoolean("memory_enabled",true)) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    fun exclude(ids:Set<String>) {
        excluded=ids
        prefs.edit().putStringSet("memory_hidden",ids).apply()
    }
    val memories = remember(index,today,excluded,showMemories) {
        if (showMemories) index?.rediscover(today,excluded).orEmpty() else emptyList()
    }
    if (settingsOpen) {
        AlertDialog(onDismissRequest={settingsOpen=false},title={Text("검색과 추억 추천")},text={
            LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                item {
                    Text("장소:제주 여름 -카페")
                    Text("제목:가족 일기:바다")
                    Text("2025-06-01..2025-06-30")
                    Text("장소·제목·일기를 좁혀 찾거나, 빼고 싶은 단어 앞에 -를 붙이세요.",style=MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("지난 이맘때 추천",Modifier.weight(1f))
                        Switch(showMemories,{ showMemories=it; prefs.edit().putBoolean("memory_enabled",it).apply() })
                    }
                    Text("숨긴 여행은 이 추천에서만 빠집니다. 검색과 서재에는 그대로 남습니다.")
                }
                items(trips.filter { it.id in excluded },key={it.id}) { trip ->
                    TextButton({ exclude(excluded-trip.id) }) { Text("다시 추천 · "+trip.title) }
                }
            }
        },confirmButton={TextButton({settingsOpen=false}){ Text("닫기") }})
    }
    val selected = remember(draft.ids, index) { draft.ids.mapNotNull { index?.byId?.get(it) } }
    val current = draft.copy(ids = selected.map { it.id })
    val limit = PhotoExhibition.MAX_CHAPTERS
    fun back() { if (editing) editing = false else close() }
    BackHandler { back() }
    val catalog = index
    if (catalog == null) {
        Surface(Modifier.fillMaxSize(), color = paper, contentColor = ink) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "서재 닫기") }
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = fern)
                Text("여행을 읽는 중 · $progress / ${trips.size}", Modifier.padding(16.dp))
            }
        }
        return
    }
    Surface(Modifier.fillMaxSize(), color = paper, contentColor = ink) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, if (editing) "서재로" else "서재 닫기") }
                Text(if (editing) "사진전 편집" else "여행 서재", Modifier.weight(1f), fontSize = 23.sp,
                    fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                if (!editing) TextButton(onClick = { editing = true }, enabled = selected.isNotEmpty()) {
                    Text("모음집 ${selected.size}", color = if (selected.isNotEmpty()) fern else Color.Gray)
                } else Text("${selected.size} / $limit", color = fern)
            }
            if (catalog.failed > 0) TextButton(onClick = { refresh++ }) {
                Text("여행 ${catalog.failed}건을 읽지 못했습니다. 다시 시도")
            }
            if (editing) {
                OutlinedTextField(draft.title, { if (it.length <= 80) save(draft.copy(title = it)) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                    label = { Text("모음집 제목") }, placeholder = { Text("나의 여행 모음집") })
                Text("첫 사진이 표지가 됩니다. 이 기기에 순서와 제목을 저장합니다.",
                    Modifier.padding(16.dp, 10.dp), style = MaterialTheme.typography.bodySmall, color = fern)
                LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    itemsIndexed(selected, key = { _, day -> day.id }) { i, day ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            day.chapter.spread.firstOrNull()?.let { BookImage(it, Modifier.size(56.dp).clip(RoundedCornerShape(5.dp)), true) }
                            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Text(day.chapter.dateLabel, style = MaterialTheme.typography.labelSmall, color = fern)
                                Text(day.chapter.heading, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(day.tripTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(enabled = i > 0, onClick = { save(current.move(i, i - 1)) }) {
                                Icon(Icons.Default.KeyboardArrowUp, "${i + 1}번째 위로")
                            }
                            IconButton(enabled = i < selected.lastIndex, onClick = { save(current.move(i, i + 1)) }) {
                                Icon(Icons.Default.KeyboardArrowDown, "${i + 1}번째 아래로")
                            }
                            IconButton(onClick = {
                                save(current.toggle(day.id))
                                if (selected.size == 1) editing = false
                            }) { Icon(Icons.Default.Close, "${i + 1}번째 빼기") }
                        }
                        HorizontalDivider(color = fern.copy(alpha = .18f))
                    }
                }
                Button(onClick = { showing = true }, enabled = selected.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = ink),
                    modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("사진전 상영") }
                if (showing && selected.isNotEmpty()) {
                    ExhibitionDialog(selected.map { it.chapter }, 0, selected.map { it.tripId }.distinct(),
                        onClose = { showing = false }, collectionTitle = draft.title)
                }
            } else {
                fun reset() { query = ""; year = null; filter = ShelfFilter.ALL }
                val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                OutlinedTextField(query, { query = it }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submitted++; keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "검색어 지우기") }
                        else IconButton(onClick = {settingsOpen=true}) { Icon(Icons.Default.Tune,"검색 방법과 추억 추천 설정") }
                    },
                    placeholder = { Text("작년 여름 바다 · 장소 · 글 · 파일명", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    shape = RoundedCornerShape(16.dp))
                if (query.isEmpty() && year==null && filter==ShelfFilter.ALL && memories.isNotEmpty()) {
                    LazyRow(contentPadding=PaddingValues(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(memories, key={it.id}) { day ->
                            Row(Modifier.width(258.dp).clip(RoundedCornerShape(14.dp)).background(fern.copy(alpha=.09f))
                                .clickable { open(day.tripId, day.chapter.key) }.padding(9.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                day.chapter.spread.firstOrNull()?.let { BookImage(it, Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)), true) }
                                Column(Modifier.weight(1f)) {
                                    Text("지난 이맘때  ·  ${day.chapter.dateLabel}", color=fern,style=MaterialTheme.typography.labelSmall)
                                    Text(day.chapter.heading, maxLines=1,overflow=TextOverflow.Ellipsis, fontWeight=FontWeight.SemiBold)
                                    Text(day.tripTitle, maxLines=1, overflow=TextOverflow.Ellipsis, style=MaterialTheme.typography.bodySmall)
                                }
                                IconButton({ exclude(excluded+day.tripId) }) {
                                    Icon(Icons.Default.Close,"이 여행을 지난 이맘때 추천에서 숨기기")
                                }
                            }
                        }
                    }
                } else if (interpretation.isNotEmpty()) {
                    Text(interpretation.joinToString(" · "),color=fern,style=MaterialTheme.typography.labelMedium,
                        modifier=Modifier.padding(horizontal=18.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    item {
                        var expanded by remember { mutableStateOf(false) }
                        Box {
                            FilterChip(selected = year != null, onClick = { expanded = true },
                                label = { Text(year?.let { "${it}년" } ?: "모든 연도") }, trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
                            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                DropdownMenuItem(text = { Text("모든 연도") }, onClick = { year = null; expanded = false })
                                catalog.years.forEach { y ->
                                    DropdownMenuItem(text = { Text("${y}년") }, onClick = {
                                        year = y
                                        if (filter == ShelfFilter.UNDATED) filter = ShelfFilter.ALL
                                        expanded = false
                                    })
                                }
                            }
                        }
                    }
                    items(ShelfFilter.entries) { item ->
                        FilterChip(selected = filter == item, onClick = {
                            filter = item
                            if (item == ShelfFilter.UNDATED) year = null
                        }, label = { Text(item.label) })
                    }
                }
                val summary = remember(results) {
                    "여행 ${results.distinctBy { it.tripId }.size}건  ·  ${results.size}장  ·  미디어 ${results.sumOf { it.mediaCount }}개"
                }
                Text(summary, Modifier.padding(horizontal = 17.dp, vertical = 3.dp), color = fern, style = MaterialTheme.typography.labelMedium)
                if (results.isEmpty()) {
                    Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Text(if (catalog.days.isEmpty()) "사진책에 담긴 기록이 없습니다." else "조건에 맞는 기록이 없습니다.")
                        if (catalog.days.isNotEmpty()) TextButton(onClick = ::reset) { Text("검색 조건 지우기") }
                    }
                } else {
                    LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), state = grid, modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(results, key = { _, day -> day.id },
                            contentType = { i, _ -> if (i == 0) "hero" else "day" },
                            span = { i, _ -> GridItemSpan(if (i == 0) maxLineSpan else 1) }) { i, day ->
                            val number = current.ids.indexOf(day.id) + 1
                            ShelfTile(day, i == 0, number, number > 0 || selected.size < limit,
                                onOpen = { open(day.tripId, day.chapter.key) }, onToggle = { save(current.toggle(day.id)) })
                        }
                    }
                }
                HorizontalDivider(color = fern.copy(alpha = .2f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    if (selected.isEmpty()) {
                        Text("최대 ${limit}장 선택", style = MaterialTheme.typography.bodySmall)
                        Button(enabled = results.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = ink),
                            onClick = {
                                save(current.highlights(results))
                                editing = true
                            }) { Text("자동으로 모으기") }
                    } else {
                        Text("${selected.size} / $limit", fontWeight = FontWeight.Bold)
                        Button(onClick = { editing = true }, colors = ButtonDefaults.buttonColors(containerColor = ink)) { Text("순서 편집 · 상영") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfTile(day: ShelfDay, featured: Boolean, number: Int, enabled: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val chapter = day.chapter
    val hero = chapter.spread.firstOrNull()
    Column {
        Box(Modifier.fillMaxWidth().heightIn(max = if (featured) 320.dp else 240.dp)
            .aspectRatio(if (featured) 1.85f else 1.14f).clip(RoundedCornerShape(12.dp)).background(ink)) {
            Box(Modifier.matchParentSize().clickable(onClick = onOpen)
                .semantics { contentDescription = "${day.tripTitle} ${chapter.dateLabel} 사진책 열기" }) {
                if (hero != null) BookImage(hero, Modifier.fillMaxSize(), decorative = true)
                else Text(chapter.edit.note.ifBlank { chapter.heading }, Modifier.padding(16.dp, 38.dp, 12.dp, 8.dp),
                    color = paper, fontFamily = FontFamily.Serif, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .48f), Color.Transparent, Color.Black.copy(alpha = .64f)))))
                Text(chapter.dateLabel, Modifier.align(Alignment.BottomStart).padding(12.dp),
                    color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            IconButton(enabled = enabled, onClick = onToggle, modifier = Modifier.align(Alignment.TopEnd)
                .semantics { contentDescription = "${day.tripTitle} ${chapter.dateLabel} " + if (number > 0) "빼기" else "담기" }) {
                Surface(shape = androidx.compose.foundation.shape.CircleShape,
                    color = if (number > 0) ink else paper.copy(alpha = if (enabled) .97f else .54f),
                    modifier = Modifier.size(32.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        if (number > 0) Text(number.toString(), color = paper, fontWeight = FontWeight.Bold)
                        else Icon(Icons.Default.Add, null, tint = ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(top = 7.dp)) {
            Text(day.tripTitle, style = MaterialTheme.typography.labelMedium, color = fern, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(chapter.heading, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold,
                fontSize = if (featured) 22.sp else 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (chapter.edit.note.isNotBlank()) Text(chapter.edit.note, maxLines = 2,
                style = MaterialTheme.typography.bodySmall, overflow = TextOverflow.Ellipsis)
            if (day.stats.isNotEmpty()) Text(day.stats, color = fern, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
