package com.traveler.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import com.traveler.core.model.TransportMode
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.traveler.feature.map.renderer.PlaybackOverlayContent
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.story.TravelStoryTimeline

/** A separate overlay, never an offscreen/clipping parent of the map's SurfaceView. */
@Composable
internal fun PlaybackOverlays(state: TravelPlaybackState, timeline: TravelStoryTimeline, tripStartDateIso: String?) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        var headerHeight by remember { mutableStateOf(48.dp) }
        val cardColor = Atlas.hud
        Row(Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth()
            .onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(Modifier.widthIn(max = 168.dp).weight(1f, fill = false).testTag("playback-info")
                .background(cardColor, RoundedCornerShape(14.dp)).border(1.dp,Atlas.edge,RoundedCornerShape(14.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val (icon, mode) = when {
                        state.isRecordingGap -> Icons.Default.MoreHoriz to "기록 없는 구간"
                        state.isTitleCardActive -> Icons.Default.Map to "여정의 시작"
                        state.isEndCardActive -> Icons.Default.Flag to "여정의 끝"
                        state.currentVisit != null -> Icons.Default.Place to (state.currentVisit.placeName ?: "머문 곳")
                        else -> when (state.currentTransportMode) {
                            TransportMode.CAR -> Icons.Default.DirectionsCar to "자동차"
                            TransportMode.WALK -> Icons.Default.DirectionsWalk to "걷기"
                            TransportMode.RUN -> Icons.Default.DirectionsRun to "달리기"
                            TransportMode.AIRPLANE -> Icons.Default.Flight to "비행기"
                            TransportMode.BICYCLE -> Icons.Default.DirectionsBike to "자전거"
                            TransportMode.TRAIN -> Icons.Default.Train to "기차"
                            TransportMode.SUBWAY -> Icons.Default.Subway to "지하철"
                            TransportMode.FERRY -> Icons.Default.DirectionsBoat to "배"
                            TransportMode.BUS -> Icons.Default.DirectionsBus to "버스"
                            else -> Icons.Default.NearMe to "이동 중"
                        }
                    }
                    Icon(icon, null, tint = Atlas.brass, modifier = Modifier.size(16.dp))
                    Text(mode, Modifier.weight(1f), color = Atlas.paper,
                        fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(PlaybackOverlayContent.distance(state), color = Atlas.brass, fontSize = 12.sp, lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                val fraction = (state.currentTraveledDistanceMeters / maxOf(1.0, state.totalTripDistanceMeters)).toFloat().coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = .2f))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Atlas.amber))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.testTag("playback-date").background(cardColor, RoundedCornerShape(14.dp)).border(1.dp,Atlas.edge,RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.End) {
                Text(PlaybackOverlayContent.date(state, timeline), color = Color.White, fontSize = 13.sp, lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(PlaybackOverlayContent.day(state, timeline, tripStartDateIso), color = Atlas.brass,
                    fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            }
        }
        state.activePhoto?.let { photo ->
            key(photo.contentUriString) {
                var aspect by remember { mutableStateOf(1.5f) }
                val top = headerHeight + 20.dp
                val maxPhotoWidth = minOf(180.dp, maxWidth * .38f)
                // Reserve controls and credits; photos have no redundant Stop caption.
                val available = (maxHeight - top - 120.dp).coerceAtLeast(0.dp)
                val maxPhotoHeight = minOf(180.dp, maxHeight * .38f, available)
                if (maxPhotoHeight >= 24.dp) {
                    val fitted = PlaybackOverlayContent.fitPhoto(aspect, 1f, maxPhotoWidth.value, maxPhotoHeight.value)
                    Column(Modifier.align(Alignment.TopEnd).padding(top = top, end = 8.dp)
                        .width(fitted.width.dp + 8.dp).testTag("playback-photo-card")
                        .background(Atlas.card, RoundedCornerShape(6.dp)).padding(4.dp)) {
                        AsyncImage(model = photo.contentUriString, contentDescription = photo.fileName,
                            contentScale = ContentScale.Fit,
                            onSuccess = { result ->
                                val drawable = result.result.drawable
                                if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
                                    aspect = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                            },
                            modifier = Modifier.size(fitted.width.dp, fitted.height.dp).testTag("playback-photo"))

                    }
                }
            }
        }
    }
}
