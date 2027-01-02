package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.GeometryProvenance
import com.traveler.core.model.Visit
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.story.StoryEpisode
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlin.math.*

internal val TravelPlaybackState.isOverflight: Boolean
    get() = currentVisit == null && (currentSegment?.effectiveMode ?: currentTransportMode) ==
        com.traveler.core.model.TransportMode.AIRPLANE

internal enum class PlaceEvidence { MANUAL, RECORD, ESTIMATE, ROAD, MOVE, GAP, PRIVATE }
internal data class PlaceCue(val headline: String, val line: String, val evidence: PlaceEvidence)
internal fun Visit.publicCaption() = displayPlaceName?.takeUnless {
    it.isEmpty() || it=="Private place" || it.equals("Stop",true) || it.equals("Unknown",true)
}

/** Previous and following diary entries, never across a missing segment, hidden stop or local day. */
internal class PlaceChapters(val timeline: TravelStoryTimeline, private val hints: Map<String,String> = emptyMap()) {
    fun caption(visit: Visit): String? = visit.publicCaption() ?: hints[visit.id]?.takeUnless {
        visit.hasAutomaticPlaceLabel || visit.isUserOverride || visit.placeName == "Private place"
    }
    private val episodes=timeline.episodes
    val days=episodes.map { ep ->
        java.time.Instant.ofEpochMilli(ep.startTimestampEpochMs)
            .atZone(timeline.zoneAt(ep,ep.startTimestampEpochMs) ?: java.time.ZoneOffset.UTC).toLocalDate()
    }
    private val before=arrayOfNulls<String>(episodes.size)
    private val after=arrayOfNulls<String>(episodes.size)
    private fun fill(order:IntProgression,out:Array<String?>) {
        var last:String?=null
        var prior:java.time.LocalDate?=null
        for (i in order) {
            if(days[i]!=prior) last=null
            prior=days[i]
            val ep=episodes[i]
            out[i]=last
            when(ep) {
                is StoryEpisode.VisitEpisode -> last=caption(ep.visit)
                is StoryEpisode.MovementEpisode -> if(ep.segment.isRecordingGap) last=null
            }
        }
    }
    init {
        fill(episodes.indices,before)
        fill(episodes.indices.reversed(),after)
    }
    private val legs = Array(episodes.size, ::describe)
    fun leg(i:Int):String? = legs.getOrNull(i)
    private fun describe(i:Int):String? {
        val a=before.getOrNull(i)
        val b=after.getOrNull(i)
        return when {
            a!=null && b!=null && a!=b -> "$a → $b"
            b!=null -> "다음 기록 · $b"
            a!=null -> "이전 기록 · $a"
            else -> null
        }
    }
}

/** A centre point may only be a proximity hint. Never persist it or use it as evidence of a stop. */
internal class PlaceResolver(private val atlas:JourneyPlaces, private val towns:Localities, val chapters:PlaceChapters, private val map:PlaceAtlas?=null) {
    private val window=towns.Window()
    private val references = towns.Window()
    private var referenceKey = Long.MIN_VALUE
    private var reference: String? = null

    /** A distance to a mapped town centre gives orientation without claiming a visit,
     * a destination, or a road match. Keep this separate from the strict 3 km rule. */
    internal fun bearings(point: GeoPoint): String? {
        if (abs(point.latitude) > 85 || atlas.area(point)==null) return null
        val y = (point.latitude*250).roundToInt()
        val x = (point.longitude*250).roundToInt()
        val cell = (y.toLong() shl 32) xor (x.toLong() and 0xffffffffL)
        val p = GeoPoint(y/250.0, x/250.0)
        if (!atlas.sameRegion(p,point)) return null
        if (referenceKey == cell) return reference
        val scale = cos(Math.toRadians(p.latitude))
        var best = Double.POSITIVE_INFINITY
        var result: Localities.Place? = null
        var distance = 0
        for (town in references.around(p,.23,.23/scale)) {
            if (town.peak) continue
            val dy = p.latitude-town.point.latitude
            val dx = Math.IEEEremainder(p.longitude-town.point.longitude,360.0)*scale
            val km = hypot(dx,dy)*111.195
            if (km > 25.0) continue
            // A larger centre may be more useful than a tiny hamlet a kilometre nearer.
            val score = km - (town.rank-80).coerceIn(0,100)*.045
            if (score < best && atlas.sameRegion(point,town.point)) {
                result = town
                best = score
                distance = km.roundToInt()
            }
        }
        referenceKey = cell
        reference = result?.let { if (distance == 0) "${it.text} 1km 이내" else "${it.text} 약 ${distance}km" }
        return reference
    }

    private var key=Long.MIN_VALUE
    private var hint:String?=null
    fun proximity(point:GeoPoint):String? {
        val y=(point.latitude*500).roundToInt()
        val x=(point.longitude*500).roundToInt()
        val cell=(y.toLong() shl 32) xor (x.toLong() and 0xffffffffL)
        val p=GeoPoint(y/500.0,x/500.0)
        if (!atlas.sameRegion(p,point)) return null
        if (cell==key) return hint
        val scale=cos(Math.toRadians(p.latitude)).coerceAtLeast(.001)
        var best=Double.POSITIVE_INFINITY
        var second=Double.POSITIVE_INFINITY
        var winner:Localities.Place?=null
        for(site in window.around(p,.042,.042/scale)) {
            if(site.peak) continue
            val d=111.195*hypot(site.point.latitude-p.latitude,
                Math.IEEEremainder(site.point.longitude-p.longitude,360.0)*scale)
            if(d<best) {second=best;best=d;winner=site} else if (d<second) second=d
        }
        val area=atlas.area(p)
        hint=winner?.takeIf { best<=3 && second-best>=.8 && area!=null && atlas.sameRegion(point,it.point) }
            ?.let { it.text+" 인근" }
        key=cell
        return hint
    }

    private var roadSegment:com.traveler.core.model.MovementSegment?=null
    private var roadTime=Long.MIN_VALUE
    private var roadHint:String?=null
    private fun road(s:TravelPlaybackState):String? {
        val seg=s.currentSegment ?: return null
        if(map==null || seg.rawPoints.size<3) return null
        val bucket=s.storyTimeMs/5000
        if(roadSegment!==seg || bucket!=roadTime) {
            roadSegment=seg
            roadTime=bucket
            roadHint=map.road(seg,bucket*5000+2500)
        }
        return roadHint
    }
    /** Pure in story time. Scrubbing, replay and export cannot inherit a stale
     * town from a prior frame. Stop, privacy and gap cues always take priority. */
    fun displayCue(s: TravelPlaybackState, speed: Float = 1f): PlaceCue? {
        val ep = chapters.timeline.episodes.getOrNull(s.episodeIndex) as? StoryEpisode.MovementEpisode
        if (speed <= 0f || ep == null || ep.segment !== s.currentSegment ||
            s.isRecordingGap || s.currentVisit != null || s.isOverflight || s.isTitleCardActive ||
            s.isEndCardActive || ep.segment.geometryProvenance !in observed) return cue(s)
        val movingSeconds = ep.durationStorySeconds - (chapters.timeline.byEpisode[s.episodeIndex]?.total ?: 0.0)
        val prior = chapters.timeline.episodes.getOrNull(s.episodeIndex - 1) as? StoryEpisode.VisitEpisode
        val mins = if (prior?.passThrough == true) prior.visit.durationMillis / 60_000L else 0L
        val through = mins >= 1 && chapters.timeline.elapsedInEpisode(s) < 1.6f * speed
        // In 1.6 seconds the nearest town may be kilometres behind. Use the
        // actual administrative area instead, leaving individual names on the map.
        if (ep.totalDistanceMeters * speed > 1000.0 * movingSeconds || through) {
            val region = atlas.travelRegion(s.currentPosition)
            val leg = chapters.leg(s.episodeIndex)
            val line = when {
                through -> if (mins < 60) "${mins}분 머묾" else "${mins / 60}시간 ${mins % 60}분 머묾"
                region != null && leg != null && leg != region -> leg
                else -> "이동 중"
            }
            return PlaceCue(region ?: leg ?: "이동 구간", line, PlaceEvidence.MOVE)
        }
        val precise = cue(s) ?: return null
        val town = precise.headline.substringBeforeLast(" 약 ", "")
        return if (town.isNotEmpty() && precise.headline.endsWith("km") && chapters.leg(s.episodeIndex) == null)
            precise.copy(headline = town + " 주변", line = precise.headline.substringAfterLast(" 약 ") + " 거리")
        else precise
    }

    fun cue(s:TravelPlaybackState):PlaceCue? {
        if(s.isTitleCardActive || s.isEndCardActive) return null
        val visit=s.currentVisit
        if(visit?.placeName=="Private place") return PlaceCue("비공개 장소","위치 숨김",PlaceEvidence.PRIVATE)
        if(s.isRecordingGap) return PlaceCue("위치 기록 없음","다음 기록부터 표시",PlaceEvidence.GAP)
        if (visit?.hasAutomaticPlaceLabel == true) return PlaceCue("머문 곳", "방문 기록", PlaceEvidence.RECORD)
        val area=atlas.area(s.currentPosition)
        val label=visit?.publicCaption()
        if(visit!=null) {
            val kind=when {
                visit.isUserOverride && label!=null -> PlaceEvidence.MANUAL
                visit.confidence<.75f || label==null -> PlaceEvidence.ESTIMATE
                else -> PlaceEvidence.RECORD
            }
            val source=when(kind) {
                PlaceEvidence.MANUAL -> "직접 기록"
                PlaceEvidence.RECORD -> "방문 기록"
                else -> "추정 방문지"
            }
            return PlaceCue(chapters.caption(visit) ?: proximity(s.currentPosition) ?: area ?: "머문 곳",
                listOfNotNull(source,area?.takeUnless{it==label}).joinToString(" · "),kind)
        }
        val leg=chapters.leg(s.episodeIndex)
        val seg=s.currentSegment
        if(seg!=null && seg.geometryProvenance !in observed)
            return PlaceCue(leg ?: "이동 구간","추정 경로",PlaceEvidence.ESTIMATE)
        // A town under a flight is not a nearby stop. Also avoid loading a new
        // neighbourhood on every tick of a high-speed flight.
        if (s.isOverflight) {
            return PlaceCue(leg ?: "항공 이동", area?.let { "$it 상공" } ?: "비행 중", PlaceEvidence.MOVE)
        }
        val region=atlas.travelRegion(s.currentPosition)
        val near=proximity(s.currentPosition) ?: bearings(s.currentPosition)
        road(s)?.let { return PlaceCue("$it 인근",near ?: leg ?: region ?: "이동 중",PlaceEvidence.ROAD) }
        return PlaceCue(leg ?: near ?: region ?: "이동 중",
            listOfNotNull(near?.takeIf{leg!=null},region?.takeIf{leg!=null || near!=null})
                .joinToString(" · ").ifBlank{"이동 중"},PlaceEvidence.MOVE)
    }
    companion object {
        private val observed=setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED)
        fun prepareChapters(context:android.content.Context,timeline:TravelStoryTimeline): PlaceChapters {
            val visits = timeline.episodes.mapNotNull { (it as? StoryEpisode.VisitEpisode)?.visit }
            return PlaceChapters(timeline,VisitLandmarks.prepare(context,visits))
        }
        fun load(context:android.content.Context,timeline:TravelStoryTimeline)=
            PlaceResolver(JourneyPlaces.load(context),Localities.load(context),prepareChapters(context,timeline),PlaceAtlas.load(context))
    }
}
