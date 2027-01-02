package com.traveler.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.core.model.Trip
import com.traveler.feature.map.Atlas
import java.util.Locale

// Paint the corners above the GL surface. A clipped/offscreen parent can hide a SurfaceView.
internal fun Modifier.diaryPlate() = padding(horizontal = 12.dp).drawWithContent {
    drawContent()
    val r = 16.dp.toPx()
    val rect = Rect(Offset.Zero, size)
    val frame = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(rect)
        addRoundRect(RoundRect(rect, CornerRadius(r,r)))
    }
    drawPath(frame, Atlas.paper)
    drawRoundRect(Atlas.deep.copy(alpha = .22f), cornerRadius = CornerRadius(r,r),
        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
}

@Composable
internal fun DiaryIndex(trip: Trip, onJump: (Int) -> Unit) {
    val rows = remember(trip.days) {
        var first = 1
        trip.days.map { day -> first.also { first += 1 + day.items.size } }
    }
    if (rows.size > 1) LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rows.size) { i ->
            val day = trip.days[i]
            TextButton(onClick = { onJump(rows[i]) }, shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = Atlas.card)) {
                Box(Modifier.size(6.dp).background(Atlas.amber, RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(7.dp))
                Text("${day.dayIndex}일차", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(7.dp))
                Text(day.dateIso.takeLast(5).replace('-', '.'), fontSize = 12.sp, color = Atlas.secondary)
            }
        }
    }
}

@Composable
internal fun TripSummaryHeader(
    trip: Trip,
    visits: List<com.traveler.core.model.Visit> = emptyList(),
    segments: List<com.traveler.core.model.MovementSegment> = emptyList()
) {
    val playback by produceState<Double?>(null, visits, segments) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val model = com.traveler.feature.map.renderer.TravelMapRenderModel(visits, segments)
            if (model.distanceRestored) com.traveler.feature.map.story.TravelStoryTimeline.playbackDistance(model)
            else null
        }
    }
    val distance = String.format(Locale.US, "%,.1f km", (playback ?: trip.totalDistanceMeters) / 1000.0)
    val metrics = listOf(Triple(Icons.Default.Route, distance, if (playback == null) "이동 거리" else "재생 거리"),
        Triple(Icons.Default.PhotoLibrary, "${trip.totalMediaCount}개", "사진·영상"),
        Triple(Icons.Default.DateRange, "${trip.days.size}일", "여행 기간"))
    val shape = RoundedCornerShape(14.dp)
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().background(Atlas.card,shape).border(1.dp,Atlas.rule,shape)
            .padding(vertical = 12.dp, horizontal = 8.dp)) {
            if (maxWidth.value / LocalDensity.current.fontScale < 300) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    metrics.forEach { (icon,value,label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon,null,Modifier.size(18.dp),tint = Atlas.copper)
                            Text(label, Modifier.weight(1f).padding(start = 8.dp), color = Atlas.secondary)
                            Text(value, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                metrics.forEachIndexed { index,(icon,value,label) ->
                    if (index != 0) Spacer(Modifier.height(36.dp).width(1.dp).background(Atlas.rule))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(icon,null,Modifier.size(15.dp),tint = Atlas.copper)
                            Text(label, color = Atlas.secondary, fontSize = 12.sp)
                        }
                        Text(value, color = Atlas.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
        }
        if (playback != null) {
            val recorded = String.format(Locale.US, "%,.1f km", trip.totalDistanceMeters / 1000.0)
            Text("원본 기록 $recorded · GPS로 확인한 누락 구간을 재생 거리에 포함했습니다.",
                color = Atlas.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
