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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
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
internal fun PlaybackOverlays(frames: State<TravelPlaybackState>, timeline: TravelStoryTimeline, tripStartDateIso: String?,
    controls: Dp = 0.dp, browse:(()->Unit)?=null, speed: Float = 1f, pause: () -> Unit = {}) {
    val context = LocalContext.current
    val open = if(browse!=null) Modifier.clickable(onClickLabel="여정 둘러보기",onClick=browse) else Modifier
    val styled = LocalMapTheme.current.styled
    val atlas by produceState<JourneyPlaces?>(null, context) {
        value = withContext(Dispatchers.IO) { JourneyPlaces.load(context) }
    }
    val resolver by produceState<PlaceResolver?>(null,context,timeline) {
        value=null
        value=withContext(Dispatchers.IO) { PlaceResolver.load(context.applicationContext,timeline) }
    }
    val start = remember(timeline, tripStartDateIso) { PlaybackOverlayContent.start(timeline, tripStartDateIso) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val broad = maxWidth >= 592.dp && density.fontScale <= 1.42f
        val short = maxHeight < 370.dp && controls > 0.dp
        val state = remember(frames, timeline, broad, short, speed) {
            derivedStateOf(structuralEqualityPolicy()) {
                playbackHeader(frames.value, timeline, resolver, atlas, broad, short, speed)
            }
        }.value
        val cue = state.cue
        val region = state.region
        val country = state.country
        val day = remember(state.calendar, start) { state.calendar.day(start) }
        val date = remember(state.calendar) { state.calendar.date() }
        var expanded by androidx.compose.runtime.saveable.rememberSaveable(state.activePhoto?.id) { mutableStateOf(false) }
        var headerHeight by remember { mutableStateOf(48.dp) }
        val cardColor = mapHud
        if (state.activePhoto != null) Box(Modifier.fillMaxSize().background(Color(0x47101A22)))
        // Leave the space normally used by the odometer to the photograph.
        val compact = short && state.activePhoto != null
        val displayArea = !compact && region != null
        if (displayArea && broad) {
            RegionMark(region!!,country,Modifier.align(Alignment.TopCenter)
                .padding(top = 8.dp).width((maxWidth-364.dp).coerceAtMost(320.dp)))
        }
        if (maxWidth < 360.dp && state.activePhoto == null) {
            // Reserve two short rows across the full map. Separate side cards can
            // starve the region label and collide with attribution above controls.
            val scale = density.fontScale.coerceAtLeast(1f)
            val place = region ?: state.currentVisit?.displayPlaceName ?: day
            Column(Modifier.align(Alignment.TopCenter).padding(6.dp).fillMaxWidth()
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                .testTag("playback-info").background(cardColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp)) {
                Text(place, Modifier.testTag("journey-region"), color = Atlas.paper,
                    fontWeight = FontWeight.Bold, fontSize = (15f / scale).sp, lineHeight = (18f / scale).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(cue?.line ?: state.distance, Modifier.weight(1f), color = Atlas.brass,
                        fontSize = (13f / scale).sp, lineHeight = (16f / scale).sp, maxLines = 1)
                    Text(date+(if(browse!=null) " ›" else ""), Modifier.testTag("playback-date").then(open),
                        color = Atlas.paper, fontSize = (12f / scale).sp, lineHeight = (16f / scale).sp, maxLines = 1)
                }
            }
        } else if (compact) {
            Row(Modifier.align(Alignment.TopCenter).padding(horizontal = 8.dp, vertical = 4.dp)
                .fillMaxWidth().background(cardColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(region ?: state.currentVisit?.displayPlaceName ?: day,
                    Modifier.weight(1f).testTag(if (region == null) "playback-info" else "journey-region"), color = Atlas.paper, fontSize = 12.sp,
                    lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(date+(if(browse!=null) " ›" else ""), Modifier.testTag("playback-date").then(open),
                    color = Atlas.brass, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            }
        } else {
            Row(Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth()
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(Modifier.widthIn(max = if (displayArea && !broad) this@BoxWithConstraints.maxWidth*.63f else 168.dp)
                    .weight(1f, fill = false).testTag("playback-info")
                    .background(cardColor, RoundedCornerShape(14.dp)).border(1.dp,mapEdge,RoundedCornerShape(14.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (displayArea && !broad) {
                        Text(region!!, Modifier.testTag("journey-region"), color = Atlas.paper,
                            fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val (icon, mode) = when {
                            state.isRecordingGap -> Icons.Default.MoreHoriz to "기록 없는 구간"
                            state.isTitleCardActive -> Icons.Default.Map to "여정의 시작"
                            state.isEndCardActive -> Icons.Default.Flag to "여정의 끝"
                            state.currentVisit != null -> Icons.Default.Place to (state.currentVisit.displayPlaceName ?: "머문 곳")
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
                        Text(cue?.line ?: if (displayArea && !broad) state.distance else mode,
                            Modifier.weight(1f), color = Atlas.paper,
                            fontSize = if (this@BoxWithConstraints.maxWidth < 360.dp)
                                (13f / density.fontScale.coerceIn(1f, 1.7f)).sp else 13.sp,
                            lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if ((!displayArea || broad) && cue?.evidence!=PlaceEvidence.PRIVATE) Text(state.distance, color = Atlas.brass, fontSize = 12.sp, lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Canvas(Modifier.fillMaxWidth().height(2.dp).graphicsLayer()) {
                        val frame = frames.value
                        val fraction = (frame.currentTraveledDistanceMeters /
                            maxOf(1.0, frame.totalTripDistanceMeters)).toFloat().coerceIn(0f, 1f)
                        val width = (size.width * fraction).roundToInt().toFloat()
                        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                        drawRect(Color.White.copy(alpha = .2f))
                        drawRect(Atlas.amber, Offset(left, 0f), Size(width, size.height))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * .46f).testTag("playback-date").then(open).background(cardColor, RoundedCornerShape(14.dp)).border(1.dp,mapEdge,RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.End) {
                    Text(date+(if(browse!=null) " ›" else ""), color = Color.White, fontSize = 13.sp, lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(day+(if(browse!=null) " · 경로" else ""), color = Atlas.brass,
                        fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
                    if (displayArea && !broad && country != null)
                        Text(country, color = Atlas.paper, fontSize = 12.sp, lineHeight = 15.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val top = if (compact) with(density) { 15.sp.toDp() } + 18.dp else maxOf(headerHeight,if (displayArea && broad) 55.dp else 0.dp) + 14.dp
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
                    var zoom by remember(photo.id) { mutableStateOf(1f) }
                    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
                    AsyncImage(model = photo.contentUriString, contentDescription = photo.fileName,
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp)
                            .testTag("photo-fullscreen")
                            .pointerInput(photo.id) {
                                detectTransformGestures { centroid, pan, factor, _ ->
                                    val next = (zoom * factor).coerceIn(1f, 5f)
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val anchor = centroid - center
                                    val pos = anchor + (offset - anchor) * (next / zoom) + pan
                                    val limit = center * (next - 1f)
                                    offset = Offset(pos.x.coerceIn(-limit.x, limit.x), pos.y.coerceIn(-limit.y, limit.y))
                                    zoom = next
                                }
                            }
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offset.x
                                translationY = offset.y
                            })
                    Icon(Icons.Default.Close, "닫기", Modifier.align(Alignment.TopEnd).padding(12.dp)
                        .background(Color(0x99000000), RoundedCornerShape(24.dp)).padding(10.dp), tint = Color.White)
                }
            }
        }
    }
}


@Composable
private fun RegionMark(name: String, country: String?, modifier: Modifier) {
    val paper = Color(0xFFFFF8E6)
    val gold = Color(0xFFFFD181)
    val dark = mapHud.copy(alpha = 1f)
    // One text node per line. Never overlap names or animate the card itself.
    val place = name
    val nation = country
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val w=size.width
                val h=size.height
                val cut=8.dp.toPx()
                val path=Path().apply {
                    moveTo(cut,0f);lineTo(w-cut,0f);lineTo(w,cut);lineTo(w,h-cut)
                    lineTo(w-cut,h);lineTo(cut,h);lineTo(0f,h-cut);lineTo(0f,cut);close()
                }
                drawPath(path,Brush.verticalGradient(listOf(dark,dark.copy(alpha=.94f))))
                drawPath(path,gold.copy(alpha=.88f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                for (x in listOf(10.dp.toPx(),w-10.dp.toPx())) {
                    val y=h*.5f
                    val r=2.55.dp.toPx()
                    drawPath(Path().apply { moveTo(x,y-r);lineTo(x+r,y);lineTo(x,y+r);lineTo(x-r,y);close() },gold)
                }
            }
            Column(Modifier.padding(horizontal=22.dp,vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                if (nation!=null && nation!=place) Row(verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    Spacer(Modifier.width(18.dp).height(1.dp).background(gold.copy(alpha=.56f)))
                    Text(nation,color=gold,fontSize=11.sp,fontWeight=FontWeight.SemiBold,letterSpacing=1.4.sp,
                        lineHeight=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
                    Spacer(Modifier.width(18.dp).height(1.dp).background(gold.copy(alpha=.56f)))
                }
                Text(place,Modifier.testTag("journey-region"),color=paper,fontSize=20.sp,
                    lineHeight=25.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
