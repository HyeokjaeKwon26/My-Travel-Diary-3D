package com.traveler.feature.video.ui

import com.traveler.feature.video.withFilmPages
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.ThemeTarget
import com.traveler.feature.map.ThemePicker
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import com.traveler.feature.map.Atlas
import com.traveler.feature.map.JourneyMarks
import com.traveler.feature.map.JourneyRule
import com.traveler.core.tasks.TravelTasks
import com.traveler.core.tasks.TravelTask
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import com.traveler.feature.video.VideoResolution
import com.traveler.feature.video.FilmTitles
import com.traveler.core.model.resolvedSubtitle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.Trip
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.video.*
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.launch
import java.io.File

sealed interface VideoExportState {
    object Idle : VideoExportState
    data class Encoding(val progress: Float, val startedMs: Long = android.os.SystemClock.elapsedRealtime()) : VideoExportState
    data class Ready(val videoFile: File, val durationSeconds: Float, val isSavedToGallery: Boolean = false) : VideoExportState
    data class Error(val message: String) : VideoExportState
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportVideoDialog(
    trip: Trip,
    renderModel: TravelMapRenderModel,
    onDismiss: () -> Unit,
    onBook: suspend ((com.traveler.core.model.BookEdits)->com.traveler.core.model.BookEdits)->Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var publishing by remember { mutableStateOf(false) }
    var protectedCut by rememberSaveable(trip.id) { mutableStateOf(false) }
    var privateEdition by rememberSaveable(trip.id) { mutableStateOf(false) }
    val drafts = remember(trip.id) { FilmDrafts(context, trip.id) }
    var edits by remember(trip.id) { mutableStateOf(StoryDurationProfile.entries.associateWith(drafts::load)) }
    var editing by rememberSaveable(trip.id) { mutableStateOf(false) }
    var selectedProfile by rememberSaveable(trip.id) { mutableStateOf(StoryDurationProfile.STANDARD) }
    var movieTheme by rememberSaveable(trip.id) { mutableStateOf(ThemeTarget.EXPORT.read(context)) }
    var aerial by rememberSaveable(trip.id) { mutableStateOf(false) }
    var cinematic by rememberSaveable(trip.id) { mutableStateOf(false) }
    var prefer60 by rememberSaveable(trip.id) { mutableStateOf(false) }
    var resolution by rememberSaveable(trip.id) { mutableStateOf(VideoResolution.FULL_HD) }
    var followMusic by rememberSaveable(trip.id) { mutableStateOf(true) }
    var includeMusic by rememberSaveable(trip.id) { mutableStateOf(true) }
    var generalizeHomeAddress by rememberSaveable(trip.id) { mutableStateOf(true) }
    var exportState by remember { mutableStateOf<VideoExportState>(VideoExportState.Idle) }
    remember { com.traveler.core.tasks.TravelTasks.initialize(context); true }
    val tasks by com.traveler.core.tasks.TravelTasks.state.collectAsState()
    var activeTaskId by androidx.compose.runtime.saveable.rememberSaveable(trip.id) { mutableStateOf<String?>(null) }
    val activeTask = if (activeTaskId != null) tasks.firstOrNull { it.id == activeTaskId }
        else tasks.firstOrNull { it.kind == "VIDEO" && trip.id in it.trips && it.active }
    LaunchedEffect(activeTask?.id) {
        val task = activeTask ?: return@LaunchedEffect
        activeTaskId = task.id
        movieTheme = JourneyTheme.from(task.options["mapTheme"])
        prefer60 = task.options["fps"] == "60"
        cinematic = task.options["cinematic"] == "true"
        VideoResolution.values().find { it.name == task.options["resolution"] }?.let { resolution = it }
        StoryDurationProfile.values().find { it.name == task.options["profile"] }?.let { selectedProfile = it }
        aerial = task.options["aerial"] == "true"
        followMusic = task.options["followMusic"] == "true"
        task.options["music"]?.toBooleanStrictOrNull()?.let { includeMusic = it }
        task.options["privacy"]?.toBooleanStrictOrNull()?.let { generalizeHomeAddress = it }
    }
    LaunchedEffect(activeTask) {
        activeTask ?: return@LaunchedEffect
        exportState = when (activeTask.status) {
            "QUEUED", "RUNNING" -> VideoExportState.Encoding(activeTask.progress,
                (exportState as? VideoExportState.Encoding)?.startedMs ?: android.os.SystemClock.elapsedRealtime())
            "DONE" -> activeTask.outputs.lastOrNull()?.let { path ->
                val file = File(path)
                if (file.isFile) {
                    val seconds = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val r = android.media.MediaMetadataRetriever()
                        try { runCatching { r.setDataSource(path); (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull() ?: 0f) / 1000 }.getOrDefault(0f) }
                        finally { r.release() }
                    }
                    VideoExportState.Ready(file, seconds)
                } else VideoExportState.Error("완성 파일이 없습니다. 다시 제작하세요.")
            } ?: VideoExportState.Error("완성 파일이 없습니다.")
            else -> VideoExportState.Error(activeTask.message)
        }
    }
    fun saveToGallery(state: VideoExportState.Ready) {
        coroutineScope.launch {
            val uri = TravelVideoExporter.saveVideoToMediaStore(context, state.videoFile, trip.title, trip.startDateIso, trip.endDateIso)
            if (uri != null) {
                exportState = state.copy(isSavedToGallery = true)
                Toast.makeText(context, "동영상 폴더에 저장했습니다", Toast.LENGTH_LONG).show()
            } else Toast.makeText(context, "영상을 저장하지 못했습니다", Toast.LENGTH_SHORT).show()
        }
    }
    val legacyWritePermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) (exportState as? VideoExportState.Ready)?.let { saveToGallery(it) }
        else Toast.makeText(context, "이 기기에서 영상을 저장하려면 저장 공간 접근 권한이 필요합니다", Toast.LENGTH_LONG).show()
    }


    val backup = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if(uri!=null) coroutineScope.launch {
        try { com.traveler.core.terrain.TripArchive.export(context,trip,uri);Toast.makeText(context,"여행 기록을 백업했습니다. 원본 사진은 포함되지 않습니다.",Toast.LENGTH_LONG).show() }
        catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(e:Exception) { Toast.makeText(context,e.message ?: "백업 실패",Toast.LENGTH_LONG).show() }
    } }

    val supported by produceState<List<VideoResolution>?>(null) {
        value = withContext(Dispatchers.Default) {
            VideoResolution.values().filter { runCatching { it.supportedOrFallback() == it }.getOrDefault(false) }
        }
    }
    val options = supported.orEmpty()
    val smoothSizes by produceState<Set<VideoResolution>>(emptySet()) {
        value = withContext(Dispatchers.Default) {
            VideoResolution.entries.filter { runCatching { it.encoder(60) != null }.getOrDefault(false) }.toSet()
        }
    }
    val fps = if (prefer60 && resolution in smoothSizes) 60 else 30
    LaunchedEffect(options, exportState == VideoExportState.Idle) {
        if (exportState == VideoExportState.Idle && options.isNotEmpty() && resolution !in options)
            resolution = options.firstOrNull { it.landscape == resolution.landscape } ?: options.first()
    }
    // Discard old timings immediately when a cut changes; never queue a stale selection.
    val memo = remember(trip, renderModel, generalizeHomeAddress, includeMusic, followMusic) {
        java.util.concurrent.ConcurrentHashMap<StoryDurationProfile,Pair<FilmEdit?,Cut>>()
    }
    val timings by key(trip, renderModel, edits, generalizeHomeAddress, includeMusic, followMusic) {
        produceState<Map<StoryDurationProfile, Cut>?>(null) {
            value = withContext(Dispatchers.Default) {
                val candidates by lazy { movieCandidates(renderModel) }
                StoryDurationProfile.entries.associateWith { profile ->
                    try {
                        val edit = edits[profile]
                        memo[profile]?.takeIf { it.first == edit }?.let { return@associateWith it.second }
                        val plan = planFilm(trip, renderModel, profile, generalizeHomeAddress, edit,
                            if (edit != null) candidates else null, includeMusic && followMusic)
                        Cut(plan.seconds, plan.timeline.marks, plan.photos.size,
                            plan.photos.count { it.routeFraction != null }, plan.photos.take(5).map { it.photo },
                            seal = plan.signature(), sources = plan.photos.map { it.photo }.distinctBy { it.id }).also { memo[profile] = edit to it }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { Cut(error = e.message ?: "편집 내용을 확인해 주세요.") }
                }
            }
        }
    }
    val cut = timings?.get(selectedProfile)
    val lengthWarning = cut?.takeIf { it.error == null }?.let { filmLengthWarning(it.seconds) }
    val budget by key(cut, resolution, fps, includeMusic, exportState == VideoExportState.Idle) {
        produceState<FilmBudget?>(null) {
            if (cut != null && lengthWarning == null && exportState == VideoExportState.Idle)
                value = withContext(Dispatchers.IO) { FilmBudget.read(context,resolution,fps,includeMusic,cut.seconds) }
        }
    }
    val missing by key(cut?.sources) {
        produceState<Int?>(null) {
            if (cut != null && lengthWarning == null) value = withContext(Dispatchers.IO) { FilmBudget.unavailable(context,cut.sources) }
        }
    }
    val preset = remember { context.getSharedPreferences("movie-style",0) }
    var savedStyle by remember { mutableStateOf(preset.contains("theme")) }
    val cover = remember(trip, generalizeHomeAddress) { TravelVideoExporter.titleForExport(trip, generalizeHomeAddress) }
    fun create() {
        exportState = VideoExportState.Encoding(0f)
        runCatching {
            activeTaskId = TravelTasks.enqueue(context, TravelTask(
                kind = "VIDEO", label = "${trip.title} 영상 제작", trips = listOf(trip.id), options = mapOf(
                    "planSeal" to requireNotNull(cut).seal,
                    "mapTheme" to movieTheme.id, "profile" to selectedProfile.name, "resolution" to resolution.name, "fps" to fps.toString(), "cinematic" to cinematic.toString(),
                    "aerial" to aerial.toString(), "followMusic" to followMusic.toString(), "music" to includeMusic.toString(), "privacy" to generalizeHomeAddress.toString()) +
                    (edits[selectedProfile]?.let { mapOf("filmEdit" to it.encode()) } ?: emptyMap())))
        }.onFailure { exportState = VideoExportState.Error(it.message ?: "작업을 시작하지 못했습니다.") }
    }
    fun reset() { activeTaskId = null; exportState = VideoExportState.Idle }
    val state = exportState
    val scroll = rememberScrollState()
    LaunchedEffect(state::class) { scroll.scrollTo(0) }
    val host = androidx.compose.ui.platform.LocalView.current
    val bars = remember(host, androidx.compose.ui.platform.LocalConfiguration.current) {
        androidx.core.view.ViewCompat.getRootWindowInsets(host)?.getInsets(
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
    }
    // The floating window can be anchored below the status bar while Compose still
    // offers the full display height. Cap content to the host's unobstructed area.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val usableHeight = with(density) {
        (host.rootView.height - (bars?.top ?: 0) - (bars?.bottom ?: 0)).coerceAtLeast(1).toDp()
    }
    if (protectedCut) {
        com.traveler.feature.atlas.PublicReview(trip) { protectedCut=false }
        return
    }
    if (privateEdition) {
        com.traveler.feature.atlas.PrivateEdition(trip) { privateEdition=false }
        return
    }
    MaterialTheme(colorScheme = Atlas.palette) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            if (editing && state == VideoExportState.Idle) {
                Surface(Modifier.heightIn(max = usableHeight).fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), color = Atlas.paper) {
                    FilmStudio(trip, renderModel, selectedProfile, movieTheme, resolution.landscape,
                        generalizeHomeAddress, includeMusic, edits[selectedProfile], followMusic = followMusic, aerial = aerial, close = { if (!publishing) editing = false }) { edit, pages ->
                        if (!publishing) {
                            publishing=true
                            coroutineScope.launch {
                                try {
                                    if (pages!=null) onBook { it.withFilmPages(trip,pages) }
                                    drafts.save(selectedProfile,edit)
                                    edits = edits + (selectedProfile to edit)
                                    editing=false
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) {
                                    Toast.makeText(context,"저장하지 못했습니다. 편집을 다시 확인하세요.",Toast.LENGTH_LONG).show()
                                } finally { publishing=false }
                            }
                        }
                    }
                    if (publishing) Dialog(onDismissRequest={}) { CircularProgressIndicator(color=Atlas.brass) }
                }
                return@Dialog
            }
            BoxWithConstraints(Modifier.heightIn(max = usableHeight).fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentAlignment = Alignment.BottomCenter) {
                val wide = maxWidth >= 580.dp && maxHeight < 540.dp
                val compact = maxHeight < 650.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                val preview: @Composable () -> Unit = {
                    StudioPreview(cover, resolution, fps, (state as? VideoExportState.Ready)?.durationSeconds ?: cut?.seconds,
                        cut?.marks, if (wide) 188 else if (compact) 110 else 158)
                }
                Surface(Modifier.widthIn(max = if (wide) 860.dp else 560.dp).fillMaxWidth()
                    .fillMaxHeight(if (compact) 1f else .97f), shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                    color = Atlas.paper) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Movie, null, tint = Atlas.pine, modifier = Modifier.size(21.dp))
                            Text("여행 영상 만들기", Modifier.weight(1f).padding(start = 9.dp), fontSize = 19.sp,
                                fontWeight = FontWeight.Bold, color = Atlas.deep)
                            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "닫기") }
                        }
                        Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (wide) Box(Modifier.weight(.9f).align(Alignment.CenterVertically)) { preview() }
                            Column(Modifier.weight(1f)) {
                                if (!wide && !compact) preview()
                                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!wide && compact) preview()
                                    when (state) {
                                        VideoExportState.Idle -> {
                                            SceneEntry(cut, edits[selectedProfile] != null) { editing = true }
                                            budget?.let { b ->
                                                Text("예상 용량 ${b.mib} MiB" +
                                                    (b.etaSeconds?.let { " · 인코딩 약 ${clockText(it)}" } ?: "") +
                                                    when {
                                                        b.short -> " · 공간 부족, 해상도를 낮추거나 공간을 확보하세요"
                                                        missing == null -> " · 원본 확인 중"
                                                        missing == 0 -> " · 원본 접근 확인"
                                                        else -> " · 원본 ${missing}개 확인 필요, 장면 편집에서 교체하세요"
                                                    }, style = MaterialTheme.typography.bodySmall,
                                                    color = if (b.short || (missing ?: 0) > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Row {
                                                TextButton(onClick = {
                                                    preset.edit().putString("theme",movieTheme.id).putString("size",resolution.name)
                                                        .putBoolean("smooth",prefer60).putBoolean("cinematic",cinematic)
                                                        .putBoolean("music",includeMusic).putBoolean("sync",followMusic).putBoolean("aerial",aerial).apply()
                                                    savedStyle = true
                                                    Toast.makeText(context,"영상 스타일을 저장했습니다",Toast.LENGTH_SHORT).show()
                                                }) { Text("내 스타일 저장") }
                                                TextButton(enabled = savedStyle, onClick = {
                                                    movieTheme = JourneyTheme.from(preset.getString("theme",null))
                                                    options.find { it.name == preset.getString("size",null) }?.let { resolution = it }
                                                    prefer60 = preset.getBoolean("smooth",false)
                                                    cinematic = preset.getBoolean("cinematic",false)
                                                    includeMusic = preset.getBoolean("music",true)
                                                    followMusic = preset.getBoolean("sync",true)
                                                    aerial = preset.getBoolean("aerial",false)
                                                }) { Text("불러오기") }
                                            }
                                            if (cut?.error != null) Text(cut.error, color = MaterialTheme.colorScheme.error)
                                            if (lengthWarning != null) Text(lengthWarning, color = MaterialTheme.colorScheme.error)
                                            Panel {
                                                ThemePicker(movieTheme, true) {
                                                    movieTheme = it
                                                    ThemeTarget.EXPORT.save(context, it)
                                                }
                                                if (movieTheme.styled) com.traveler.feature.map.environment.EnvironmentPanel()
                                        MapCoverage(renderModel, movieTheme.styled)
                                                Text("화면과 화질", fontWeight = FontWeight.Bold, color = Atlas.deep)
                                                if (supported == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                                                else if (options.isEmpty()) Text("이 기기에서 지원하는 영상 해상도가 없습니다.")
                                                else {
                                                    Choices(options.map { it.landscape }.distinct().sorted(), resolution.landscape,
                                                        { if (it) "가로 16:9" else "세로 9:16" }) { landscape ->
                                                        val next = resolution.oriented(landscape)
                                                        resolution = if (next in options) next else options.first { it.landscape == landscape }
                                                    }
                                                    Choices(options.filter { it.landscape == resolution.landscape }, resolution,
                                                        { it.label }) { resolution = it }
                                                    if (resolution in smoothSizes) {
                                                        Choices(listOf(30,60),fps,
                                                            { if (it==60) "60 fps · 부드럽게" else "30 fps · 표준" }) { prefer60 = it==60 }
                                                    }
                                                    Text(when {
                                                        fps==60 -> "빠른 이동과 확대를 더 부드럽게 저장합니다. 제작 시간과 파일 크기가 늘어납니다."
                                                        resolution !in smoothSizes -> "이 해상도에서는 30 fps로 저장합니다."
                                                        else -> "지도와 카메라의 움직임을 먼저 계산한 뒤 영상을 만듭니다."
                                                    },fontSize=12.sp, lineHeight=16.sp, color=Atlas.deep)
                                                }
                                            }
                                            Panel {
                                                Text("영상 길이", fontWeight = FontWeight.Bold, color = Atlas.deep)
                                                StoryDurationProfile.values().forEach { profile ->
                                                    val chosen = profile == selectedProfile
                                                    val (name, detail) = when (profile) {
                                                        StoryDurationProfile.SHORT -> "하이라이트" to "주요 장소를 빠르게"
                                                        StoryDurationProfile.STANDARD -> "기본" to "이동 경로와 대표 사진을 고르게"
                                                        StoryDurationProfile.FULL_STORY -> "긴 이야기" to "사진을 더 많이, 천천히"
                                                    }
                                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                        .background(if (chosen) Atlas.tint else Color.Transparent)
                                                        .selectable(chosen, role = Role.RadioButton, onClick = { selectedProfile = profile })
                                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                                        verticalAlignment = Alignment.CenterVertically) {
                                                        RadioButton(chosen, null, Modifier.size(22.dp))
                                                        Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                                                            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                                            Text(timings?.get(profile)?.let { "방문지 ${it.count-it.moving}개 · 이동 중 ${it.moving}개" } ?: detail, fontSize = 12.sp, lineHeight = 17.sp, color = Atlas.secondary)
                                                        }
                                                        Text(clockText(timings?.get(profile)?.seconds), color = Atlas.pine,
                                                            fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                                                    }
                                                }
                                            }
                                            Panel {
                                                StudioSwitch("위에서 내려다보기", "카메라가 회전하지 않고 위에서 경로를 따라갑니다. 길이 겹치는 시내나 급커브에서 유용합니다.", aerial) { aerial = it }
                                            StudioSwitch("지도 모션 블러", "이동 중인 지도를 두 번 그려 빠른 움직임을 부드럽게 합니다. 사진과 자막은 선명하게 유지합니다. 제작 시간이 늘어납니다.", cinematic) { cinematic = it }
                                                    StudioSwitch("배경 음악", "여정에 맞춰 음악을 넣습니다.", includeMusic) { includeMusic = it }
                                            if (includeMusic) StudioSwitch("음악에 맞춰 사진 전환", "사진이 겹쳐 바뀌는 순간을 음악의 강한 소리에 맞춥니다. 자동으로 정한 사진 길이만 최대 0.18초 조정합니다.", followMusic) { followMusic = it }
                                                HorizontalDivider(color = Atlas.rule)
                                                StudioSwitch("집·직장과 주소 가리기", "감지한 장소 주변 500m와 연결된 이동 구간, 해당 사진을 영상에서 제외합니다. 사진 속 글자나 풍경은 직접 확인하세요.", generalizeHomeAddress) { generalizeHomeAddress = it }
                                                if (generalizeHomeAddress) {
                                                    val hidden = remember(renderModel) { renderModel.visits.filter {
                                                        com.traveler.feature.video.ExportPrivacy.label(it) == "Private place"
                                                    } }
                                                    var inspect by remember { mutableStateOf(false) }
                                                    if (hidden.isNotEmpty()) {
                                                        TextButton({ inspect = !inspect }) { Text(if (inspect) "목록 접기" else "가려질 장소 "+hidden.size+"곳 확인") }
                                                        if (inspect) hidden.forEach { stop ->
                                                            Text((stop.placeName ?: "이름 없는 장소")+"  →  보호 구간 제외", fontSize = 13.sp)
                                                        }
                                                    }
                                                }
                                                FilledTonalButton({ protectedCut=true }, Modifier.fillMaxWidth()) {
                                                Text("보호 구역 설정 · 위치 없는 사진 상영본")
                                            }
                                            OutlinedButton({ privateEdition=true }, Modifier.fillMaxWidth()) {
                                                    Text("위치 없이 공유 · 사진만 선택")
                                                }
                                            }
                                            Text("이 기기에 저장된 지형과 지도만 사용합니다. 상세 지도가 없는 구간은 기본 지도로 표시합니다.", color = Atlas.secondary, fontSize = 12.sp, lineHeight = 18.sp)
                                            TextButton(onClick = { backup.launch("journey-${trip.startDateIso}.travel.json") }) { Text("여행 기록 백업 · 사진 제외") }
                                        }
                                        is VideoExportState.Encoding -> Panel {
                                            Text("영상을 만들고 있습니다  ${(state.progress * 100).toInt()}%", fontWeight = FontWeight.Bold)
                                            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                                            val estimator = remember(state.startedMs) { com.traveler.domain.usecase.ImportProgressEstimator(state.startedMs) }
                                            var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
                                            LaunchedEffect(state.startedMs) { while (true) { kotlinx.coroutines.delay(1000); now = android.os.SystemClock.elapsedRealtime() } }
                                            Text(if (state.progress < .03f) "지도 준비 중" else estimator.remaining(
                                                com.traveler.domain.usecase.ImportProgress("Encoding", state.progress), now, korean = true), fontSize = 13.sp)
                                            TextButton(onClick = { activeTask?.let { TravelTasks.cancel(context, it) }; reset() }) { Text("제작 취소", color = MaterialTheme.colorScheme.error) }
                                        }
                                        is VideoExportState.Ready -> Panel {
                                            Text("여행 영상이 완성됐습니다", fontWeight = FontWeight.Bold)
                                            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                                context.startActivity(android.content.Intent(context, com.traveler.feature.video.VideoPlayerActivity::class.java)
                                                    .putExtra("videoPath", state.videoFile.absolutePath))
                                            }) { Icon(Icons.Default.PlayArrow, null); Text("영상 재생") }
                                            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                                context.startActivity(TravelVideoExporter.createShareIntent(context, state.videoFile))
                                            }) { Icon(Icons.Default.Share, null); Text("  공유하기") }
                                            TextButton(onClick = ::reset) { Text("설정 바꿔 다시 만들기") }
                                        }
                                        is VideoExportState.Error -> Panel {
                                            Text("영상을 만들지 못했습니다", fontWeight = FontWeight.Bold)
                                            Text(state.message, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = Atlas.rule)
                        Button(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                            .fillMaxWidth().heightIn(min = 50.dp)
                            .testTag("studio.action"), shape = RoundedCornerShape(16.dp),
                            enabled = state != VideoExportState.Idle || (cut != null && cut.error == null && lengthWarning == null && missing == 0 && budget?.short == false && resolution in options),
                            onClick = {
                                when (state) {
                                    VideoExportState.Idle -> create()
                                    is VideoExportState.Encoding -> onDismiss()
                                    is VideoExportState.Error -> reset()
                                    is VideoExportState.Ready -> if (state.isSavedToGallery) onDismiss()
                                        else if (android.os.Build.VERSION.SDK_INT <= 28 &&
                                            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                            legacyWritePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                        else saveToGallery(state)
                                }
                            }) {
                            Text(when (state) {
                                VideoExportState.Idle -> "영상 만들기   ·   ${clockText(cut?.seconds)}"
                                is VideoExportState.Encoding -> "다른 화면에서도 계속 제작"
                                is VideoExportState.Error -> "설정으로 돌아가기"
                                is VideoExportState.Ready -> if (state.isSavedToGallery) "저장 완료  ·  닫기" else "사진첩에 저장"
                            }, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }
            }
        }
    }
}

internal data class Cut(val seconds: Float = 0f, val marks: JourneyMarks = JourneyMarks(),
                        val count: Int = 0, val moving: Int = 0, val frames: List<MediaItem> = emptyList(),
                        val seal: String = "", val error: String? = null, val sources: List<MediaItem> = emptyList())
internal fun clockText(seconds: Float?): String = seconds?.toInt()?.let {
    "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60)
} ?: "–:––"

@Composable
private fun Panel(body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Atlas.card, RoundedCornerShape(18.dp))
        .border(1.dp, Atlas.rule, RoundedCornerShape(18.dp)).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp), content = body)
}

@Composable
private fun <T> Choices(options: List<T>, current: T, label: (T) -> String, select: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Atlas.well, RoundedCornerShape(13.dp)).padding(3.dp)) {
        options.forEach { item ->
            val chosen = item == current
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(11.dp))
                .background(if (chosen) Atlas.pine else Color.Transparent)
                .selectable(chosen, role = Role.RadioButton, onClick = { select(item) }).padding(5.dp), contentAlignment = Alignment.Center) {
                Text(label(item), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (chosen) Atlas.card else Atlas.ink)
            }
        }
    }
}

@Composable
private fun StudioSwitch(name: String, hint: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(name, fontWeight = FontWeight.SemiBold)
            Text(hint, color = Atlas.secondary, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Switch(checked, null)
    }
}

@Composable
private fun StudioPreview(trip: Trip, resolution: VideoResolution, fps: Int, seconds: Float?, marks: JourneyMarks?, height: Int) {
    val film = remember { FilmTitles() }
    val dates = if (trip.startDateIso == trip.endDateIso) trip.startDateIso else "${trip.startDateIso} — ${trip.endDateIso}"
    val tagline = remember(trip) { trip.resolvedSubtitle() }
    Row(Modifier.fillMaxWidth().background(Atlas.midnight, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.weight(if (resolution.landscape) 1.7f else .62f).heightIn(max = height.dp),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.aspectRatio(resolution.width.toFloat() / resolution.height).clip(RoundedCornerShape(5.dp))
                .testTag("studio.opening")) {
                film.draw(drawContext.canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), trip.title,
                    dates, emptyList(), false, 1.6f, 1f, tagline)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("오프닝", color = Atlas.brass, fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 16.sp)
            Text(clockText(seconds), color = Atlas.card, fontWeight = FontWeight.Medium,
                fontSize = if (resolution.landscape) 21.sp else 26.sp,
                lineHeight = 30.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
            Text("${resolution.width} × ${resolution.height} · $fps fps", color = Atlas.paper, fontSize = 12.sp, lineHeight = 16.sp)
            if (marks != null) JourneyRule(1f, marks, Modifier.fillMaxWidth())
        }
    }
}
