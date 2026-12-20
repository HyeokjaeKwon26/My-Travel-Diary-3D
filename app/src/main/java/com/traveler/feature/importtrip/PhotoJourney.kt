package com.traveler.feature.importtrip

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.traveler.core.common.geo.*
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID

internal object PhotoJourney {
    private val clock = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss").withResolverStyle(java.time.format.ResolverStyle.STRICT)

    /** A repeated hour needs independent evidence. A nonexistent hour stays unresolved. */
    internal fun captureInstant(wall: LocalDateTime?, zone: ZoneId, taken: () -> Long?): Instant? {
        if (wall == null) return taken()?.takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        val offsets = zone.rules.getValidOffsets(wall)
        if (offsets.size == 1) return wall.toInstant(offsets.single())
        if (offsets.isEmpty()) return null
        val absolute = taken()?.takeIf { it > 0 } ?: return null
        return offsets.map { wall.toInstant(it) }.singleOrNull {
            kotlin.math.abs(it.toEpochMilli() - absolute) <= 2_000
        }
    }

    fun read(context: Context, uri: Uri, key: String, localTime:Boolean=true): MediaItem {
        require(uri.scheme == "content") { "사진 앱에서 이미지를 선택해 주세요." }
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)?.takeIf { it.startsWith("image/") } ?: error("이미지 파일만 선택할 수 있습니다.")
        val exif = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it) } }.getOrNull()
        val geo = exif?.latLong?.let { runCatching { GeoPoint(it[0], it[1]) }.getOrNull() }
        fun field(name: String) = runCatching {
            resolver.query(uri, arrayOf(name), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        val name = field(OpenableColumns.DISPLAY_NAME) ?: "photo.jpg"
        val wall = runCatching { LocalDateTime.parse(exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL), clock) }.getOrNull()
        val offset = runCatching { ZoneOffset.of(exif?.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)) }.getOrNull()
        val placeZone = if (localTime && offset==null && geo!=null)
            com.traveler.core.common.time.GeoTimezoneEngine.getTimezoneForLocation(geo) else null
        val zone = offset ?: placeZone ?: ZoneId.systemDefault()
        val instant = captureInstant(wall,zone) { field(MediaStore.Images.Media.DATE_TAKEN)?.toLongOrNull() }
        val day = instant?.atZone(zone)?.toLocalDate()?.takeIf { it.year in 1800..2200 }
        return MediaItem(key, uri.toString(), name, mime, instant?.takeIf { day != null }?.toEpochMilli(),
            when {
                day == null -> TimestampConfidence.UNKNOWN
                wall == null -> TimestampConfidence.MEDIASTORE
                offset != null -> TimestampConfidence.EXIF_EXACT
                else -> TimestampConfidence.EXIF_LOCAL
            }, zone.id, geo, if (geo == null) LocationConfidenceLevel.TIME_ONLY else LocationConfidenceLevel.GPS_EXACT,
            assignedDayIso = day?.toString(), dayAssignmentConfidence = when {
                day == null -> DayAssignmentConfidence.UNKNOWN
                offset != null && wall != null -> DayAssignmentConfidence.EXACT
                else -> DayAssignmentConfidence.CONTEXTUAL
            }, dayAssignmentProvenance = if (wall != null && instant == null) "EXIF_DST_UNRESOLVED" else if (placeZone!=null) "CAPTURE_GPS_ZONE" else if (wall != null && offset == null) "EXIF_LOCAL_DEVICE_ZONE" else "PHOTO_IMPORT")
    }

    fun compose(id: String, source: List<MediaItem>, fallback: LocalDate?, title: String): Trip {
        require(source.isNotEmpty())
        val media = source.distinctBy { it.contentUriString }.map {
            if (it.assignedDayIso != null || fallback == null) it else it.copy(assignedDayIso = fallback.toString(),
                dayAssignmentConfidence = DayAssignmentConfidence.CONTEXTUAL, dayAssignmentProvenance = "USER_DATE")
        }
        val days = media.mapNotNull { it.assignedDayIso }.sorted()
        require(days.isNotEmpty()) { "촬영일이 없는 사진입니다. 사진을 고르기 전에 여행 날짜를 입력해 주세요." }
        require(LocalDate.parse(days.last()).toEpochDay() - LocalDate.parse(days.first()).toEpochDay() <= 3660) {
            "촬영일이 10년 이상 떨어져 있습니다. 날짜별로 나눠서 선택해 주세요."
        }
        val located = media.filter { it.location != null && it.timestampEpochMs != null && it.assignedDayIso != null }
            .sortedBy { it.timestampEpochMs }
        val groups = mutableListOf<MutableList<MediaItem>>()
        for (photo in located) {
            val prev = groups.lastOrNull()
            if (prev == null || prev.first().assignedDayIso != photo.assignedDayIso ||
                GeodesicUtils.distanceMeters(prev.first().location!!, photo.location!!) > 175 ||
                photo.timestampEpochMs!! - prev.last().timestampEpochMs!! > 3600000)
                groups.add(mutableListOf(photo))
            else prev.add(photo)
        }
        val matched = mutableMapOf<String, String>()
        val cities = linkedSetOf<String>()
        val countries = linkedSetOf<String>()
        val visits = groups.mapIndexed { i, group ->
            val first = group.first()
            val point = first.location!!
            val city = OfflineCityResolver.resolveNearestCity(point, 25.0)
            city?.let { cities.add(it.name); if (it.country.isNotBlank()) countries.add(it.country) }
            val label = WorldPlaces.visitName(point) ?: city?.name
            val visit = Visit("photo_${id}_$i", placeName = label, location = point,
                startTimestampEpochMs = first.timestampEpochMs!!, endTimestampEpochMs = group.last().timestampEpochMs!!,
                timezoneId = first.captureTimezoneId)
            group.forEach { matched[it.id] = visit.id }
            visit
        }
        val legs = visits.zipWithNext().mapIndexedNotNull { i, (a,b) ->
            val elapsed = b.startTimestampEpochMs - a.endTimestampEpochMs
            val distance = GeodesicUtils.distanceMeters(a.location,b.location)
            if (elapsed <= 0 || distance < 175 || elapsed > 86400000 || distance / elapsed * 3600 > 1250) null
            else MovementSegment("line_${id}_$i", a.endTimestampEpochMs,b.startTimestampEpochMs,
                a.location,b.location, distanceMeters = distance, durationMillis = elapsed,
                transport = TransportPrediction(TransportMode.UNKNOWN, 0f, "촬영 지점 사이의 추정 구간"),
                startTimezoneId = a.timezoneId, endTimezoneId = b.timezoneId,
                geometryProvenance = GeometryProvenance.ESTIMATED_GEODESIC)
        }
        val items = PhotoBrackets.assign(media.map { it.copy(matchedVisitId = matched[it.id]) })
        val diary = TripRepositoryImpl.reconstructDays(visits, legs, items, days.first(), days.last())
        return Trip(id, title.trim().ifBlank { cities.firstOrNull()?.let { "$it 여행" } ?: "사진으로 남긴 여행" },
            days.first(), days.last(), legs.sumOf { it.distanceMeters }, cities.toList(), countries.toList(),
            diary, items.filter { it.assignedDayIso == null }, items.size)
    }

    suspend fun save(context: Context, repository: TripRepositoryImpl, uris: List<Uri>, fallback: LocalDate?,
        title: String, localTime:Boolean=true, progress: (String) -> Unit): Trip = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val files = uris.distinct()
        require(files.size in 1..TripMediaFiles.MAX_MEDIA)
        val media = files.mapIndexed { i, uri ->
            ensureActive()
            progress("촬영 정보 확인   ${i+1} / ${files.size}")
            val item = read(context, uri, "pic_${id}_$i",localTime)
            val probe = MediaBitmapDecoder.decode(context, item, 96, 96)
                ?: error("${i+1}번째 사진을 읽을 수 없습니다. 원본을 확인해 주세요.")
            probe.recycle()
            item
        }
        val trip = compose(id, media, fallback, title)
        var saved = false
        try {
            TripMediaFiles.keep(context, trip) { n, total -> progress("앱에 원본 보관   $n / $total") }
            ensureActive()
            withContext(NonCancellable) {
                repository.saveTrip(trip)
                saved = true
            }
            trip
        } finally {
            if (!saved) withContext(NonCancellable) { TripMediaFiles.delete(context, id) }
        }
    }
}
