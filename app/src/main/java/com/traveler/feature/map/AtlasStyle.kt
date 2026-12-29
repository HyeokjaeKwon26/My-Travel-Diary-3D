package com.traveler.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.feature.map.story.TravelStoryTimeline
import java.util.Locale

internal object Atlas {
    val paper = Color(0xFFF4EFE6)
    val card = Color(0xFFFBF8F2)
    val well = Color(0xFFE9E1D3)
    val rule = Color(0xFFD5CBB8)
    val pine = Color(0xFF1E4638)
    val deep = Color(0xFF153228)
    val tint = Color(0xFFE0EAE4)
    val ink = Color(0xFF1C2320)
    val secondary = Color(0xFF48544E)
    val amber = Color(0xFFD9822B)
    val brass = Color(0xFFF4B860)
    val copper = Color(0xFF8A4B10)
    val midnight = Color(0xFF112233)
    val hud = Color(0xE3101A22)
    val edge = Color(0x36F4EFE6)
    val palette = lightColorScheme(
        primary = pine, onPrimary = card, primaryContainer = tint, onPrimaryContainer = deep,
        secondary = copper, secondaryContainer = well, onSecondaryContainer = ink,
        tertiary = copper, tertiaryContainer = well, onTertiaryContainer = ink,
        surface = card, onSurface = ink, surfaceVariant = well, onSurfaceVariant = secondary,
        background = paper, onBackground = ink, surfaceTint = pine,
        surfaceContainerLow = card, surfaceContainer = paper, surfaceContainerHigh = well,
        outline = Color(0xFF827967), outlineVariant = rule, error = Color(0xFFA63A2B))
}

internal data class JourneyMarks(val days: List<Float> = emptyList(), val photos: List<Float> = emptyList())

@Composable
internal fun JourneyRule(progress: Float, marks: JourneyMarks, modifier: Modifier = Modifier) {
    Canvas(modifier.height(14.dp)) {
        val y = size.height / 2
        val end = progress.coerceIn(0f, 1f) * size.width
        val line = 1.dp.toPx()
        val dim = Atlas.paper.copy(alpha = .4f)
        for (dy in listOf(-1.6f,1.6f))
            drawLine(dim, Offset(0f,y+dy*line), Offset(size.width,y+dy*line), line*.75f)
        if (end > 0f) drawLine(Brush.horizontalGradient(listOf(Atlas.amber,Atlas.brass)),
            Offset(0f,y), Offset(end,y), line*3, StrokeCap.Round)
        var prior = -12f*line
        for (p in marks.photos) {
            val x = p * size.width
            if (x-prior < 7*line) continue
            drawCircle(Atlas.brass, 1.65f*line, Offset(x,y-2*line))
            prior = x
        }
        prior = -12f*line
        for (p in marks.days) {
            val x = p * size.width
            if (x-prior < 5*line) continue
            drawLine(Atlas.card, Offset(x,y-4.8f*line),Offset(x,y+4.8f*line),line*1.4f,StrokeCap.Round)
            prior = x
        }
    }
}

@Composable
internal fun BoxScope.AtlasOverview(timeline: TravelStoryTimeline, edition: String, play: () -> Unit) {
    val km = remember(timeline) { String.format(Locale.US, "%,.1f km", timeline.totalTripDistanceMeters / 1000) }
    Row(Modifier.align(Alignment.TopStart).padding(12.dp)
        .background(mapHud, RoundedCornerShape(12.dp)).border(1.dp, mapEdge, RoundedCornerShape(12.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(edition, color = Atlas.brass, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Spacer(Modifier.padding(horizontal = 9.dp).height(13.dp).width(1.dp).background(mapEdge))
        Text(km, color = Atlas.paper, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
    val diary = LocalDiaryJourney.current
    val selected = diary?.selected
    Button(onClick = {
        if (diary != null && selected != null) diary.request = StartJourney(selected) else play()
    }, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 12.dp)
        .heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = Atlas.pine),
        shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp)) {
        Icon(Icons.Default.PlayArrow, "Start Playback", tint = Atlas.brass, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(4.dp))
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 400
        Text(if (selected == null) "여정 재생" else "여기서 재생", color = Atlas.card, fontWeight = FontWeight.SemiBold,
            fontSize = if (narrow) (14f / scale.coerceAtLeast(1f)).sp else 14.sp)
    }
}
