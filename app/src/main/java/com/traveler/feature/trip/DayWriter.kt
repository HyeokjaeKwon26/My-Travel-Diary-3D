package com.traveler.feature.trip

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.atlas.PhotoShield
import java.util.Locale
import kotlin.math.roundToInt

internal enum class Writing(val title:String) {
    KO("한국어"), EN("English"), JA("日本語");
    fun text(ko:String,en:String,ja:String) = when(this) { KO -> ko; EN -> en; JA -> ja }
    fun place(raw:String):String {
        val known=Regions.lookup(raw) ?: raw
        val alias=when(known) {
            "Eiffel Tower","Tour Eiffel" -> text("에펠탑","Eiffel Tower","エッフェル塔")
            "Mount Fuji","富士山" -> text("후지산","Mount Fuji","富士山")
            "Colosseum","Colosseo" -> text("콜로세움","Colosseum","コロッセオ")
            "Kiyomizu-dera","清水寺" -> text("기요미즈데라","Kiyomizu-dera","清水寺")
            "Gyeongbokgung","경복궁" -> text("경복궁","Gyeongbokgung","景福宮")
            "Gwangan Bridge","광안대교" -> text("광안대교","Gwangan Bridge","広安大橋")
            "N Seoul Tower","남산서울타워" -> text("남산서울타워","N Seoul Tower","Nソウルタワー")
            "Matterhorn" -> text("마터호른","Matterhorn","マッターホルン")
            else -> when(this) {
                KO -> Regions.korean[known] ?: raw
                EN -> known
                JA -> when(known) {
                    "Paris" -> "パリ"
                    "Tokyo" -> "東京"
                    "Seoul" -> "ソウル"
                    "Busan" -> "釜山"
                    "Niagara Falls" -> "ナイアガラの滝"
                    else -> raw
                }
            }
        }
        return alias
    }
}

/** A draft is never an edit. No unverified subject, inferred emotion, private address or invented stop. */
internal object DayWriter {
    fun draft(trip:Trip,key:String,lang:Writing,short:Boolean=false):String {
        val chapter=PhotoBook.from(trip).chapters.firstOrNull { it.key==key } ?: return ""
        val day=trip.days.firstOrNull { it.dateIso==key }
        val shield=PhotoShield(trip)
        val visits=day?.items.orEmpty().filterIsInstance<TripDayItem.VisitItem>()
            .filterNot { shield.hidden(it.visit) }.sortedBy { it.timestampEpochMs }
        val names=visits.mapNotNull { it.visit.displayPlaceName?.trim()?.takeIf { n ->
            n.isNotEmpty() && n.length<=52 && !n.equals("unknown",true) && !n.startsWith("INFERRED_")
        } }.map(lang::place)
        val photos=chapter.media.filterNot { it.isVideo || shield.hidden(it) }
        val pieces=mutableListOf<String>()
        fun add(ko:String,en:String,ja:String) {
            val line=lang.text(ko,en,ja)
            if (pieces.sumOf { it.length+1 }+line.length<=240) pieces+=line
        }
        if (names.size>=2 && names.first()!=names.last()) {
            val a=names.first()
            val b=names.last()
            add("$a 부근에서 $b 부근까지 이어진 하루였다.","The day took me from $a to $b.","$a から $b へと旅した。")
        } else if(names.isNotEmpty()) {
            val name=names.first()
            add("$name 부근에 머문 날이었다.","I spent time near $name.","$name の近くで過ごした。")
        }
        val n=photos.size
        var described=false
        if(!short) {
            val planner=PlaceStories()
            val ids=photos.mapTo(hashSetOf()) { it.id }
            val matched=visits.asSequence().flatMap { stop ->
                stop.photos.asSequence().filter { it.id in ids && it.visualFeatures?.subjectCandidate!=null }
                    .map { photo -> photo to planner.scene(photo,stop.visit.location) }
            }.firstOrNull { it.second.corroborated }
            if(matched!=null) {
                val (photo,scene)=matched
                val name=lang.place(requireNotNull(scene.subject))
                val instant=photo.timestampEpochMs
                val hour=if(instant==null) null else runCatching { java.time.Instant.ofEpochMilli(instant)
                    .atZone(java.time.ZoneId.of(photo.captureTimezoneId)).hour }.getOrNull()
                val whenTaken=when(hour) {
                    in 5..11 -> lang.text("오전","morning","午前")
                    in 12..17 -> lang.text("오후","afternoon","午後")
                    null -> null
                    else -> lang.text("밤","night","夜")
                }
                val city=names.singleOrNull()?.takeIf { it!=name && n==1 }
                if(city!=null || names.singleOrNull()==name) pieces.clear()
                val where=city?.let { "${it}에서 " }.orEmpty()
                val time=whenTaken?.let { "${it}에 " }.orEmpty()
                val last=name.last()
                val particle=if(last in '가'..'힣') { if((last-'가')%28==0) "를" else "을" } else ""
                val ko="${where}${time}${name}${particle} 사진에 담았다."
                val enPlace=city?.let { " in $it" }.orEmpty()
                val jaPlace=city?.let { "${it}で" }.orEmpty()
                if(whenTaken!=null) add(ko,"My $whenTaken photo$enPlace shows $name.","${whenTaken}、${jaPlace}${name}を撮影した。")
                else add(ko,"I photographed $name$enPlace.","${jaPlace}${name}を撮影した。")
                described=true
            }
            val legs=day?.items.orEmpty().filterIsInstance<TripDayItem.MovementItem>().map { it.segment }.filterNot { it.isRecordingGap }
            val dist=legs.sumOf { it.distanceMeters }.takeIf { it.isFinite() && it>=100 }
            if (dist!=null) {
                val km=String.format(Locale.ROOT,"%.1f",dist/1000)
                if(legs.any { it.geometryProvenance==GeometryProvenance.ESTIMATED_GEODESIC })
                    add("촬영 지점 사이의 추정 구간을 포함해 약 $km km를 이동했다.",
                        "The route covered about $km km, including estimated sections.","推定区間を含む移動距離は約 $km km だった。")
                else add("기록에 남은 이동 거리는 $km km였다.","The recorded route covered $km km.","記録した移動距離は $km km だった。")
            }
        }
        if(n>0 && !(n==1 && described)) {
            val kinds=photos.mapNotNull { it.visualFeatures?.category }.distinct().mapNotNull { category -> when(category) {
                "people" -> lang.text("인물","portraits","人物")
                "food" -> lang.text("음식","food","料理")
                "scenery" -> lang.text("풍경","landscapes","風景")
                "places" -> lang.text("건축물","architecture","建物")
                else -> null
            } }.take(3)
            if (kinds.isEmpty() || short) add("사진 ${n}장이 남았다.",if(n==1) "I kept one photo." else "I kept $n photos.","写真が${n}枚残った。")
            else {
                val themes=kinds.joinToString(lang.text("과 "," and ","や "))
                val ko=kinds.joinToString("·")
                add(if(n==1) "${ko} 사진 한 장을 남겼다." else if(kinds.size==1) "${ko} 사진을 비롯해 모두 ${n}장을 남겼다." else "이날 찍은 사진 ${n}장에는 ${ko}의 모습이 담겼다.",
                    "The photos include $themes.","$themes などの写真が${n}枚残った。")
            }
        }
        if(pieces.isEmpty() && visits.isNotEmpty()) {
            val count=visits.size
            add("기록에 남은 방문지는 ${count}곳이다.",if(count==1) "The diary lists one stop." else "The diary lists $count stops.","訪問記録は${count}件ある。")
        }
        return pieces.joinToString(" ")
    }
}

internal data class StopGuide(val subject:Sight, val visit:Visit, val matched:Boolean) {
    val searchTitle get()=subject.alias.ifBlank { subject.name }
    fun describe(lang:Writing):String {
        val kind=when(subject.kind) {
            "falls" -> lang.text("폭포","waterfall","滝")
            "tower" -> lang.text("탑","tower","塔")
            "peak" -> lang.text("산악 지형","mountain terrain","山岳地形")
            "bridge" -> lang.text("다리","bridge","橋")
            "lake" -> lang.text("호수","lake","湖")
            "shore" -> lang.text("해변","beach","海岸")
            "park" -> lang.text("공원·정원","park or garden","公園・庭園")
            "island" -> lang.text("섬","island","島")
            "heritage" -> lang.text("문화 유적","cultural site","文化遺産")
            "nature" -> lang.text("자연 명소","natural site","自然名所")
            else -> lang.text("문화 시설","cultural venue","文化施設")
        }
        val name=lang.place(if(lang==Writing.EN) searchTitle else subject.name)
        val distance=GeodesicUtils.distanceMeters(visit.location,subject.point)
        val direction=((GeodesicUtils.initialBearing(visit.location,subject.point)+360)/45).roundToInt()%8
        val compass=lang.text("북 북동 동 남동 남 남서 서 북서","north northeast east southeast south southwest west northwest",
            "北 北東 東 南東 南 南西 西 北西").split(" ")[direction]
        val position=if(distance<60) lang.text("방문 지점 부근","near this stop","訪問地点の近く")
            else lang.text("방문 지점에서 ${compass}쪽 약 ${distance.roundToInt()}m",
                "about ${distance.roundToInt()} m $compass of this stop","訪問地点から${compass}へ約${distance.roundToInt()}m")
        val source=if(matched) lang.text("사진과 지명이 일치","Photo and map agree","写真と地名が一致")
            else lang.text("주변 지명","Nearby on the map","周辺の地名")
        return "$name  ·  $kind\n$source  ·  $position"
    }

    companion object {
        fun find(visit: Visit, frames:List<PlaceFrame>):StopGuide? {
            val subject=frames.firstOrNull { it.scene.corroborated }?.scene?.nearby
            val sites=WorldPlaces.nearby(visit.location,if(subject!=null) 6500.0 else 800.0)
            if(subject!=null) sites.firstOrNull { it.name==subject }?.let { return StopGuide(it,visit,true) }
            return sites.firstOrNull { it.salience >= 8 || it.distance<120 }?.let { StopGuide(it,visit,false) }
        }
    }
}
