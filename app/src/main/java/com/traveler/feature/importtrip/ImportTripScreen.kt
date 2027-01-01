package com.traveler.feature.importtrip

import android.Manifest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.traveler.core.media.MediaAccessCapabilities
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportTripScreen(
    viewModel: ImportTripViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToTripDetail: (String) -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    var selectedFileUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var tripTitle by rememberSaveable { mutableStateOf("") }
    var suggestTitle by rememberSaveable { mutableStateOf(true) }
    var startDateText by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(7).toString()) }
    var endDateText by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var dateError by rememberSaveable { mutableStateOf<String?>(null) }

    var mediaCapabilities by remember { mutableStateOf(MediaAccessCapabilities.checkCapabilities(context)) }

    var method by rememberSaveable { mutableIntStateOf(0) }
    var restore by rememberSaveable { mutableStateOf(false) }
    var localTime by rememberSaveable { mutableStateOf(true) }
    if (restore) com.traveler.feature.home.LibraryManagerDialog({ id -> restore=false;onNavigateToTripDetail(id) },{restore=false})
    var photoOptions by rememberSaveable { mutableStateOf(false) }
    var fallback by rememberSaveable { mutableStateOf("") }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.fromPhotos(uris, runCatching { LocalDate.parse(fallback) }.getOrNull(), "", localTime)
    }

    // SAF File Picker
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedFileUri = uri
            selectedFileName = null
        }
    }

    LaunchedEffect(selectedFileUri) {
        val uri = selectedFileUri ?: return@LaunchedEffect
        selectedFileName = withContext(Dispatchers.IO) {
            runCatching {
                val key = android.provider.OpenableColumns.DISPLAY_NAME
                context.contentResolver.query(uri,arrayOf(key),null,null,null)?.use {
                    if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(key)) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "선택한 타임라인 JSON"
        }
    }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        mediaCapabilities = MediaAccessCapabilities.checkCapabilities(context)
    }
    // Permissions launcher (P1-15)
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        mediaCapabilities = MediaAccessCapabilities.checkCapabilities(context)
        val image = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        blocked = mediaCapabilities.images == MediaAccessCapabilities.AccessLevel.DENIED &&
            (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(image) != true
    }

    fun requestMediaPermissions() {
        if (blocked && mediaCapabilities.images == MediaAccessCapabilities.AccessLevel.DENIED) {
            settings.launch(photoSettings(context))
            return
        }
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
            permissions.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            permissions.add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    val completed = uiState as? ImportUiState.Success
    if (completed != null) {
        val finish = {
            viewModel.resetState()
            onNavigateToTripDetail(completed.tripId)
        }
        val created = completed.naming
        if (created == null) LaunchedEffect(completed.tripId) { finish() }
        else com.traveler.feature.trip.TripNamingDialog(created, creating = true, onClose = finish) { title, subtitle, english ->
            viewModel.renameTrip(created.id, title, subtitle, english)
        }
    }

    if (showDatePicker) {
        // Some edge-to-edge Dialog windows report zero Compose insets on Android 15+.
        // Union with the host window's unconsumed system insets so confirmation stays
        // clear of both gesture navigation and the three-button navigation bar.
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val hostView = androidx.compose.ui.platform.LocalView.current
        val hostInsets = remember(configuration, hostView) {
            androidx.core.view.ViewCompat.getRootWindowInsets(hostView)?.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout())
        }
        val hostSafeArea = WindowInsets(hostInsets?.left ?: 0, hostInsets?.top ?: 0,
            hostInsets?.right ?: 0, hostInsets?.bottom ?: 0)
        // Material pickers represent calendar dates at UTC midnight, not local instants.
        val range = rememberDateRangePickerState(
            initialSelectedStartDateMillis = LocalDate.parse(startDateText).toEpochDay() * 86_400_000L,
            initialSelectedEndDateMillis = LocalDate.parse(endDateText).toEpochDay() * 86_400_000L
        )
        androidx.compose.ui.window.Dialog(onDismissRequest = { showDatePicker = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(hostSafeArea)).imePadding().padding(8.dp),
                contentAlignment = Alignment.Center) {
                Surface(modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight(), shape = RoundedCornerShape(20.dp)) {
                    Column {
                        DateRangePicker(state = range, showModeToggle = false, modifier = Modifier.weight(1f),
                            title = { Text("여행 날짜 선택", Modifier.padding(16.dp)) })
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(8.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showDatePicker = false }) { Text("취소") }
                            TextButton(enabled = range.selectedStartDateMillis != null && range.selectedEndDateMillis != null,
                                onClick = {
                                    startDateText = LocalDate.ofEpochDay(range.selectedStartDateMillis!! / 86_400_000L).toString()
                                    endDateText = LocalDate.ofEpochDay(range.selectedEndDateMillis!! / 86_400_000L).toString()
                                    dateError = null
                                    showDatePicker = false
                                }) { Text("날짜 적용") }
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("새 여행", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { if (uiState is ImportUiState.Loading) viewModel.cancelImport() else onNavigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                val style = com.traveler.feature.map.Atlas
                val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360 ||
                    androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.35f
                Text("무엇으로 여행을 만들까요?",fontWeight=FontWeight.Bold,fontSize=if(compact) 16.sp else 22.sp,color=style.deep)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("사진","타임라인","백업 복원").forEachIndexed { i, label ->
                        val choose = { if (i == 2) restore = true else method = i }
                        if (compact) {
                            // Standard chip insets consume a third of each narrow tab.
                            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                            val type = (11f / (scale / 1.6f).coerceAtLeast(1f)).sp
                            OutlinedButton(onClick = choose, modifier = Modifier.weight(if (i == 0) .72f else 1f).semantics { selected = method == i },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (method == i) style.deep else Color.Transparent,
                                    contentColor = if (method == i) style.paper else style.deep),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp)) {
                                Text(label, fontSize = type, maxLines = 1)
                            }
                        } else FilterChip(selected = method == i, onClick = choose,
                            label = { Text(label, fontSize = 14.sp) }, modifier = Modifier.weight(1f))
                    }
                }
                if (method==0) {
                Surface(color = style.deep, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (compact) "사진으로 만들기" else "사진으로 여행 만들기", fontSize = 20.sp, color = style.paper, fontWeight = FontWeight.Bold)
                        Text("타임라인 없이 촬영일별로 정리합니다. 위치가 있는 사진은 지도에 표시하고 촬영 지점을 추정 경로로 잇습니다.",
                            color = style.tint, fontSize = 14.sp)
                        if (photoOptions) {
                            Text("선택한 원본은 앱에 복사합니다. 촬영일이 없으면 아래 날짜를 쓰고, 비워 두면 날짜 미확인으로 보관합니다.",
                                color = style.paper, fontSize = 13.sp)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("시차 정보가 없으면 촬영지 GPS의 시간대 사용",Modifier.weight(1f),color=style.paper,fontSize=13.sp)
                                Switch(localTime,{localTime=it})
                            }
                            TextField(fallback, { fallback = it.take(10) }, label = { Text("날짜가 없는 사진용 · YYYY-MM-DD") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true,
                                isError = fallback.isNotBlank() && runCatching { LocalDate.parse(fallback) }.isFailure)
                            if (fallback.isNotBlank() && runCatching { LocalDate.parse(fallback) }.isFailure)
                                Text("올바른 날짜를 입력하거나 날짜를 비워 주세요. 예) 2026-02-28", color = Color(0xFFFFC3AE))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton({
                                if (!photoOptions) photoOptions = true else photoPicker.launch(arrayOf("image/*"))
                            }, colors = ButtonDefaults.filledTonalButtonColors(disabledContainerColor = Color(0xFFE2E5DE), disabledContentColor = Color(0xFF45544B)),
                                enabled = uiState !is ImportUiState.Loading && (!photoOptions || fallback.isBlank() ||
                                runCatching { LocalDate.parse(fallback) }.isSuccess)) {
                                Text(if (photoOptions) "사진 선택 후 만들기" else "사진만 불러오기")
                            }
                            if (photoOptions) TextButton({ photoOptions = false }) { Text("접기", color = style.brass) }
                        }
                    }
                }
                } else {
                Text("Google 지도 타임라인으로 만들기", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                // Media Permission Banner (P1-06, P1-12 & P1-15)
                when {
                    mediaCapabilities.isQualifiedFullWithoutLocation -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("사진 위치 권한 필요", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("사진은 볼 수 있지만 위치 정보는 읽을 수 없습니다. 위치를 허용하면 여행 경로와 더 정확히 연결할 수 있습니다.", fontSize = 12.sp)
                                }
                                TextButton(onClick = { requestMediaPermissions() }) {
                                    Text(if (blocked) "앱 설정 열기" else "허용하기")
                                }
                            }
                        }
                    }
                    mediaCapabilities.isPhotosOnly -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("사진 연결 완료 · 동영상 권한 없음", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("My Travel Diary 3D can access photos, but not videos.", fontSize = 12.sp)
                                }
                                TextButton(onClick = { requestMediaPermissions() }) {
                                    Text("동영상 추가")
                                }
                            }
                        }
                    }
                    mediaCapabilities.isPartial -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("선택한 사진만 연결됨", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("My Travel Diary 3D can currently see only selected photos.", fontSize = 12.sp)
                                }
                                TextButton(onClick = { requestMediaPermissions() }) {
                                    Text("변경")
                                }
                            }
                        }
                    }
                    mediaCapabilities.isDenied -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(if(compact) "사진 접근" else "사진 권한 필요", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("사진 없이도 여행을 만들 수 있습니다.", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { requestMediaPermissions() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(if (blocked) "앱 설정 열기" else "허용하기", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    else -> Unit
                }

                // Section 1: Timeline File Picker
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "1. 타임라인 파일",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }

                        Text(
                            text = "Google 지도에서 내보낸 타임라인 JSON 파일을 선택하세요.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (selectedFileUri != null) {
                            Text(
                                text = "선택한 파일 · ${selectedFileName ?: "JSON File"}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Button(
                            onClick = { filePickerLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (selectedFileUri == null) "타임라인 JSON 선택" else "파일 변경")
                        }
                    }
                }

                // Section 2: Date Range
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "2. 여행 기간",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }

                        OutlinedTextField(
                            value = tripTitle,
                            onValueChange = { tripTitle = it },
                            label = { Text("여행 제목 (선택)") },
                            placeholder = { Text("예) 2026 동해안 일주") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = suggestTitle, onCheckedChange = { suggestTitle = it })
                            Text("가져온 뒤 지역별 제목과 자동 부제 확인하기", fontSize = 14.sp)
                        }

                        OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.DateRange, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("$startDateText → $endDateText")
                                Text("${java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(startDateText), LocalDate.parse(endDateText)) + 1}일 · 날짜 선택")
                            }
                        }

                        if (dateError != null) {
                            Text(
                                text = dateError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                // Section 3: Generate Action
                Button(
                    onClick = {
                        val start = try {
                            LocalDate.parse(startDateText.trim())
                        } catch (_: Exception) {
                            dateError = "출발일을 YYYY-MM-DD 형식으로 입력하세요."
                            return@Button
                        }
                        val end = try {
                            LocalDate.parse(endDateText.trim())
                        } catch (_: Exception) {
                            dateError = "종료일을 YYYY-MM-DD 형식으로 입력하세요."
                            return@Button
                        }

                        if (start.isAfter(end)) {
                            dateError = "출발일이 종료일보다 늦습니다."
                            return@Button
                        }

                        dateError = null
                        val uri = selectedFileUri
                        if (uri != null) {
                            viewModel.createTripFromUri(uri, start, end, tripTitle, suggestTitle)
                        }
                    },
                    enabled = selectedFileUri != null && uiState !is ImportUiState.Loading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("여행 일기 만들기", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }

                }
                Text("먼저 둘러보기",fontSize=17.sp,fontWeight=FontWeight.Bold,color=style.deep)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                OutlinedButton(onClick = { viewModel.createCanyonDemoTrip() }, modifier = Modifier.fillMaxWidth()) {
                    Text("그랜드 캐니언 · 예시 경로")
                }
                // Quick Demo Generator
                OutlinedButton(
                    onClick = { viewModel.createSampleDemoTrip() },
                    enabled = uiState !is ImportUiState.Loading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FlightTakeoff, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("보스턴과 나이아가라 · 사진이 있는 예시")
                }
            }

            // Loading / Error Overlay
            when (val state = uiState) {
                is ImportUiState.Loading -> {
                    androidx.activity.compose.BackHandler { viewModel.cancelImport() }
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.85f)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            val estimator = remember(state.startedMs) { com.traveler.domain.usecase.ImportProgressEstimator(state.startedMs) }
                            var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
                            LaunchedEffect(state.startedMs) { while(true) { kotlinx.coroutines.delay(1000); now = android.os.SystemClock.elapsedRealtime() } }
                            state.progress?.let { p ->
                                LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth(.8f))
                                Text("${(p.fraction*100).toInt()}%", Modifier.padding(12.dp), style = MaterialTheme.typography.headlineSmall)
                                if (p.completed != null && p.total != null) Text("${p.completed} / ${p.total}")
                                Text(estimator.remaining(p, now), Modifier.padding(8.dp))
                            } ?: CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(text = state.status, modifier = Modifier.padding(16.dp), fontWeight = FontWeight.Medium)
                            TextButton(onClick = { viewModel.cancelImport() }) { Text("취소") }
                        }
                    }
                }
                is ImportUiState.Error -> {
                    AlertDialog(
                        onDismissRequest = { viewModel.resetState() },
                        title = { Text("여행을 만들지 못했습니다") },
                        text = { Text(state.message) },
                        confirmButton = {
                            TextButton(onClick = { viewModel.resetState() }) {
                                Text("확인")
                            }
                        }
                    )
                }
                else -> Unit
            }
        }
    }
}

private fun photoSettings(context: Context) = android.content.Intent(
    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+context.packageName)
)
internal fun openPhotoSettings(context: Context) { context.startActivity(photoSettings(context)) }
