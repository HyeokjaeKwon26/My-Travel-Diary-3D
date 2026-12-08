package com.traveler.feature.map

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
internal fun PlaybackOverlays(state: TravelPlaybackState, timeline: TravelStoryTimeline, tripStartDateIso: String?,
    controls: Dp = 0.dp, pause: () -> Unit = {}) {
    val context = LocalContext.current
    val styled = LocalMapTheme.current.styled
    val atlas by produceState<JourneyPlaces?>(null, styled) {
        value = if (styled) withContext(Dispatchers.IO) { JourneyPlaces.load(context) } else null
    }
    val region = if (styled) atlas?.label(state) else null
    var expanded by remember(state.activePhoto?.id) { mutableStateOf(false) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        var headerHeight by remember { mutableStateOf(48.dp) }
        val cardColor = mapHud
        if (state.activePhoto != null) Box(Modifier.fillMaxSize().background(Color(0x47101A22)))
        // In an embedded diary the two rows of player controls can consume 96 dp.
        // Give the image the space normally used by the odometer and day counter.
        val compact = maxHeight < 370.dp && controls > 0.dp && state.activePhoto != null
        if (compact) {
            Row(Modifier.align(Alignment.TopCenter).padding(horizontal = 8.dp, vertical = 4.dp)
                .fillMaxWidth().background(cardColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(region ?: state.currentVisit?.placeName ?: PlaybackOverlayContent.day(state, timeline, tripStartDateIso),
                    Modifier.weight(1f).testTag("playback-info"), color = Atlas.paper, fontSize = 12.sp,
                    lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(PlaybackOverlayContent.date(state, timeline), Modifier.testTag("playback-date"),
                    color = Atlas.brass, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            }
        } else {
            Row(Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth()
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(Modifier.widthIn(max = 168.dp).weight(1f, fill = false).testTag("playback-info")
                    .background(cardColor, RoundedCornerShape(14.dp)).border(1.dp,mapEdge,RoundedCornerShape(14.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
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
                Column(Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * .46f).testTag("playback-date").background(cardColor, RoundedCornerShape(14.dp)).border(1.dp,mapEdge,RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.End) {
                    Text(PlaybackOverlayContent.date(state, timeline), color = Color.White, fontSize = 13.sp, lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(PlaybackOverlayContent.day(state, timeline, tripStartDateIso), color = Atlas.brass,
                        fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
                    if (region != null) {
                        Crossfade(region, animationSpec = tween(180), label = "region") { place ->
                            Text(place, Modifier.testTag("journey-region"), color = Atlas.paper, fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        val top = if (compact) with(density) { 15.sp.toDp() } + 18.dp else headerHeight + 14.dp
        val reserved by animateDpAsState(controls, tween(190), label = "controls inset")
        val bottom = reserved + if (styled) 47.dp else 38.dp
        val available = (maxHeight - top - bottom).coerceAtLeast(0.dp)
        val width = maxWidth
        // Keep the whole image visible. Only the photograph dissolves, never the map surface.
        Crossfade(state.activePhoto, Modifier.fillMaxSize(), tween(205), label = "photograph") { photo ->
            if (photo != null && available >= 24.dp) {
                var failed by remember(photo.contentUriString) { mutableStateOf(false) }
                if (failed) return@Crossfade
                var aspect by remember(photo.contentUriString) { mutableStateOf(1.5f) }
                val size = PlaybackOverlayContent.printSize(aspect, width.value, available.value)
                Box(Modifier.fillMaxSize().padding(top = top, bottom = bottom), contentAlignment = Alignment.Center) {
                    Box(Modifier.testTag("playback-photo-card").background(Atlas.card, RoundedCornerShape(5.dp))
                        .clickable(onClickLabel = "사진 크게 보기") { pause(); expanded = true }.padding(3.dp)) {
                        AsyncImage(model = photo.contentUriString, contentDescription = photo.fileName,
                            contentScale = ContentScale.Fit,
                            onError = { failed = true },
                            onSuccess = { result ->
                                val drawable = result.result.drawable
                                if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
                                    aspect = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                            }, modifier = Modifier.size(size.width.dp, size.height.dp).testTag("playback-photo"))
                    }
                }
            }
        }
        if (expanded) state.activePhoto?.let { photo ->
            Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Box(Modifier.fillMaxSize().background(Color.Black)
                    .clickable(onClickLabel = "여정으로 돌아가기") { expanded = false }) {
                    AsyncImage(model = photo.contentUriString, contentDescription = photo.fileName,
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp).testTag("photo-fullscreen"))
                    Icon(Icons.Default.Close, "닫기", Modifier.align(Alignment.TopEnd).padding(12.dp)
                        .background(Color(0x99000000), RoundedCornerShape(24.dp)).padding(10.dp), tint = Color.White)
                }
            }
        }
    }
}
