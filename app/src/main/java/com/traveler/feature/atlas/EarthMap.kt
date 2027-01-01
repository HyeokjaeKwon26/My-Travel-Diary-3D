package com.traveler.feature.atlas

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate
import kotlin.math.*

private val ocean = Color(0xff092636)
private fun EarthView.xy(point: GeoPoint, width: Float, height: Float) =
    project(point)?.let { (x,y) -> Offset(((1+x)*width/2).toFloat(), ((1+y)*height/2).toFloat()) }

@Composable
internal fun EarthMap(data: TravelArchive, globe: Boolean, selected: AtlasDay?, pick: (AtlasDay) -> Unit) {
    val context = LocalContext.current
    val surface by produceState<EarthSurface?>(null) {
        value = withContext(Dispatchers.Default) { EarthSurface.make(context.applicationContext) }
    }
    val paint = remember(surface) { surface?.hardware() }
    var software by remember { mutableStateOf(false) }
    val target = selected?.anchor ?: data.start
    var camera by remember(data,globe,selected) {
        val initial = EarthView(globe, if (globe || selected != null) target?.longitude ?: 0.0 else 0.0,
            if (globe || selected != null) target?.latitude ?: 0.0 else 0.0)
        val scale = if (selected == null || target == null) 1.0 else {
            // Frame the selected trip around the tapped stop, even on short regional routes.
            var extent = 0.0
            fun include(point: GeoPoint) {
                val xy = initial.project(point)
                extent = if (xy == null) 1.0 else maxOf(extent,abs(xy.first),abs(xy.second))
            }
            for (day in data.trips[selected.trip].orEmpty()) {
                day.pins.forEach(::include)
                day.paths.forEach { it.forEach(::include) }
            }
            if (extent < .0001) 3.0 else (.78/extent).coerceIn(1.0,16.0)
        }
        mutableStateOf(initial.move(0.0,0.0,scale))
    }
    var fallback by remember(globe) { mutableStateOf<Pair<EarthView,Bitmap>?>(null) }
    val slow = surface != null && (paint == null || software)
    LaunchedEffect(surface, slow, globe, data, selected) {
        val earth = surface ?: return@LaunchedEffect
        if (slow) snapshotFlow { camera }.conflate().collect { next ->
            fallback = next to withContext(Dispatchers.Default) { earth.raster(next,640,if (globe) 640 else 320) }
        }
    }
    val shown = if (slow) fallback?.first ?: camera else camera
    val pins = remember(data) { data.days.flatMap { day ->
        day.pins.ifEmpty { listOfNotNull(day.anchor) }.map { it to day }
    } }
    val order = remember(data,selected) { data.days.sortedBy { it.trip == selected?.trip } }
    val current by rememberUpdatedState(shown)
    val onPick by rememberUpdatedState(pick)
    val selectedNow by rememberUpdatedState(selected)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ocean)) {
        Box(Modifier.fillMaxWidth().padding(top = if (globe) 12.dp else 0.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.widthIn(max = if (globe) 390.dp else 700.dp).fillMaxWidth(if (globe) .92f else 1f)
                .aspectRatio(if (globe) 1f else 2f).clip(androidx.compose.ui.graphics.RectangleShape)
                .testTag("earth-canvas").semantics { contentDescription = if (globe) "회전 가능한 여행 지구본" else "여행 세계 지도" }
                .pointerInput(data,globe,selected) {
                    detectTransformGestures { _,pan,scale,_ ->
                        val step = if (globe) 120.0 else 360.0
                        camera = camera.move(pan.x*step/size.width,pan.y*step/size.width,scale.toDouble())
                    }
                }.pointerInput(pins, globe, selected, data) {
                    detectTapGestures(onDoubleTap = { camera = camera.move(0.0,0.0,if (camera.zoom > 7) .125 else 2.0) }) { tap ->
                        val hits = pins.mapNotNull { (point,day) ->
                            current.xy(point,size.width.toFloat(),size.height.toFloat())?.let { day to (it-tap).getDistance() }
                        }.filter { it.second <= 24.dp.toPx() }.sortedBy { it.second }.distinctBy { it.first.trip to it.first.date }
                        if (hits.isNotEmpty()) {
                            val i = hits.indexOfFirst { it.first == selectedNow }
                            onPick(hits[(i+1)%hits.size].first)
                        }
                    }
                }) {
                val w = size.width
                val h = size.height
                val native = drawContext.canvas.nativeCanvas
                if (!slow && paint != null && native.isHardwareAccelerated) paint(native,shown,w,h)
                else if (slow) fallback?.second?.let { drawImage(it.asImageBitmap(),dstSize = IntSize(w.roundToInt(),h.roundToInt())) }
                else if (paint != null && !native.isHardwareAccelerated) software = true
                if (globe && shown.zoom == 1.0) drawCircle(Color(0x8896d9da), w/2-1f, style = Stroke(1.dp.toPx()))
                val path = Path()
                for (day in order) {
                    val focus = day.trip == selected?.trip
                    val ink = if (focus) Color(0xffffcc66) else Color(0xff9be8e2)
                    path.reset()
                    for (line in day.paths) {
                        var last: Offset? = null
                        for (p in line) {
                            val pt = shown.xy(p,w,h)
                            if (pt != null) {
                                if (last == null || (!globe && abs(last.x - pt.x) > w*shown.zoom*.5)) path.moveTo(pt.x,pt.y)
                                else path.lineTo(pt.x,pt.y)
                            }
                            last = pt
                        }
                    }
                    drawPath(path, ocean.copy(.65f), style=Stroke((if (focus) 4.dp else 2.dp).toPx()))
                    drawPath(path, ink, style=Stroke((if (focus) 2.4.dp else 1.2.dp).toPx()))
                    val dots = day.pins.ifEmpty { listOfNotNull(day.anchor) }
                    for (p in dots) shown.xy(p,w,h)?.let { pt ->
                        drawCircle(ocean,4.dp.toPx(),pt)
                        drawCircle(ink,2.65.dp.toPx(),pt)
                    }
                }
                (selected?.anchor ?: data.start)?.let { shown.xy(it,w,h) }?.let { pt ->
                    drawCircle(Atlas.brass.copy(.26f),14.dp.toPx(),pt)
                    drawCircle(Color.White,8.dp.toPx(),pt,style=Stroke(1.5.dp.toPx()))
                    drawCircle(Atlas.brass,4.dp.toPx(),pt)
                }
            }
            if (surface == null || (slow && fallback == null)) CircularProgressIndicator(color = Atlas.brass)
        }
        Row(Modifier.padding(horizontal = 10.dp),verticalAlignment = Alignment.CenterVertically) {
            var info by remember { mutableStateOf(false) }
            IconButton({ info=true }) { Icon(Icons.Default.Info,"지도 출처",tint=Color(0xffacd2d6),modifier=Modifier.size(18.dp)) }
            if (info) AlertDialog(onDismissRequest = {info=false}, title={ Text("세계 지도 자료") },
                text={ Text("토지 피복은 MODIS MCD12Q1을 가공한 Rolf Simoes / OpenGeoHub 자료(CC BY-SA 4.0)에 색을 입혔습니다. 음영은 NOAA ETOPO 2022 자료입니다. 핀과 경로는 이 기기의 여행 기록에서 가져옵니다.") },
                confirmButton={ TextButton({ info=false }) { Text("닫기") } })
            Text("핀을 눌러 여행 찾기",Modifier.weight(1f),color=Color(0xffc0d9da),fontSize=12.sp)
            IconButton({ camera=camera.move(0.0,0.0,.6) }) { Icon(Icons.Default.Remove,"축소",tint=Color.White) }
            IconButton({ camera=camera.move(0.0,0.0,1.7) }) { Icon(Icons.Default.Add,"확대",tint=Color.White) }
            IconButton({ camera=EarthView(globe,if(globe) target?.longitude ?: 0.0 else 0.0,
                if(globe) target?.latitude ?: 0.0 else 0.0) }) {
                Icon(Icons.Default.CenterFocusStrong,"처음 배율로",tint=Color.White)
            }
        }
    }
}
