package com.traveler.feature.video.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.traveler.core.media.PhotoStoryMoment
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.Trip
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.Atlas
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.trip.BookImage
import com.traveler.feature.video.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

@Composable
internal fun SceneEntry(cut: Cut?, edited: Boolean, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().testTag("studio.edit"),
        color = Atlas.deep, shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.MovieFilter, null, tint = Atlas.brass, modifier = Modifier.size(19.dp))
                Text("장면 편집", Modifier.weight(1f).padding(start = 8.dp), color = Atlas.card,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(if (edited) "저장한 편집" else "자동 선택", color = Atlas.brass, fontSize = 12.sp)
                Icon(Icons.Default.ChevronRight, null, tint = Atlas.card)
            }
            val pictures = cut?.frames.orEmpty()
            if (pictures.isNotEmpty()) Row(Modifier.height(62.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                pictures.forEach { photo ->
                    BookImage(photo, Modifier.fillMaxHeight().weight(1f).clip(RoundedCornerShape(7.dp)), true)
                }
            }
            Text(when {
                cut == null -> "장면 확인하기"
                cut.error != null -> "저장한 장면을 다시 확인해 주세요."
                cut.count == 0 -> "지도만 재생합니다. 사진을 추가할 수 있어요."
                else -> "방문지 ${cut.count-cut.moving}개  ·  이동 중 ${cut.moving}개     사진과 시간 조절"
            }, fontSize = 12.sp, lineHeight = 17.sp, color = Atlas.tint)
        }
    }
}

@Composable
internal fun FilmStudio(trip: Trip, source: TravelMapRenderModel, profile: StoryDurationProfile,
                        theme: JourneyTheme, landscape: Boolean, privacy: Boolean, music: Boolean, initial: FilmEdit?, followMusic: Boolean = false, aerial: Boolean = false,
                        close: () -> Unit, save: (FilmEdit?,List<String>?) -> Unit) {
    val history = remember { mutableStateListOf(initial) }
    var cursor by remember { mutableIntStateOf(0) }
    val edit = history[cursor]
    var full by rememberSaveable { mutableStateOf(false) }
    var toBook by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf<String?>(null) }
    val controls = remember { ReviewControls() }
    ReviewLifecycle(controls)
    val playing = controls.stepping
    var shownAt by remember { mutableFloatStateOf(-1f) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    var time by rememberSaveable { mutableFloatStateOf(-1f) }
    var failure by remember { mutableStateOf<String?>(null) }
    var conflict by remember { mutableStateOf<ProtectedSelection?>(null) }
    var findings by remember { mutableStateOf(emptyList<ReviewFinding>()) }
    var ready by remember { mutableStateOf<FilmPlan?>(null) }
    var originals by remember(source) { mutableStateOf<List<PhotoStoryMoment>?>(null) }
    var inventory by remember(source, privacy) { mutableStateOf<List<PhotoStoryMoment>?>(null) }
    var loading by remember { mutableStateOf(true) }
    fun update(next: FilmEdit?) {
        controls.reset()
        if (edit == next) return
        while (history.size > cursor + 1) history.removeAt(history.lastIndex)
        history.add(next)
        if (history.size > 25) history.removeAt(0)
        cursor = history.lastIndex
    }
    fun leave() {
        controls.reset()
        when {
            full -> full = false
            choose -> choose = false
            edit != initial || toBook -> discard = true
            else -> close()
        }
    }
    BackHandler { leave() }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("편집을 끝낼까요?") },
        text = { Text("완료를 누르면 이 기기에 편집 내용이 저장됩니다.") },
        confirmButton = { TextButton(onClick = close) { Text("변경 취소") } },
        dismissButton = { TextButton({ discard = false }) { Text("계속 편집") } })

    LaunchedEffect(trip, source, edit, privacy) {
        conflict = null
        ready = null
        failure = null
        loading = true
        try {
            val candidates = originals ?: withContext(Dispatchers.Default) { movieCandidates(source) }.also { originals = it }
            val next = withContext(Dispatchers.Default) { planFilm(trip, source, profile, privacy, edit, candidates, music && followMusic).copy(aerial=aerial) }
            val scenes = withContext(Dispatchers.Default) { next.scenes() }
            val available = if (!next.model.omittedPlaces) candidates else withContext(Dispatchers.Default) {
                val kept = next.model.photos.mapTo(hashSetOf()) { it.id }
                candidates.filter { it.mediaId in kept }
            }
            inventory = available
            findings = withContext(Dispatchers.Default) { next.review(available) }
            val target = scenes.find { it.key == focus }
                ?: if (time < 0) scenes.firstOrNull { it.moment != null } ?: scenes.firstOrNull() else null
            time = (target?.seconds ?: time).coerceIn(0f, next.seconds)
            shownAt = -1f
            ready = next
            loading = false
        } catch (e: CancellationException) { throw e }
        catch (e: ProtectedSelection) { conflict = e; failure = e.message; loading = false }
        catch (e: Exception) { failure = e.message ?: "편집 내용을 불러오지 못했습니다."; loading = false }
    }

    val plan = ready
    val error = failure
    if (choose && plan != null) {
        ScenePicker(inventory.orEmpty(), plan, replace, close = { choose = false }) { next, id ->
            focus = id?.let { "photo-" + it }
            update(next)
            choose = false
        }
        return
    }
    Column(Modifier.fillMaxSize().background(Atlas.paper).padding(horizontal = 14.dp)) {
        if (!full) Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(::leave) { Icon(Icons.Default.Close, "편집 닫기") }
            Text("장면 편집", Modifier.weight(1f), color = Atlas.pine, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            IconButton({ controls.reset(); cursor-- }, enabled = cursor > 0 && !loading) {
                Icon(Icons.AutoMirrored.Filled.Undo, "실행 취소")
            }
            IconButton({ controls.reset(); cursor++ }, enabled = cursor < history.lastIndex && !loading) {
                Icon(Icons.AutoMirrored.Filled.Redo, "다시 실행")
            }
            Button({ save(edit,plan?.photos?.map { it.mediaId }?.takeIf { toBook }) }, enabled = !loading && plan != null && error == null,
                contentPadding = PaddingValues(horizontal = 17.dp), modifier = Modifier.testTag("film.apply")) { Text("완료") }
        }
        if (error != null) {
            Text(error, Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error)
            val blocked = conflict
            if (blocked != null && edit != null) {
                Button({ update(blocked.remaining(edit)) }) { Text("보호 구간 사진 ${blocked.excluded.size}장만 빼기") }
                Text("다른 사진의 순서와 길이는 유지합니다. 완료를 눌러야 저장됩니다.")
            }
            Button({ update(null) }, enabled = edit != null) { Text("자동 선택으로 복원") }
        } else if (plan == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            filmLengthWarning(plan.seconds)?.let { message ->
                Text(message, Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.error)
            }
            val scenes = remember(plan) { plan.scenes() }
            val index = remember(scenes) { SceneIndex(scenes) }
            val current = index.photo(time)
            val nearest = if (current >= 0) current else index.nearest(time)
            val active = scenes.getOrNull(current)?.moment
            val selection = remember(plan) { plan.selection }
            val movingCount = remember(plan) { plan.photos.count { it.routeFraction != null } }
            val strip = rememberLazyListState()
            fun seek(to: Float) { time = to.coerceIn(0f, plan.seconds); focus = null }
            val hasSound = remember(plan, music) {
                music || plan.photos.any { it.photo.videoClip?.let { c -> c.enabled && c.originalVolume > 0f } == true }
            }
            fun playFrom(start: Float) {
                if (plan.seconds <= 0f) return
                controls.stepping = false
                focus = null
                controls.motion = PreviewRun(start, plan.seconds, controls.loop, controls.rate,
                    hasSound && !controls.muted, music)
            }
            fun visit(index: Int) {
                val chosen = scenes.getOrNull(index) ?: return
                controls.reset()
                seek(chosen.seconds)
                focus = chosen.key
            }
            LaunchedEffect(playing, plan) {
                if (!playing) return@LaunchedEffect
                if (nearest == scenes.lastIndex) { time = scenes.first().seconds; focus = scenes.first().key }
                val start = scenes.indexOfFirst { it.seconds >= time }.coerceAtLeast(0)
                for (i in start..scenes.lastIndex) {
                    time = scenes[i].seconds
                    focus = scenes[i].key
                    // On slow devices, show each scene for the full interval after it is ready.
                    val target = time
                    val arrived = withTimeoutOrNull(15_000L) {
                        snapshotFlow { shownAt }.first { it == target }
                    }
                    if (arrived == null) break
                    delay(1900L)
                }
                controls.reset()
            }
            LaunchedEffect(nearest, plan) { if (nearest in scenes.indices) strip.animateScrollToItem(maxOf(0, nearest - 1)) }
            val transport: @Composable () -> Unit = {
                ReviewBar(plan, time, controls, music, scenes, nearest, !loading, full, ::seek, ::visit, ::playFrom)
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val wide = maxWidth > maxHeight * 1.2f
                val inspector: @Composable () -> Unit = {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        transport()
                        LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            itemsIndexed(scenes, key = { _, scene -> scene.key }) { i, scene ->
                                val selected = i == nearest
                                val shape = RoundedCornerShape(10.dp)
                                Column(Modifier.width(80.dp).clip(shape).background(if (selected) Atlas.pine else Atlas.well)
                                    .clickable { visit(i) }.testTag("scene-" + scene.key)
                                    .semantics { this.selected = selected; contentDescription = scene.name + " " + clockText(scene.seconds) }
                                    .padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    val moment = scene.moment
                                    Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(7.dp))
                                        .background(Atlas.deep), contentAlignment = Alignment.Center) {
                                        if (moment != null) BookImage(moment.photo, Modifier.fillMaxSize(), true)
                                        else if (scene.distanceKm != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(when (scene.mode) {
                                                TransportMode.AIRPLANE -> Icons.Default.Flight
                                                TransportMode.CAR -> Icons.Default.DirectionsCar
                                                TransportMode.FERRY -> Icons.Default.DirectionsBoat
                                                TransportMode.TRAIN, TransportMode.SUBWAY -> Icons.Default.Train
                                                TransportMode.WALK, TransportMode.RUN -> Icons.AutoMirrored.Filled.DirectionsWalk
                                                TransportMode.BICYCLE -> Icons.AutoMirrored.Filled.DirectionsBike
                                                TransportMode.BUS -> Icons.Default.DirectionsBus
                                                null -> Icons.Default.LocationOn
                                                else -> Icons.Default.Route
                                            }, null, Modifier.size(19.dp), tint = Atlas.brass)
                                            Text("${scene.distanceKm} km", color = Atlas.card, fontSize = 10.sp, lineHeight = 14.sp)
                                        }
                                        else Text(scene.name, color = Atlas.card, fontSize = 12.sp)
                                    }
                                    Text(clockText(scene.seconds), fontSize = 11.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace,
                                        color = if (selected) Atlas.card else Atlas.secondary)
                                }
                            }
                        }
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        val proposal=remember(plan) { plan.storyDraft() }
                        if (proposal.timed>0) {
                            Surface(shape=RoundedCornerShape(14.dp),color=Atlas.pine.copy(alpha=.07f)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text("이야기 자동 편집 · ${proposal.chapters}개 구간",fontWeight=FontWeight.SemiBold)
                                    Text("이동은 짧게, 인물과 대표 사진은 길게 보여 줍니다. 사진 순서와 직접 정한 시간, 동영상은 유지합니다.",
                                        style=MaterialTheme.typography.bodySmall)
                                    TextButton(enabled=!loading,onClick={ focus=null; update(proposal.edit) }) {
                                        Text("사진 ${proposal.timed}장에 적용해 보기")
                                    }
                                }
                            }
                        }
                        ReviewPanel(findings,plan,time,!loading,toBook,{ toBook=it },{ second,repeat ->
                            controls.reset()
                            seek(second)
                            if (repeat && plan.seconds>0) {
                                controls.loop = ReviewSpan(maxOf(0f,second-2.5f),minOf(plan.seconds,second+2.5f))
                                playFrom(checkNotNull(controls.loop).start)
                            }
                        }, { next,id ->
                            focus = id.takeIf { it.isNotEmpty() }?.let { "photo-"+it }
                            update(next)
                        })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                val label = when {
                                    current >= 0 -> scenes[current].name
                                    time < (plan.timeline.titleCard?.durationSeconds ?: 0f) -> "오프닝"
                                    time >= plan.seconds - (plan.timeline.endCard?.durationSeconds ?: 0f) -> "엔딩"
                                    else -> scenes.getOrNull(nearest)?.takeIf { it.distanceKm != null }?.name ?: "이동 경로"
                                }
                                Text(label, fontWeight = FontWeight.Bold, color = Atlas.deep, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, fontSize = 18.sp)
                                Text("사진·영상 ${plan.photos.size}개  ·  이동 중 ${movingCount}개",
                                    color = Atlas.secondary, fontSize = 12.sp)
                            }
                            OutlinedButton({ controls.reset(); replace = null; choose = true },
                                enabled = !loading && !inventory.isNullOrEmpty()) { Text("사진 고르기") }
                        }
                        if (active != null) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton({ controls.reset(); replace = active.mediaId; choose = true },
                                    enabled = !loading && inventory.orEmpty().size > plan.photos.size,
                                    modifier = Modifier.weight(1f)) { Text("다른 사진으로") }
                                OutlinedButton({ focus = null; update(selection.replace(active.mediaId, null)) },
                                    enabled = !loading, modifier = Modifier.weight(1f)) { Text("이 장면 빼기") }
                            }
                            if (active.photo.videoClip?.enabled != true) {
                                Text("사진 표시 시간", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (number in 0..6) {
                                        val duration = selection.holds[active.mediaId] ?: 0
                                        val selected = duration == number
                                        Surface(onClick = {
                                            focus = "photo-" + active.mediaId
                                            update(selection.hold(active.mediaId, number.takeIf { it > 0 }))
                                        }, modifier = Modifier.weight(1f).heightIn(min = 46.dp)
                                            .semantics { this.selected = selected }, enabled = !loading,
                                            color = if (selected) Atlas.pine else Atlas.well, shape = RoundedCornerShape(12.dp)) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(if (number == 0) "자동" else number.toString() + "초",
                                                    color = if (selected) Atlas.card else Atlas.pine,
                                                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            } else Text("동영상은 지정한 클립 길이로 재생됩니다.", fontSize = 13.sp)
                        }
                        HorizontalDivider(color = Atlas.rule)
                        Text("속도와 구간 반복, 음소거는 미리보기에만 적용됩니다. 완성 영상의 지도 세부와 움직임은 다를 수 있어요.",
                            fontSize = 12.sp, lineHeight = 18.sp, color = Atlas.secondary)
                        TextButton({ focus = null; update(null) }, enabled = edit != null && !loading) { Text("자동 선택으로 복원") }
                    }
                }
                // Preserve the GL context, clock and audio when switching between split and expanded views.
                val monitor = remember(plan, theme, landscape) {
                    movableContentOf<Modifier> { modifier ->
                        FilmMonitor(plan, theme, landscape, time, full, { full = !full },
                            controls.motion, { shownAt = it; if (controls.motion != null) time = it },
                            { finished -> if (controls.motion === finished) controls.motion = null }, modifier)
                    }
                }
                if (wide && !full) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    monitor(Modifier.weight(1f).fillMaxHeight())
                    Box(Modifier.weight(1f)) { inspector() }
                } else Column(Modifier.fillMaxSize()) {
                    monitor(Modifier.fillMaxWidth().weight(if (full) 1f else if (landscape) .34f else .43f))
                    if (full) transport()
                    else Box(Modifier.weight(if (landscape) .66f else .57f)) { inspector() }
                }
            }
        }
    }
}
