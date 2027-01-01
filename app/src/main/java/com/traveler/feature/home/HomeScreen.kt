package com.traveler.feature.home

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.core.model.Trip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToNewTrip: () -> Unit,
    onNavigateToTripDetail: (String) -> Unit,
    updateViewModel: com.traveler.feature.update.UpdateViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    onOpenChapter: (String, String) -> Unit = { id, _ -> onNavigateToTripDetail(id) },
    onLaunch: (String, String) -> Unit = { id, _ -> onNavigateToTripDetail(id) }
) {
    val library by viewModel.library.collectAsState()
    val trips = library.trips
    if (library.loading || library.failed) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(22.dp), contentAlignment = Alignment.Center) {
            if (library.failed) {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("여행 목록을 열지 못했습니다. 저장 공간을 확인해 주세요.")
                    Button(onClick = viewModel::retryLibrary) { Text("다시 불러오기") }
                }
            } else {
                val show by produceState(false) { kotlinx.coroutines.delay(160); value = true }
                if (show) Column(Modifier.fillMaxSize().testTag("library-loading"),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("여행을 불러오고 있습니다", style = MaterialTheme.typography.titleLarge)
                    repeat(3) {
                        Spacer(Modifier.fillMaxWidth().height(158.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp)))
                    }
                }
            }
        }
        return
    }
    val sort by viewModel.sort.collectAsState()
    val ascending by viewModel.ascending.collectAsState()
    var archivePage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<LibrarySection?>(null) }
    var shelfOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var atlasOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (atlasOpen) {
        com.traveler.feature.atlas.AtlasScreen(viewModel, trips, { atlasOpen=false }) { id, day -> onLaunch(id, "day-$day") }
        return
    }
    if (shelfOpen) {
        TravelShelfScreen(viewModel, trips, close = { shelfOpen = false }, open = onOpenChapter)
        return
    }
    archivePage?.let { LibraryManagerDialog(onNavigateToTripDetail, { archivePage = null }, it) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LibraryBar({ updateViewModel.check() }, { archivePage = LibrarySection.BACKUP }) { compact ->
                TaskCenterButton(onNavigateToTripDetail, trips, compact)
            }
        },
        bottomBar = {
            if (trips.isEmpty()) MigrationButton(enabled = true, onImport = { archivePage = LibrarySection.RESTORE })
            else Surface {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.End) {
                    Button(onClick = onNavigateToNewTrip) {
                        Icon(Icons.Default.Add, contentDescription = "New Trip")
                        Text("새 여행")
                    }
                }
            }
        }
    ) { paddingValues ->
        var tripPendingDelete by remember { mutableStateOf<Trip?>(null) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (trips.isEmpty()) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val recover = remember(archivePage) { com.traveler.core.media.TripTrash.ids(context).isNotEmpty() }
                EmptyStateView(if (recover) ({ archivePage = LibrarySection.TRASH }) else null, onNavigateToNewTrip)
            } else {
                AlbumLibrary(viewModel, trips, sort, ascending, onNavigateToTripDetail, onLaunch,
                    atlas = { atlasOpen = true }, shelf = { shelfOpen = true }, remove = { tripPendingDelete = it }, migration = { archivePage = LibrarySection.RESTORE })
            }

            // P0-01: Delete confirmation dialog for personal travel data privacy
            val tripToDelete = tripPendingDelete
            if (tripToDelete != null) {
                AlertDialog(
                    onDismissRequest = { tripPendingDelete = null },
                    title = { Text("‘${copyTitle(tripToDelete)}’ 여행을 휴지통에 넣을까요?") },
                    text = {
                        Text("휴지통으로 이동합니다. 여행과 앱 보관 사진은 유지되며 백업·복원·휴지통 화면에서 되살릴 수 있습니다.")
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                viewModel.deleteTrip(tripToDelete.id)
                                tripPendingDelete = null
                            }
                        ) {
                            Text("휴지통으로 이동", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { tripPendingDelete = null }) {
                            Text("취소")
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripCard(
    trip: Trip,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trip-card-${trip.id}")
            .clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = copyTitle(trip),
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "📅 ${trip.startDateIso} ~ ${trip.endDateIso}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )

            Spacer(modifier = Modifier.height(12.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val distanceKm = String.format(java.util.Locale.US, "%.1f", trip.totalDistanceMeters / 1000.0)
                BadgeInfo(icon = "📍", label = "$distanceKm km")
                BadgeInfo(icon = "📷", label = "사진·영상 ${trip.totalMediaCount}개")
                BadgeInfo(icon = "📌", label = "방문 기록 ${trip.visitSummary.visitCount}회")
            }

            val summary = trip.visitSummary
            if (summary.visitCount > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (summary.representativeNames.isEmpty()) "장소 이름 정보 부족" else buildString {
                        append(if (summary.hasApproximateRegions) "주요 방문 지역: " else "대표 장소: ")
                        append(summary.representativeNames.joinToString(" · "))
                        if (summary.otherNamedPlaceCount > 0) append(" 외 ${summary.otherNamedPlaceCount}곳")
                    },
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                if (summary.unresolvedVisitCount > 0 && summary.representativeNames.isNotEmpty()) {
                    Text("지역을 확인하지 못한 방문 ${summary.unresolvedVisitCount}회",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun BadgeInfo(icon: String, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text = icon, fontSize = 12.sp)
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun EmptyStateView(onRestore: (() -> Unit)? = null, onNewTrip: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Map,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (onRestore != null) "휴지통에 여행이 있습니다" else "첫 여행을 기록해 보세요",
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (onRestore != null) "휴지통에서 되살리면 여행과 앱에 보관한 사진을 다시 볼 수 있습니다." else "사진만 고르거나 Google 지도 타임라인을 함께 불러와 첫 여행 일기를 만들어 보세요.",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        if (onRestore != null) OutlinedButton(onRestore) { Text("휴지통 열기") }
        Button(onClick = onNewTrip) {
            Icon(Icons.Default.Add, contentDescription = "New Trip")
            Spacer(modifier = Modifier.width(8.dp))
            Text("여행 만들기")
        }
    }
}

@Composable internal fun copyTitle(trip: Trip): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val stamp = androidx.compose.runtime.remember(trip.id) {
        com.traveler.core.media.BackupCatalog.copyLabel(context, trip.id)
    }
    return if (stamp == null) trip.title else "$stamp · ${trip.title}"
}
