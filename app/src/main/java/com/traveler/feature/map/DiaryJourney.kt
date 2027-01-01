package com.traveler.feature.map

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.trip.BookImage
import kotlinx.coroutines.flow.MutableStateFlow

// Local convenience only. Never mutate the diary or put playback state into an exported book.
internal class ReadingPosition(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("journey_position", 0)
    fun read(id: String) = prefs.getFloat(id, 0f).takeIf { it > 0f && it < 1f } ?: 0f
    fun save(id: String, progress: Float) {
        if (progress >= 1f) prefs.edit().remove(id).apply()
        else if (progress > 0f) prefs.edit().putFloat(id, progress).apply()
    }
}

internal data class DiaryStop(
    val row: Int, val dayRow: Int, val day: Int, val point: GeoPoint,
    val title: String, val photo: MediaItem?, val episode: String, val time: Long
)

internal fun diaryStops(trip: Trip) = buildList {
    var row = 1
    for (day in trip.days) {
        val header = row++
        for (item in day.items) {
            val index = row++
            fun record(visit: Visit?, segment: MovementSegment?, media: List<MediaItem>, label: String? = null) {
                val photo = media.firstOrNull { it.isRepresentative } ?: media.firstOrNull()
                val location = visit?.location ?: photo?.location ?: segment?.startPoint ?: return
                val title = (if (visit?.hasAutomaticPlaceLabel == true) null else label) ?: visit?.displayPlaceName
                    ?: if (segment != null) "이동 구간" else "방문 장소"
                val episode = when {
                    visit != null -> "ep_visit_" + visit.id
                    segment != null -> "ep_seg_" + segment.id
                    else -> return
                }
                add(DiaryStop(index, header, day.dayIndex, location, title, photo, episode, item.timestampEpochMs))
            }
            when (item) {
                is TripDayItem.VisitItem -> record(item.visit, null, item.photos)
                is TripDayItem.MovementItem -> record(null, item.segment, item.photos)
                is TripDayItem.ContextualPhotosItem -> record(item.parentVisit, item.parentSegment, item.photos, item.contextLabel)
                is TripDayItem.UnassignedPhotosItem -> Unit
            }
        }
    }
}

internal data class ProjectedStop(val stop: DiaryStop, val center: Offset)
internal data class StartJourney(val at: DiaryStop? = null)
internal val LocalDiaryJourney = staticCompositionLocalOf<DiaryJourney?> { null }

internal data class PinViewport(val width: Float, val height: Float, val selected: Int?)

internal class DiaryJourney(trip: Trip, private val position: ReadingPosition) {
    var viewport by mutableStateOf<PinViewport?>(null)

    fun obstacles(width: Int, height: Int): List<DiaryBox> {
        val frame = viewport ?: return emptyList()
        if (frame.width <= 0 || frame.height <= 0) return emptyList()
        val sx = width / frame.width
        val sy = height / frame.height
        val groups = clusterPins(projected.value, frame.selected, frame.width, frame.height)
        if (groups.isEmpty()) return emptyList()
        return buildList {
            for (group in groups) {
                val anchor = group.members.first().center
                add(pinObstacle(group.center.x,group.center.y,anchor.x*frame.width,anchor.y*frame.height,sx,sy))
            }
            // The diary controls are Compose siblings, drawn over the map like the pins.
            add(DiaryBox(0f,0f,144*sx,54*sy))
            add(DiaryBox(width-142*sx,height-64*sy,width.toFloat(),height.toFloat()))
            // The source row is measured separately, even when no pins are visible.
        }
    }

    private val id = trip.id
    val stops = diaryStops(trip)
    private val rows = stops.associateBy { it.row }
    private val days = stops.groupBy { it.dayRow }
    val projected = MutableStateFlow<List<ProjectedStop>>(emptyList())
    var selected by mutableStateOf<DiaryStop?>(null)
    var jump by mutableStateOf<Int?>(null)
    var request by mutableStateOf<StartJourney?>(null)

    fun focus(row: Int) { selected = rows[row] ?: days[row]?.firstOrNull() }
    fun moveTo(row: Int) { focus(row); jump = row }
    fun first(dayRow: Int) = days[dayRow]?.firstOrNull()
    fun resume() = position.read(id)
    fun save(progress: Float) = position.save(id, progress)

    // Both renderers supply their own exact camera transform. Never project points behind the globe.
    fun project(screen: (GeoPoint) -> Offset?) {
        projected.value = stops.mapNotNull { stop ->
            val p = screen(stop.point) ?: return@mapNotNull null
            if (p.x in 0f..1f && p.y in 0f..1f) ProjectedStop(stop, p) else null
        }
    }
}

internal data class PinGroup(val center: Offset, val members: MutableList<ProjectedStop>)

internal fun clusterPins(points: List<ProjectedStop>, selected: Int?, width: Float, height: Float): List<PinGroup> {
    if (width < 100 || height < 132) return emptyList()
    val groups = mutableListOf<PinGroup>()
    val ordered = points.sortedBy { if (it.stop.row == selected) 0 else if (it.stop.photo != null) 1 else 2 }
    for (point in ordered) {
        val x = (point.center.x * width).coerceIn(27f, width - 27f)
        val y = (point.center.y * height - 29f).coerceIn(if (x < 170 && height > 178) 78f else 28f, height - 86f)
        val origin = Offset(x, y)
        val near = groups.firstOrNull { (it.center - origin).getDistanceSquared() < 54f * 54f }
        if (near != null) near.members.add(point)
        else groups.add(PinGroup(origin, mutableListOf(point)))
    }
    return groups
}

@Composable
internal fun DiaryPins(journey: DiaryJourney) {
    val points by journey.projected.collectAsState()
    val active = journey.selected?.row
    var open by remember(journey) { mutableStateOf<PinGroup?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth.value
        val h = maxHeight.value
        SideEffect { journey.viewport = PinViewport(w,h,active) }
        val groups = remember(points, active, w, h) { clusterPins(points, active, w, h) }
        Canvas(Modifier.fillMaxSize()) {
            for (group in groups) {
                val anchor = group.members.first().center
                val end = Offset(anchor.x * size.width, anchor.y * size.height)
                val start = group.center * density
                drawLine(Atlas.deep, start, end, 3.dp.toPx())
                drawLine(Atlas.card, start, end, 1.5.dp.toPx())
                drawCircle(Atlas.pine, 4.dp.toPx(), end)
                drawCircle(Atlas.card, 2.dp.toPx(), end)
            }
        }
        for (group in groups) {
            val stop = group.members.first().stop
            val thumbnail = stop.photo ?: group.members.firstNotNullOfOrNull { it.stop.photo }
            val count = group.members.size
            val focused = stop.row == active
            val desc = "${stop.day}일차 ${stop.title}" + if (count > 1) " 외 ${count - 1}곳" else ""
            Box(Modifier.absoluteOffset((group.center.x-25).dp, (group.center.y-25).dp).size(50.dp)
                .testTag("diary-pin-" + stop.row).semantics { contentDescription = desc; selected = focused }
                .clickable { if (count == 1) journey.moveTo(stop.row) else open = group }) {
                Box(Modifier.align(Alignment.Center).size(if (focused) 50.dp else 42.dp).clip(CircleShape)
                    .background(if (focused) Atlas.brass else Atlas.card)
                    .border(1.dp, Atlas.pine, CircleShape).padding(if (focused) 4.dp else 2.dp),
                    contentAlignment = Alignment.Center) {
                    if (thumbnail != null) BookImage(thumbnail, Modifier.fillMaxSize().clip(CircleShape), true)
                    else Icon(Icons.Default.Place, null, tint = Atlas.pine, modifier = Modifier.size(21.dp))
                }
                if (count > 1) Text(count.toString(), color = Color.White, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 16.sp,
                    modifier = Modifier.align(Alignment.TopEnd).background(Atlas.pine, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
    }
    open?.let { group ->
        AlertDialog(onDismissRequest = { open = null }, title = { Text("이 근처의 기록") },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(group.members, key = { it.stop.row }) { pin ->
                        val stop = pin.stop
                        Row(Modifier.fillMaxWidth().clickable { open = null; journey.moveTo(stop.row) }
                            .padding(vertical = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            stop.photo?.let { BookImage(it, Modifier.size(40.dp).clip(CircleShape), true) }
                            Text("${stop.day}일차  ·  " + stop.title, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }, confirmButton = { TextButton({ open = null }) { Text("닫기") } })
    }
}
