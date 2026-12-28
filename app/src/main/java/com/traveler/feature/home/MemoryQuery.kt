package com.traveler.feature.home

import java.time.LocalDate
import java.time.MonthDay
import java.time.temporal.ChronoUnit

/** Local, deterministic filters over a single diary day. No query log, account or network. */
internal class MemoryQuery(query: String, private val today: LocalDate) {
    private val predicates = mutableListOf<(ShelfDay) -> Boolean>()
    private val terms = mutableListOf<List<String>>()
    val interpretation = mutableListOf<String>()

    init {
        val phrase = query.normalizeSearch()
            .replace("last year", "작년").replace("this year", "올해")
            .replace("on this day", "이맘때").replace("찍은 사진", "사진")
        for (raw in phrase.split(space).filter { it.isNotBlank() }.take(64)) {
            // Keep whole nouns such as 노을, 가을 and 대만. Only strip short forms if
            // the remaining syllable is itself a known query (e.g. 봄에).
            val field=raw.substringBefore(':',"")
            val word=raw.substringAfter(':',"")
            val dates=if (".." in raw) raw.split("..",limit=2) else emptyList()
            val first=if (dates.size==2) runCatching { LocalDate.parse(dates.first()) }.getOrNull() else null
            val last=if (dates.size==2) runCatching { LocalDate.parse(dates.last()) }.getOrNull() else null
            when {
                raw.startsWith("-") && raw.length>1 -> {
                    val omit=raw.drop(1)
                    predicates += { d -> !d.containsTerm(omit) }
                    interpretation += "$omit 제외"
                    continue
                }
                first!=null && last!=null -> {
                    predicates += { d -> d.date?.let { it in first..last } ?: false }
                    interpretation += "$first – $last"
                    continue
                }
                word.isNotBlank() && field in setOf("장소","place","제목","title","일기","note") -> {
                    predicates += { d -> when (field) {
                        "장소","place" -> d.chapter.places.any { word in it.normalizeSearch() }
                        "제목","title" -> d.hasTitle(word)
                        else -> word in d.chapter.edit.note.normalizeSearch()
                    } }
                    interpretation += "$field · $word"
                    continue
                }
            }
            val base = raw.replace(particle, "")
            val token = when {
                raw in synonyms || raw in seasons || raw in filler -> raw
                base.length >= 2 || base in seasons || base in synonyms -> base
                else -> raw
            }
            val year = when (token) {
                "올해","금년" -> today.year
                "작년","지난해" -> today.year-1
                "재작년" -> today.year-2
                else -> yearWord.matchEntire(token)?.groupValues?.get(1)?.toIntOrNull()
            }
            val month = monthWord.matchEntire(token)?.groupValues?.get(1)?.toIntOrNull()
            val season = seasons[token]
            when {
                year != null -> {
                    predicates += { it.year == year.toString() }
                    interpretation += "${year}년"
                }
                month != null && month in 1..12 -> {
                    predicates += { it.date?.monthValue == month }
                    interpretation += "${month}월"
                }
                season != null -> {
                    predicates += { d -> d.date?.let { date ->
                        val northern = (date.monthValue % 12) / 3
                        (northern + if (d.southern) 2 else 0) % 4 == season
                    } ?: false }
                    interpretation += listOf("겨울","봄","여름","가을")[season]
                }
                token=="이맘때" -> {
                    predicates += { it.anniversaryDistance(today) <= 14 }
                    interpretation += "지난해까지 오늘 전후 14일"
                }
                token in listOf("동영상","영상","videos","video") -> {
                    predicates += { it.video }; interpretation += "동영상"
                }
                token in listOf("대표","즐겨찾기","favorites","starred") -> {
                    predicates += { it.starred }; interpretation += "대표 사진"
                }
                token in listOf("주말","weekend") -> {
                    predicates += { (it.date?.dayOfWeek?.value ?: 0)>=6 }; interpretation += "주말"
                }
                token in listOf("일기쓴","글쓴","기록한") -> {
                    predicates += { it.written }; interpretation += "쓴 글"
                }
                token in filler -> Unit
                else -> terms += (listOf(raw,token) + synonyms[token].orEmpty()).distinct()
            }
        }
    }
    fun matches(day: ShelfDay) = predicates.all { it(day) } &&
        terms.all { group -> group.any { day.containsTerm(it) } }

    companion object {
        private val space=Regex("\\s+")
        private val particle=Regex("(?<=.)(에서|으로|에는|에서의|와|과|에|의|를|을|랑|만)$")
        private val yearWord=Regex("([12][0-9]{3})년?")
        private val monthWord=Regex("(0?[1-9]|1[0-2])월")
        private val filler=setOf("사진","사진들","찍은","찍었던","다녀온","간","갔던","먹은","본","찾아줘","보여줘","함께","여행","중","of","in","the","photos","photo","from","at","with")
        private val seasons=mapOf("겨울" to 0,"봄" to 1,"여름" to 2,"가을" to 3,
            "winter" to 0,"spring" to 1,"summer" to 2,"autumn" to 3,"fall" to 3)
        private val synonyms=listOf(
            listOf("바다","해변","해안","바닷가","beach","ocean","seaside","coast"),
            listOf("노을","일몰","석양","sunset","dusk"),
            listOf("눈밭","설경","snow","ski","snowboard"),
            listOf("야경","밤","night","skyline"),
            listOf("인물","사람","people","portrait","selfie"),
            listOf("음식","먹거리","식사","맛집","food","meal","dish","cuisine"),
            listOf("산책","hiking","하이킹","등산"),
            listOf("풍경","자연","landscape","scenery","nature"),
            listOf("카페","커피","cafe","coffee"),
            listOf("비행기","항공","airplane","flight"),
            listOf("폭포","waterfall"), listOf("꽃","flower","blossom")
        ).flatMap { group -> group.map { it to group } }.toMap()
    }
}

internal fun ShelfDay.anniversaryDistance(today:LocalDate): Int {
    val day = date ?: return Int.MAX_VALUE
    if (day.year >= today.year || day.isAfter(today.minusMonths(11))) return Int.MAX_VALUE
    val same = MonthDay.from(day)
    return (today.year-1..today.year+1).minOf {
        kotlin.math.abs(ChronoUnit.DAYS.between(today,same.atYear(it))).toInt()
    }
}

internal fun ShelfIndex.rediscover(today:LocalDate, excluded:Set<String> = emptySet()): List<ShelfDay> {
    return days.asSequence().filter { it.tripId !in excluded && it.mediaCount>0 && it.anniversaryDistance(today)<=14 }
        .sortedWith(compareBy<ShelfDay> { it.anniversaryDistance(today) }
            .thenByDescending { it.starred }.thenByDescending { it.written }.thenBy { it.id })
        .distinctBy { it.tripId }.take(6).toList()
}
