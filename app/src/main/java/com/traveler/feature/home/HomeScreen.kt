package com.traveler.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToNewTrip: () -> Unit,
    onNavigateToTripDetail: (String) -> Unit,
    updateViewModel: com.traveler.feature.update.UpdateViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    onOpenChapter: (String, String) -> Unit = { id, _ -> onNavigateToTripDetail(id) }
) {
    val trips by viewModel.trips.collectAsState()
    val sort by viewModel.sort.collectAsState()
    val ascending by viewModel.ascending.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showLibrary by remember { mutableStateOf(false) }
    var shelfOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (shelfOpen) {
        TravelShelfScreen(viewModel, trips, close = { shelfOpen = false }, open = onOpenChapter)
        return
    }
    if (showLibrary) LibraryManagerDialog(onNavigateToTripDetail) { showLibrary = false }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "My Travel Diary 3D New",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )

                    }
                },
                actions = { com.traveler.feature.update.UpdateButton(updateViewModel); TaskCenterButton(onNavigateToTripDetail); TextButton(onClick = { showLibrary = true }) { Text("백업") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = { MigrationButton(enabled = true, onImport = { showLibrary = true }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNavigateToNewTrip,
                icon = { Icon(Icons.Default.Add, contentDescription = "New Trip") },
                text = { Text("New Travel Story") }
            )
        }
    ) { paddingValues ->
        var tripPendingDelete by remember { mutableStateOf<Trip?>(null) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (trips.isEmpty()) {
                EmptyStateView(onNavigateToNewTrip)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item(key = "sort-controls") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(onClick = { shelfOpen = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("여행 서재")
                            }
                            var expanded by remember { mutableStateOf(false) }
                            Box(Modifier.weight(1f)) {
                                TextButton(onClick = { expanded = true }) { Text("정렬: ${sort.label} ▾") }
                                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                    TripSort.entries.forEach { option ->
                                        DropdownMenuItem(text = { Text(option.label) }, onClick = {
                                            viewModel.setSort(option); expanded = false
                                        })
                                    }
                                }
                            }
                            TextButton(onClick = { viewModel.setSort(sort, !ascending) }) {
                                Text(if (ascending) "↑ 오름차순" else "↓ 내림차순")
                            }
                        }
                    }
                    items(trips, key = { it.id }) { trip ->
                        TripCard(
                            trip = trip,
                            onClick = { onNavigateToTripDetail(trip.id) },
                            onDelete = { tripPendingDelete = trip }
                        )
                    }
                }
            }

            // P0-01: Delete confirmation dialog for personal travel data privacy
            val tripToDelete = tripPendingDelete
            if (tripToDelete != null) {
                AlertDialog(
                    onDismissRequest = { tripPendingDelete = null },
                    title = { Text("Delete \"${tripToDelete.title}\"?") },
                    text = {
                        Text("This removes the saved travel story and its locally stored timeline/media references from My Travel Diary 3D. Original gallery photos are not deleted.")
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
                            Text("Cancel")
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
                    text = trip.title,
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
                BadgeInfo(icon = "📷", label = "${trip.totalMediaCount} photos")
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
private fun EmptyStateView(onNewTrip: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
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
            text = "No Travel Stories Yet",
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Combine your Google Maps Timeline history with gallery photos to generate interactive travel diaries with routes, transport detection, and memories.",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onNewTrip) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Create Your First Story")
        }
    }
}
