package com.traveler.feature.trip

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import com.traveler.feature.map.DiaryJourney
import com.traveler.feature.map.ReadingPosition
import com.traveler.feature.map.StartJourney
import com.traveler.feature.map.LocalDiaryJourney
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.traveler.core.common.geo.OfflineCityResolver
import com.traveler.core.common.time.TimeUtils
import com.traveler.core.media.RepresentativeMediaSelector
import com.traveler.core.model.*
import com.traveler.feature.map.TravelMapView
import com.traveler.feature.map.Atlas
import com.traveler.core.tasks.INITIAL_CURATE
import com.traveler.core.tasks.TravelTasks
import com.traveler.core.tasks.photoAnalysis
import androidx.compose.material.icons.filled.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelDiaryScreen(
    tripId: String,
    viewModel: TravelDiaryViewModel = viewModel(),
    showPhotoMetadata: Boolean = false,
    initialChapter: String? = null,
    initialAction: String? = null,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val photoPreparation by viewModel.photoPreparation.collectAsState()
    val focusedLocation by viewModel.focusedLocation.collectAsState()
    val selectedPhoto by viewModel.selectedPhoto.collectAsState()
    val editingSegment by viewModel.editingSegment.collectAsState()
    val editingVisit by viewModel.editingVisit.collectAsState()

    var viewingGalleryPhotos by remember { mutableStateOf<List<MediaItem>?>(null) }
    var photoPrintOpen by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(false) }
    var isExportVideoOpen by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(initialAction == "film") }
    var entry by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(initialAction) }
    var draftLanguage by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf<Writing?>(null) }
    var editingDay by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var fullscreen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val migrationContext = androidx.compose.ui.platform.LocalContext.current
    val migrationPrefs = remember { migrationContext.getSharedPreferences("migration", 0) }
    var showMediaStorage by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(migrationPrefs.getString("pendingTrip", null) == tripId) }
    var showRefreshConfirmation by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(fullscreen) { fullscreen = false }
    com.traveler.feature.map.PlaybackFullscreenEffect(fullscreen)
    var showMapOptions by remember { mutableStateOf(false) }
    var naming by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(false) }
    var bookOpen by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(initialChapter != null) }
    var fromShelf by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf(initialChapter != null) }
    var targetRow by androidx.compose.runtime.saveable.rememberSaveable(tripId) { mutableStateOf<Int?>(null) }
    val diaryScroll = rememberLazyListState()
    val bookState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    LaunchedEffect(tripId) {
        viewModel.loadTrip(tripId)
    }

    val windowHost = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(windowHost) {
        val window = (windowHost.context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, windowHost) }
        val wasLight = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = true
        onDispose { if (wasLight != null) controller.isAppearanceLightStatusBars = wasLight }
    }
    MaterialTheme(colorScheme = Atlas.palette) {
    Scaffold(
        containerColor = Atlas.paper,
        topBar = {
            if (!fullscreen && !bookOpen) TopAppBar(
                title = {
                    val current = (uiState as? TripDetailUiState.Success)?.displayed
                    Column(Modifier.clickable(enabled = current != null) { naming = true }) {
                        Text(current?.title ?: "여행 일기", fontWeight = FontWeight.Bold, fontSize = 18.sp,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (current != null) Text(if (current.startDateIso == current.endDateIso) current.startDateIso
                            else "${current.startDateIso}  –  ${current.endDateIso}", color = Atlas.secondary,
                            fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1)
                    }
                },
                navigationIcon = {
                    val back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
                    IconButton(onClick = { back?.onBackPressedDispatcher?.onBackPressed() ?: onNavigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (uiState is TripDetailUiState.Success) {
                        val currentTrip = (uiState as TripDetailUiState.Success).displayed
                        val mapped = remember(currentTrip) { currentTrip.days.any { day -> day.items.any {
                            it is TripDayItem.VisitItem || it is TripDayItem.MovementItem
                        } } }
                        if (mapped) IconButton(onClick = { showMapOptions = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "Map settings", tint = Atlas.pine)
                        }
                        IconButton(onClick = { isExportVideoOpen = true }) {
                            Box(Modifier.size(38.dp).background(Atlas.pine, RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Movie, contentDescription = "Export Video", tint = Atlas.card, modifier = Modifier.size(21.dp))
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Atlas.paper
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val active = uiState
            when (val state = if (active is TripDetailUiState.Success && active.trip.id != tripId) TripDetailUiState.Loading else active) {
                is TripDetailUiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Text(photoPreparation, Modifier.padding(16.dp))
                        }
                    }
                }
                is TripDetailUiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(state.message, color = MaterialTheme.colorScheme.error)
                    }
                }
                is TripDetailUiState.Success -> {
                    val recorded = state.trip
                    val trip = state.displayed
                    var editRoute by remember(recorded.id) { mutableStateOf(false) }
                    var offlineKit by remember(recorded.id) { mutableStateOf(false) }
                    if (editRoute) RouteEditor(recorded,{ editRoute=false }) { viewModel.editRoute(recorded,it) }
                    if (offlineKit) OfflineDialog(recorded.id) { offlineKit=false }
                    if (naming) TripNamingDialog(trip, onClose = { naming = false }) { title, subtitle, english ->
                        viewModel.renameTrip(trip.id, title, subtitle, english)
                    }
                    val book by produceState<PhotoBook?>(null, trip) {
                        value = withContext(Dispatchers.Default) { PhotoBook.from(trip) }
                    }
                    val allVisits = remember(trip) {
                        trip.days.flatMap { it.items }.mapNotNull {
                            when (it) {
                                is TripDayItem.VisitItem -> it.visit
                                is TripDayItem.ContextualPhotosItem -> it.parentVisit
                                else -> null
                            }
                        }.distinctBy { it.id }
                    }
                    val allSegments = remember(trip) {
                        trip.days.flatMap { it.items }.mapNotNull {
                            when (it) {
                                is TripDayItem.MovementItem -> it.segment
                                is TripDayItem.ContextualPhotosItem -> it.parentSegment
                                else -> null
                            }
                        }.distinctBy { it.id }
                    }

                    val allPhotos = remember(trip) {
                        trip.days.flatMap { it.items }.flatMap {
                            when (it) {
                                is TripDayItem.VisitItem -> it.photos
                                is TripDayItem.MovementItem -> it.photos
                                is TripDayItem.ContextualPhotosItem -> it.photos
                                is TripDayItem.UnassignedPhotosItem -> it.photos
                            }
                        }
                    }

                    val currentBook = book
                    val journey = remember(trip.id, trip.days) { DiaryJourney(trip, ReadingPosition(migrationContext)) }
                    val chapters = remember(currentBook) { currentBook?.chapters?.associateBy { it.key }.orEmpty() }
                    LaunchedEffect(journey, currentBook, entry) {
                        val action = entry ?: return@LaunchedEffect
                        if (action == "play") journey.request = StartJourney()
                        if (action.startsWith("day-")) {
                            if (currentBook == null) return@LaunchedEffect
                            chapters[action.removePrefix("day-")]?.let { targetRow = it.diaryRow }
                        }
                        entry = null
                    }
                    if (currentBook != null) chapters[editingDay]?.let { chapter ->
                        PhotoBookEditor(currentBook, chapter, onSave = { viewModel.editBook(trip.id, it) },
                            draftLanguage = draftLanguage, onClose = { editingDay = null; draftLanguage=null })
                    }
                    if (bookOpen && currentBook != null && currentBook.chapters.isNotEmpty()) {
                        bookState.SaveableStateProvider(trip.id) {
                            PhotoBookScreen(currentBook, initialChapter = if (fromShelf) initialChapter else null,
                                onBack = { if (fromShelf) onNavigateBack() else bookOpen = false }, onDiary = {
                                fromShelf = false
                                targetRow = it.diaryRow
                                bookOpen = false
                            }, onMedia = viewModel::openPhotoDetail, onSave = { viewModel.editBook(trip.id, it) })
                        }
                    } else AdaptiveDiaryLayout(fullscreen = fullscreen, map = {
                        // 1. Offline Vector Map & Cinematic Playback Header
                        if (allVisits.isEmpty() && allSegments.isEmpty() && allPhotos.any { !it.isVideo }) {
                            val lead = currentBook?.cover ?: allPhotos.first { !it.isVideo }
                            Box(Modifier.diaryPlate().fillMaxSize().background(Atlas.deep)
                                .clickable { isExportVideoOpen=true }) {
                                AsyncImage(lead.contentUriString, null, Modifier.matchParentSize(), contentScale=ContentScale.Crop)
                                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Atlas.deep.copy(alpha=.83f)).padding(14.dp)) {
                                    Text("사진으로 남긴 여행",color=Atlas.card,fontWeight=FontWeight.Bold)
                                    Text("경로 없이 화보와 음악 영상 만들기  →",color=Atlas.brass,fontSize=14.sp)
                                }
                            }
                        } else CompositionLocalProvider(LocalDiaryJourney provides journey) {
                            TravelMapView(
                                visits = allVisits,
                                segments = allSegments,
                                photos = allPhotos,
                                focusedLocation = focusedLocation,
                                tripStartDateIso = trip.startDateIso,
                                photoSelections = trip.memorySnapshot?.selections,
                                fullscreen = fullscreen,
                                onToggleFullscreen = { fullscreen = !fullscreen },
                                showMapOptions = showMapOptions,
                                onDismissMapOptions = { showMapOptions = false },
                                modifier = (if (fullscreen) Modifier else Modifier.diaryPlate()).fillMaxSize()
                            )
                        }
                    }, diary = {
                        LaunchedEffect(journey, targetRow, journey.jump) {
                            val row = journey.jump ?: targetRow ?: return@LaunchedEffect
                            diaryScroll.scrollToItem(row)
                            journey.focus(row)
                            targetRow = null
                            journey.jump = null
                        }
                        LaunchedEffect(journey, diaryScroll) {
                            snapshotFlow { diaryScroll.firstVisibleItemIndex }.collect { row ->
                                if (diaryScroll.isScrollInProgress && journey.jump == null && targetRow == null)
                                    journey.focus(row)
                            }
                        }
                        // 2. Chronological Diary Timeline List
                        LazyColumn(
                            state = diaryScroll,
                            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Trip Summary Header Card
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    val work by TravelTasks.state.collectAsState()
                                    val analysis = work.firstOrNull { it.photoAnalysis && trip.id in it.trips }
                                    if (analysis?.active == true) {
                                        Text("사진 고르는 중 · 지도와 일기는 지금 볼 수 있어요", color = Atlas.pine,
                                            fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        LinearProgressIndicator(progress = { analysis.progress },modifier = Modifier.fillMaxWidth(),
                                            color = Atlas.pine)
                                        Text(analysis.message, color = Atlas.secondary, fontSize = 12.sp)
                                    } else if (analysis?.kind == INITIAL_CURATE && analysis.status != "DONE" && trip.memorySnapshot == null) {
                                        Text("사진 고르기가 중단됐습니다. 작업 메뉴에서 이어갈 수 있어요.", color = Atlas.secondary)
                                    } else if (photoPreparation.isNotBlank()) Text(photoPreparation, color = Atlas.secondary)
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        val compactLabels = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <
                                            255 * androidx.compose.ui.platform.LocalDensity.current.fontScale
                                        val insets = if (compactLabels) PaddingValues(4.dp) else ButtonDefaults.ContentPadding
                                        OutlinedButton({ editRoute=true }, Modifier.weight(1f),enabled=analysis?.active!=true, contentPadding=insets) {
                                            Text(if (recorded.routeEdits==RouteEdits()) "여정 편집" else "편집한 여정")
                                        }
                                        FilledTonalButton({ offlineKit=true },Modifier.weight(1f), contentPadding=insets) {
                                            Text(if (compactLabels) "오프라인" else "오프라인 준비")
                                        }
                                    }
                                    DiaryIndex(trip) { targetRow = it }
                                    TripSummaryHeader(trip, allVisits, allSegments)
                                    PlaceJournal(trip,viewModel::refreshMemories,viewModel::openPhotoDetail) { day, lang -> editingDay=day; draftLanguage=lang }
                                    DiaryPhotoReview(trip, { viewModel.loadTrip(trip.id) }, viewModel::openPhotoDetail)
                                    PhotoCurationPanel(trip) { viewModel.openPhotoDetail(it) }
                                    if (currentBook != null && currentBook.chapters.isNotEmpty()) {
                                        PhotoBookButton(currentBook) { bookOpen = true }
                                    }
                                    if (trip.totalMediaCount > 0) {
                                        TextButton(onClick = { photoPrintOpen = true }) { Text("위치 없는 화보 · PDF/PNG") }
                                    }
                                    Surface(onClick = { naming = true }, color = Atlas.card, shape = RoundedCornerShape(14.dp)) {
                                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Edit, null, tint = Atlas.copper, modifier = Modifier.size(19.dp))
                                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                                Text("여행 제목 추천 · 부제 편집", color = Atlas.pine, fontWeight = FontWeight.SemiBold)
                                                currentBook?.subtitle?.takeIf { it.isNotBlank() }?.let {
                                                    Text(it, fontSize = 12.sp, color = Atlas.secondary)
                                                }
                                            }
                                            Icon(Icons.Default.ChevronRight, null, tint = Atlas.pine)
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { showRefreshConfirmation = true }, modifier = Modifier.weight(1f)) {
                                            Text("경로·사진 관리", fontSize = 13.sp)
                                        }
                                        TextButton(onClick = { showMediaStorage = true }, modifier = Modifier.weight(1f)) {
                                            Text("사진 보관·백업", fontSize = 13.sp)
                                        }
                                    }
                                }
                            }

                            // Day by Day Items
                            var row = 1
                            for (day in trip.days) {
                                val header = row
                                row += 1 + day.items.size
                                item {
                                    val chapter = chapters[day.dateIso]
                                    val first = journey.first(header)
                                    if (chapter == null) DayHeader(day)
                                    else DaySpread(chapter,
                                        play = first?.let { { journey.request = StartJourney(it) } },
                                        edit = { editingDay = chapter.key }, open = viewModel::openPhotoDetail)
                                }

                                itemsIndexed(day.items) { index, item ->
                                    val recordRow = header + 1 + index
                                    when (item) {
                                        is TripDayItem.VisitItem -> {
                                            VisitCard(
                                                routeOverview = if (item.visit.id == allVisits.maxByOrNull { it.endTimestampEpochMs }?.id && isHomeVisit(item.visit)) TravelMapRenderModel(allVisits, allSegments) else null,
                                                visit = item.visit,
                                                photos = item.photos,
                                                onCardClick = { journey.focus(recordRow) },
                                                onEditNameClick = { viewModel.openEditVisit(item.visit) },
                                                onPhotoClick = { viewModel.openPhotoDetail(it) },
                                                onViewAllClick = { viewingGalleryPhotos = it }
                                            )
                                        }
                                        is TripDayItem.MovementItem -> {
                                            MovementCard(
                                                segment = item.segment,
                                                photos = item.photos,
                                                onCardClick = { journey.focus(recordRow) },
                                                onEditTransportClick = { viewModel.openEditTransport(item.segment) },
                                                onPhotoClick = { viewModel.openPhotoDetail(it) },
                                                onViewAllClick = { viewingGalleryPhotos = it }
                                            )
                                        }
                                        is TripDayItem.ContextualPhotosItem -> {
                                            ContextualPhotosCard(
                                                contextLabel = if (item.parentVisit?.hasAutomaticPlaceLabel == true) "머문 곳" else item.contextLabel,
                                                photos = item.photos,
                                                onCardClick = {
                                                    journey.focus(recordRow)
                                                },
                                                onPhotoClick = { viewModel.openPhotoDetail(it) },
                                                onViewAllClick = { viewingGalleryPhotos = it }
                                            )
                                        }
                                        is TripDayItem.UnassignedPhotosItem -> {
                                            UnassignedPhotosCard(
                                                photos = item.photos,
                                                onPhotoClick = { viewModel.openPhotoDetail(it) },
                                                onViewAllClick = { viewingGalleryPhotos = it }
                                            )
                                        }
                                    }
                                }
                            }

                            // P0-01: Other photos — date uncertain
                            if (trip.uncertainDateMedia.isNotEmpty() || trip.bookEdits.chapters.containsKey("undated")) {
                                item {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(16.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = "날짜를 확인할 수 없는 사진",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Spacer(modifier = Modifier.weight(1f))
                                                Text(
                                                    text = "${trip.uncertainDateMedia.size}개",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(12.dp))
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(trip.uncertainDateMedia) { photo ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(100.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .clickable { viewModel.openPhotoDetail(photo) }
                                                    ) {
                                                        AsyncImage(
                                                            model = photo.contentUriString,
                                                            contentDescription = photo.fileName,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    })
                }
            }

            if (showRefreshConfirmation) {
                (uiState as? TripDetailUiState.Success)?.trip?.let { current ->
                    com.traveler.feature.home.RebuildDialog(listOf(current),{showRefreshConfirmation=false},
                        {viewModel.loadTrip(it)},current)
                }
            }

            if (showMediaStorage && (uiState as? TripDetailUiState.Success)?.trip?.id == tripId) {
                TripMediaDialog((uiState as TripDetailUiState.Success).trip) {
                    showMediaStorage = false
                    if (migrationPrefs.getString("pendingTrip", null) == tripId) migrationPrefs.edit().remove("pendingTrip").apply()
                    viewModel.loadTrip(tripId)
                }
            }

            // Fullscreen Immersive Photo Detail Dialog
            selectedPhoto?.let { photo ->
                FullscreenPhotoDialog(
                    photo = photo,
                    initialShowTechDetails = showPhotoMetadata,
                    feedbackTripId = tripId,
                    onToggleRepresentative = { viewModel.toggleRepresentativeMedia(photo) },
                    onDismiss = { viewModel.closePhotoDetail() }
                )
            }

            if (photoPrintOpen && uiState is TripDetailUiState.Success) {
                com.traveler.feature.atlas.PublicReview((uiState as TripDetailUiState.Success).displayed) { photoPrintOpen = false }
            }
            // Export Travel Video Dialog (P1)
            if (isExportVideoOpen && uiState is TripDetailUiState.Success) {
                val successTrip = (uiState as TripDetailUiState.Success).displayed
                val renderModel = remember(successTrip) { com.traveler.feature.video.movieModel(successTrip) }
                if (renderModel.segments.isEmpty() && renderModel.visits.isEmpty() && renderModel.photos.any { !it.isVideo }) {
                    com.traveler.feature.atlas.PhotoOnlyMovie(successTrip) { isExportVideoOpen = false }
                } else com.traveler.feature.video.ui.ExportVideoDialog(
                    trip = successTrip,
                    renderModel = renderModel,
                    onDismiss = { isExportVideoOpen = false },
                    onBook = { change -> viewModel.editBook(successTrip.id,change) }
                )
            }

            // Edit Transport Mode Dialog (User Override)
            editingSegment?.let { segment ->
                EditTransportDialog(
                    currentMode = segment.effectiveMode,
                    onSelectMode = { newMode, shared ->
                        viewModel.overrideTransportMode(segment.id, newMode, shared)
                    },
                    onDismiss = { viewModel.closeEditTransport() }
                )
            }

            // All Photos Gallery Dialog / Viewer (P0-02)
            viewingGalleryPhotos?.let { photos ->
                AllPhotosGalleryDialog(
                    photos = photos,
                    onPhotoClick = {
                        viewingGalleryPhotos = null
                        viewModel.openPhotoDetail(it)
                    },
                    onDismiss = { viewingGalleryPhotos = null }
                )
            }

            // Edit Visit Name Dialog
            editingVisit?.let { visit ->
                EditVisitDialog(
                    currentName = visit.displayPlaceName ?: "",
                    onSave = { newName, shared ->
                        viewModel.overrideVisitName(visit.id, newName, shared)
                    },
                    onDismiss = { viewModel.closeEditVisit() }
                )
            }
        }
    }
    }
}

@Composable
private fun DayHeader(day: TripDay) {
    val distKm = String.format(java.util.Locale.US, "%.1f", day.totalDistanceMeters / 1000.0)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${day.dayIndex}일차   ·   ${day.dateIso}", fontWeight = FontWeight.ExtraBold,
            fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
        Text("$distKm km · 사진·영상 ${day.photoCount}개", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VisitCard(
    visit: Visit,
    routeOverview: TravelMapRenderModel? = null,
    photos: List<MediaItem>,
    onCardClick: () -> Unit,
    onEditNameClick: () -> Unit,
    onPhotoClick: (MediaItem) -> Unit,
    onViewAllClick: ((List<MediaItem>) -> Unit)? = null
) {
    val effectiveLabel = OfflineCityResolver.getEffectivePlaceName(visit.placeName, visit.isUserOverride, visit.location, visit.placeAddress)
    val displayName = effectiveLabel.displayName

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                        .clickable(onClick = onCardClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text("📍", fontSize = 16.sp)
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onEditNameClick)
                        .padding(vertical = 2.dp, horizontal = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = displayName,
                            modifier = Modifier.weight(1f, fill = false),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "장소 이름 수정",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    visit.placeAddress?.let {
                        Text(text = it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

            }
                val visitZone = visit.timezoneId?.let { try { ZoneId.of(it) } catch (_: Exception) { null } }
                val timeSpanText = if (visitZone != null) {
                    val startTime = TimeUtils.formatTime(Instant.ofEpochMilli(visit.startTimestampEpochMs), visitZone)
                    val endTime = TimeUtils.formatTime(Instant.ofEpochMilli(visit.endTimestampEpochMs), visitZone)
                    "$startTime ~ $endTime"
                } else {
                    val durationMs = maxOf(0L, visit.endTimestampEpochMs - visit.startTimestampEpochMs)
                    val durationText = TimeUtils.formatDuration(durationMs)
                    "현지 시간대 미확인 ($durationText)"
                }
                Text(
                    text = timeSpanText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

            if (routeOverview != null) {
                Spacer(Modifier.height(12.dp))
                TripRouteOverview(routeOverview)
                if (photos.isNotEmpty()) TextButton(onClick = { onViewAllClick?.invoke(photos) ?: onPhotoClick(photos.first()) }) {
                    Text("사진 ${photos.size}장 보기")
                }
            } else if (photos.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                PhotoVisualHierarchy(photos = photos, onPhotoClick = onPhotoClick, onViewAllClick = onViewAllClick)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MovementCard(
    segment: MovementSegment,
    photos: List<MediaItem>,
    onCardClick: () -> Unit,
    onEditTransportClick: () -> Unit,
    onPhotoClick: (MediaItem) -> Unit,
    onViewAllClick: ((List<MediaItem>) -> Unit)? = null
) {
    val distanceKm = String.format(java.util.Locale.US, "%.1f", segment.distanceMeters / 1000.0)
    val durationText = TimeUtils.formatDuration(segment.durationMillis)
    val speedText = String.format(java.util.Locale.US, "%.1f km/h", segment.averageSpeedKmh)
    val displayMode = segment.effectiveMode

    val startZone = segment.startTimezoneId?.let {
        try { ZoneId.of(it) } catch (_: Exception) { null }
    }
    val endZone = segment.endTimezoneId?.let {
        try { ZoneId.of(it) } catch (_: Exception) { null }
    }
    val startInstant = Instant.ofEpochMilli(segment.startTimestampEpochMs)
    val endInstant = Instant.ofEpochMilli(segment.endTimestampEpochMs)

    val timeSpanText = when {
        startZone != null && endZone != null -> {
            val formattedSpan = TimeUtils.formatMovementTimeSpan(startInstant, startZone, endInstant, endZone)
            "$formattedSpan (평균 $speedText)"
        }
        startZone != null && endZone == null -> {
            val startStr = TimeUtils.formatTime(startInstant, startZone)
            "$startStr 출발 (도착 시간대 미확인, 평균 $speedText)"
        }
        startZone == null && endZone != null -> {
            val endStr = TimeUtils.formatTime(endInstant, endZone)
            "출발 시간대 미확인 → $endStr (평균 $speedText)"
        }
        else -> {
            "$durationText (시간대 미확인, 평균 $speedText)"
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Transport Mode Badge (Clickable for override)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable(onClick = onEditTransportClick)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(displayMode.emoji, fontSize = 16.sp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = displayMode.diaryLabel + if (segment.isUserOverride) " (직접 선택)" else "",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "이동 수단 변경",
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.6f)
                    )
                }

                Text(
                    text = "$distanceKm km · $durationText",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable(onClick = onCardClick)
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = timeSpanText,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable(onClick = onCardClick)
            )

            if (photos.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                PhotoVisualHierarchy(photos = photos, onPhotoClick = onPhotoClick, onViewAllClick = onViewAllClick)
            }
        }
    }
}

@Composable
private fun ContextualPhotosCard(
    contextLabel: String,
    photos: List<MediaItem>,
    onCardClick: () -> Unit,
    onPhotoClick: (MediaItem) -> Unit,
    onViewAllClick: ((List<MediaItem>) -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📌", fontSize = 16.sp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = contextLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "(${photos.size})",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            PhotoVisualHierarchy(photos = photos, onPhotoClick = onPhotoClick, onViewAllClick = onViewAllClick)
        }
    }
}

@Composable
private fun UnassignedPhotosCard(
    photos: List<MediaItem>,
    onPhotoClick: (MediaItem) -> Unit,
    onViewAllClick: ((List<MediaItem>) -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📷", fontSize = 16.sp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "이날의 다른 사진",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "(${photos.size})",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            PhotoVisualHierarchy(photos = photos, onPhotoClick = onPhotoClick, onViewAllClick = onViewAllClick)
        }
    }
}

@Composable
private fun PhotoVisualHierarchy(
    photos: List<MediaItem>,
    onPhotoClick: (MediaItem) -> Unit,
    onViewAllClick: ((List<MediaItem>) -> Unit)? = null
) {
    val selection = remember(photos) {
        RepresentativeMediaSelector.select(photos, maxThumbnails = 3)
    }

    if (selection.hero == null) return

    if (selection.thumbnails.isEmpty() && selection.extraCount == 0) {
        val photo = selection.hero
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFE2E8F0))
                .clickable { onPhotoClick(photo) }
        ) {
            AsyncImage(
                model = photo.contentUriString,
                contentDescription = photo.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            ConfidencePill(photo, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 1. Hero Image
            val heroPhoto = selection.hero
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFE2E8F0))
                    .clickable { onPhotoClick(heroPhoto) }
            ) {
                AsyncImage(
                    model = heroPhoto.contentUriString,
                    contentDescription = heroPhoto.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                ConfidencePill(heroPhoto, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }

            // 2. Representative Thumbnails + Extra Count Pill
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(selection.thumbnails) { photo ->
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFCBD5E1))
                            .clickable { onPhotoClick(photo) }
                    ) {
                        AsyncImage(
                            model = photo.contentUriString,
                            contentDescription = photo.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        ConfidencePill(photo, modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp))
                    }
                }

                if (selection.extraCount > 0) {
                    item {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable {
                                    if (onViewAllClick != null) {
                                        onViewAllClick(photos)
                                    } else {
                                        onPhotoClick(selection.thumbnails.firstOrNull() ?: selection.hero)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "+${selection.extraCount}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "more",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfidencePill(photo: MediaItem, modifier: Modifier = Modifier) {
    val badgeEmoji = when (photo.locationConfidence) {
        LocationConfidenceLevel.GPS_EXACT -> "🎯 EXIF GPS"
        LocationConfidenceLevel.VISIT_INFERRED -> if (photo.location == null) "앞뒤 사진으로 추정" else "방문 시간으로 추정"
        LocationConfidenceLevel.TIMELINE_INTERPOLATED -> "〰️ 경로"
        else -> "⏱️ 시각"
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Text(badgeEmoji, fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun FullscreenPhotoDialog(
    photo: MediaItem,
    initialShowTechDetails: Boolean = false,
    feedbackTripId: String? = null,
    onToggleRepresentative: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val photoZone = photo.captureTimezoneId?.let {
        try { ZoneId.of(it) } catch (_: Exception) { null }
    }
    var showTechDetails by remember(initialShowTechDetails) { mutableStateOf(initialShowTechDetails) }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val hostView = androidx.compose.ui.platform.LocalView.current
    val hostInsets = remember(configuration, hostView) {
        androidx.core.view.ViewCompat.getRootWindowInsets(hostView)?.getInsets(
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
    }
    val hostSafeArea = WindowInsets(hostInsets?.left ?: 0, hostInsets?.top ?: 0,
        hostInsets?.right ?: 0, hostInsets?.bottom ?: 0)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF090D16))
                .windowInsetsPadding(WindowInsets.safeDrawing.union(hostSafeArea))
        ) {
            // Top App Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }

                Text(
                    text = photo.fileName,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )

                IconButton(onClick = { showTechDetails = !showTechDetails }) {
                    Icon(Icons.Default.Info, contentDescription = "Toggle info", tint = if (showTechDetails) Color(0xFF60A5FA) else Color.White)
                }
            }

            // Main Image
            if (photo.isVideo) ClipVideoPreview(photo, photo.videoClip ?: com.traveler.core.model.VideoClip(), Modifier.fillMaxWidth().weight(1f))
            else AsyncImage(
                model = photo.contentUriString,
                contentDescription = photo.fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth().weight(1f)
                    .clickable(onClick = onDismiss)
            )

            // Bottom Info Overlay / Expandable Panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(16.dp)
            ) {
                val captureTimeStr = when {
                    photo.timestampEpochMs != null && photoZone != null -> {
                        val inst = Instant.ofEpochMilli(photo.timestampEpochMs)
                        "${TimeUtils.formatDate(inst, photoZone)} · ${TimeUtils.formatTime(inst, photoZone)}"
                    }
                    photo.timestampEpochMs != null && photo.assignedDayIso != null -> {
                        "${photo.assignedDayIso} · Capture timezone unknown"
                    }
                    photo.timestampEpochMs != null -> {
                        "Capture date/time uncertain"
                    }
                    else -> {
                        "Capture date/time uncertain"
                    }
                }

                Column(Modifier.fillMaxWidth()
                    .heightIn(max = (configuration.screenHeightDp * .22f).coerceAtLeast(64f).dp)
                    .verticalScroll(rememberScrollState())) {
                Text(
                    text = captureTimeStr,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )

                Text(photo.locationEvidence(), color=Color(0xFFFDE047), fontSize=13.sp)
                photo.visualFeatures?.subjectCandidate?.takeIf { photo.visualFeatures.category != "food" }?.let {
                    Text(if(photo.visualFeatures.geographicHint) "위치와 사진으로 추정 · $it" else "사진 속 명소 후보 · $it",color=Color(0xFF93C5FD),fontSize=13.sp)
                }
                if(feedbackTripId!=null) TasteFeedback(feedbackTripId,photo)
                AnimatedVisibility(visible = showTechDetails) {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Time Source: ${photo.timestampConfidence.name}",
                            color = Color(0xFF93C5FD),
                            fontSize = 12.sp
                        )
                        if (photo.dayAssignmentConfidence != DayAssignmentConfidence.UNKNOWN) {
                            Text(
                                text = "Day Assignment: ${photo.dayAssignmentConfidence.name}${photo.dayAssignmentProvenance?.let { " ($it)" } ?: ""}",
                                color = Color(0xFFFDE047),
                                fontSize = 12.sp
                            )
                        }
                        photo.location?.let { loc ->
                            Text(
                                text = "Coordinates: ${String.format(java.util.Locale.US, "%.5f", loc.latitude)}, ${String.format(java.util.Locale.US, "%.5f", loc.longitude)}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            text = photo.reviewReason() ?: "위치 근거 · ${photo.locationEvidence()}",
                            color = Color(0xFF86EFAC),
                            fontSize = 12.sp
                        )
                    }
                }

                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onToggleRepresentative,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (photo.isRepresentative) Color(0xFFF59E0B) else Color(0xFF334155)
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(
                        text = if (photo.isRepresentative) "★ 대표 사진으로 지정됨" else "☆ 대표 사진으로 지정",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun EditTransportDialog(
    currentMode: TransportMode,
    onSelectMode: (TransportMode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var shared by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("이동 수단 변경") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EditScope(shared) { shared = it }
                for (mode in TransportMode.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectMode(mode, shared) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(mode.emoji, fontSize = 18.sp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = mode.diaryLabel,
                            fontWeight = if (mode == currentMode) FontWeight.Bold else FontWeight.Normal,
                            color = if (mode == currentMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}

@Composable
private fun EditVisitDialog(
    currentName: String,
    onSave: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var text by androidx.compose.runtime.saveable.rememberSaveable(currentName) { mutableStateOf(currentName) }
    var shared by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("장소 이름 수정") },
        text = {
            Column {
                EditScope(shared) { shared = it }
                OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                    label = { Text("장소 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (text.isNotBlank()) {
                        onSave(text.trim(), shared)
                    }
                }
            ) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}

@Composable
private fun AllPhotosGalleryDialog(
    photos: List<MediaItem>,
    onPhotoClick: (MediaItem) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "사진 전체 (${photos.size})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(photos) { photo ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1E293B))
                                .clickable { onPhotoClick(photo) }
                        ) {
                            AsyncImage(
                                model = photo.contentUriString,
                                contentDescription = photo.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            ConfidencePill(photo, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp))
                        }
                    }
                }
            }
        }
    }
}
