package com.traveler.core.model

import com.traveler.core.common.geo.OfflineCityResolver
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

data class TitleIdea(val style: String, val title: String)

/** Resolve only public geographic names. Raw visit labels can be home addresses. */
internal object Regions {
    val korean = mapOf(
        "New York" to "뉴욕", "Boston" to "보스턴", "Erie" to "이리", "Niagara Falls" to "나이아가라 폭포",
        "Toronto" to "토론토", "Montreal" to "몬트리올", "Quebec City" to "퀘벡", "Vancouver" to "밴쿠버",
        "Washington DC" to "워싱턴 D.C.", "Philadelphia" to "필라델피아", "Chicago" to "시카고",
        "San Francisco" to "샌프란시스코", "Los Angeles" to "로스앤젤레스", "Seattle" to "시애틀",
        "San Diego" to "샌디에이고", "Las Vegas" to "라스베이거스", "Miami" to "마이애미",
        "Grand Canyon" to "그랜드 캐니언", "Yosemite" to "요세미티", "Yellowstone" to "옐로스톤",
        "Seoul" to "서울", "Busan" to "부산", "Incheon" to "인천", "Jeju" to "제주", "Seogwipo" to "서귀포",
        "Gyeongju" to "경주", "Gangneung" to "강릉", "Sokcho" to "속초", "Yeosu" to "여수",
        "Daegu" to "대구", "Daejeon" to "대전", "Jeonju" to "전주", "Gwangju" to "광주",
        "Tokyo" to "도쿄", "Kyoto" to "교토", "Osaka" to "오사카", "Sapporo" to "삿포로",
        "Fukuoka" to "후쿠오카", "Okinawa" to "오키나와", "Taipei" to "타이베이", "Hong Kong" to "홍콩",
        "Singapore" to "싱가포르", "Bangkok" to "방콕", "Da Nang" to "다낭", "Hanoi" to "하노이",
        "Paris" to "파리", "London" to "런던", "Rome" to "로마", "Venice" to "베네치아",
        "Barcelona" to "바르셀로나", "Lisbon" to "리스본", "Berlin" to "베를린", "Vienna" to "빈",
        "Prague" to "프라하", "Sydney" to "시드니", "Melbourne" to "멜버른", "Auckland" to "오클랜드"
    )
    private val koreanCities = setOf("Seoul", "Busan", "Incheon", "Jeju", "Seogwipo", "Gyeongju",
        "Gangneung", "Sokcho", "Yeosu", "Daegu", "Daejeon", "Jeonju", "Gwangju")
    private val known = buildMap {
        OfflineCityResolver.MAJOR_CITIES.forEach { put(it.name.lowercase(), it.name) }
        OfflineCityResolver.MAJOR_LANDMARKS.forEach { put(it.name.lowercase(), it.name) }
        korean.forEach { (en, ko) -> put(en.lowercase(), en); put(ko, en) }
        put("제주도", "Jeju"); put("제주시", "Jeju"); put("나이아가라", "Niagara Falls")
        put("nyc", "New York"); put("new york city", "New York")
        put("서울특별시", "Seoul"); put("부산광역시", "Busan"); put("제주특별자치도", "Jeju")
        korean.forEach { (en, ko) -> if (en in koreanCities) put(ko + "시", en) }
    }
    private val privateLabel = Regex("""(?i)\b(home|work|inferred_home|inferred_work)\b|우리집|자택|^집$|직장|회사""")
    fun lookup(raw: String?) = raw?.trim()?.lowercase()?.let(known::get)
    fun resolve(v: Visit): String? {
        if (privateLabel.containsMatchIn(v.placeName.orEmpty())) return null
        return lookup(v.placeName)
            ?: v.placeAddress?.split(',', ' ')?.firstNotNullOfOrNull { token ->
                lookup(token)?.takeIf { it in koreanCities && token.endsWith("시") }
            }
            ?: OfflineCityResolver.resolveNearestCity(v.location, 22.0)?.name
            ?: OfflineCityResolver.resolveNearestLandmark(v.location, 12.0)?.name
    }
}

class TripNaming private constructor(
    private val route: List<String>, private val stay: String?, private val camera: String?,
    private val date: LocalDate?, private val days: Long, private val km: String?,
    private val mode: TransportMode?, private val latitude: Double?
) {
    companion object {
        fun from(trip: Trip): TripNaming {
            val start = runCatching { LocalDate.parse(trip.startDateIso) }.getOrNull()
            val length = runCatching { ChronoUnit.DAYS.between(start, LocalDate.parse(trip.endDateIso)) + 1 }
                .getOrNull()?.takeIf { it > 0 } ?: trip.days.size.toLong().coerceAtLeast(1)
            val visits = linkedMapOf<String, Visit>()
            val photoIds = mutableSetOf<String>()
            val photos = mutableMapOf<String, Int>()
            val distances = mutableMapOf<TransportMode, Double>()
            fun visit(v: Visit, items: List<MediaItem>) {
                visits[v.id] = v
                photos[v.id] = photos.getOrDefault(v.id, 0) + items.count { !it.isVideo && photoIds.add(it.id) }
            }
            for (day in trip.days) for (item in day.items) when (item) {
                is TripDayItem.VisitItem -> visit(item.visit, item.photos)
                is TripDayItem.ContextualPhotosItem -> item.parentVisit?.let { visit(it, item.photos) }
                is TripDayItem.MovementItem -> with(item.segment) {
                    if (!isRecordingGap && distanceMeters.isFinite() && distanceMeters > 0 && effectiveMode != TransportMode.UNKNOWN)
                        distances[effectiveMode] = distances.getOrDefault(effectiveMode, 0.0) + distanceMeters
                }
                else -> Unit
            }
            val duration = linkedMapOf<String, Long>()
            val counts = linkedMapOf<String, Int>()
            var latitude: Double? = null
            for (v in visits.values.sortedBy { it.startTimestampEpochMs }) {
                val name = Regions.resolve(v) ?: continue
                if (latitude == null) latitude = v.location.latitude
                duration[name] = duration.getOrDefault(name, 0L) + v.durationMillis
                counts[name] = counts.getOrDefault(name, 0) + photos.getOrDefault(v.id, 0)
            }
            val names = if (visits.isEmpty()) trip.cities.mapNotNull(Regions::lookup).distinct() else duration.keys.toList()
            val km = trip.totalDistanceMeters.takeIf { it.isFinite() && it >= 100 }?.let {
                String.format(Locale.US, if (it >= 10000) "%,.0f km" else "%.1f km", it / 1000)
            }
            return TripNaming(names, duration.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key,
                counts.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key, start, length, km,
                distances.maxByOrNull { it.value }?.key, latitude)
        }
    }

    private fun place(key: String, en: Boolean) = if (en) key else Regions.korean[key] ?: key
    private fun duration(en: Boolean) = if (en) (if (days == 1L) "1 day" else "$days days")
        else if (days == 1L) "하루" else "${days}일"
    private fun month(en: Boolean) = date?.let {
        if (en) it.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) else "${it.monthValue}월"
    }
    private fun season(en: Boolean): String? {
        val lat = latitude ?: return month(en)
        if (date == null || kotlin.math.abs(lat) < 23.5) return month(en)
        val index = (date.monthValue % 12 / 3 + if (lat < 0) 2 else 0) % 4
        return (if (en) listOf("Winter", "Spring", "Summer", "Autumn") else listOf("겨울", "봄", "여름", "가을"))[index]
    }

    private fun journey(en: Boolean): String? {
        val pair = when (mode) {
            TransportMode.CAR -> "로드 트립" to "Road Trip"
            TransportMode.TRAIN -> "기차 여행" to "By Rail"
            TransportMode.SUBWAY -> "지하철 여행" to "By Subway"
            TransportMode.WALK -> "걸어서 만난 풍경" to "On Foot"
            TransportMode.BICYCLE -> "두 바퀴로 본 풍경" to "On Two Wheels"
            TransportMode.AIRPLANE -> "하늘길" to "By Air"
            TransportMode.FERRY -> "배를 타고" to "By Ferry"
            TransportMode.BUS -> "버스 여행" to "By Bus"
            TransportMode.RUN -> "달리며 본 풍경" to "On the Run"
            else -> return null
        }
        return if (en) pair.second else pair.first
    }

    fun subtitle(title: String, english: Boolean, includePlaces: Boolean = true): String {
        val stops = (if (includePlaces) route else emptyList()).map { place(it, english) }.filterNot { title.contains(it, ignoreCase = true) }
        val line = if (stops.size >= 2) "${stops.first()} → ${stops.last()}" else stops.firstOrNull()
        val period = month(english)?.let { if (english) "$it ${date?.year}" else "${date?.year}년 $it" }
        return listOfNotNull(line ?: period, duration(english), journey(english), km)
            .filterNot { title.contains(it, ignoreCase = true) }.take(3).joinToString("  ·  ")
            .ifBlank { if (english) "Travel notes" else "여행의 기록" }
    }

    fun suggestions(english: Boolean, page: Int): List<TitleIdea> {
        val en = english
        val main = (stay ?: route.firstOrNull())?.let { place(it, en) }
        val photo = camera?.let { place(it, en) } ?: main
        val first = route.firstOrNull()?.let { place(it, en) }
        val last = route.lastOrNull()?.let { place(it, en) }
        val time = season(en) ?: if (en) "The Journey" else "여행"
        val span = duration(en)
        val subject = main ?: month(en) ?: if (en) "The Journey" else "여행"
        val road = journey(en) ?: (if (en) "Along the Way" else "길 위에서")
        val routeTitle = when {
            first != last -> if (en) "$first to $last" else "${first}에서 ${last}까지"
            main != null -> if (en) "A Postcard from $main" else "${main}에서 보낸 엽서"
            else -> if (en) "Notes from the Road" else "어느 날의 출발"
        }
        val film = photo ?: subject
        val theme = route.firstOrNull { name -> OfflineCityResolver.MAJOR_LANDMARKS.any { it.name == name } }
            ?.let { place(it, en) }
        val distance = km ?: span
        val p = Math.floorMod(page, 3)
        return buildList {
            fun idea(style: String, ko: List<String>, us: List<String>) {
                add(TitleIdea(style, (if (en) us else ko)[p]))
            }
            idea("여정", listOf(routeTitle, "여행 노트 · $routeTitle", "다시 보는 길, $routeTitle"),
                listOf(routeTitle, "Field Notes · $routeTitle", "Revisiting $routeTitle"))
            if (main != null) {
                idea("계절", listOf("${main}의 $time", "$time, ${main}에서", "$time 한 장, $main"),
                    listOf("$time in $main", "$main, One $time", "A $time Postcard · $main"))
                idea("머문 곳", listOf("${main}에 머물다", "${main}의 느린 시간", "$main, 그곳의 공기"),
                    listOf("A Stay in $main", "Taking Time in $main", "The Air of $main"))
            } else {
                idea("시간", listOf("${subject}의 한 페이지", "기억 속의 $subject", "$subject, 작은 장면들"),
                    listOf("A Page from $subject", "Remembering $subject", "Scenes from $subject"))
                idea("에세이", listOf("잠시 멈춘 곳", "지도 밖의 시간", "돌아와서 펼친 지도"),
                    listOf("Where We Paused", "Beyond the Map", "Unfolding the Map"))
            }
            if (theme != null) idea("풍경", listOf("$theme 앞에서", "${theme}의 빛", "다시, $theme"),
                listOf("Facing $theme", "Light over $theme", "Return to $theme"))
            else idea("사진첩", listOf("프레임 속 $film", "$film, 남겨 둔 장면", "${film}의 빛과 그림자"),
                listOf("$film in Focus", "Stills from $film", "Light and Shade · $film"))
            idea("이동", listOf("$subject · $road", "$road, $distance", "$road · $routeTitle"),
                listOf("$subject · $road", "$road, $distance", "$road · $routeTitle"))
            idea("기록", listOf("$subject, ${span}의 기록", "$distance, 그 사이의 풍경", "$subject · $distance 여행 일지"),
                listOf("$span · $subject", "Views Along $distance", "$subject · $distance in Notes"))
        }
    }
}

fun Trip.resolvedSubtitle(includePlaces: Boolean = true): String {
    val custom = bookEdits.tripSubtitle
    if (custom != null) return if (includePlaces) custom else ""
    return TripNaming.from(this).subtitle(title, bookEdits.subtitleEnglish, includePlaces)
}
