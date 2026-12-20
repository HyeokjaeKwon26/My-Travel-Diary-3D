package com.traveler.core.media

import com.traveler.core.model.*
import com.traveler.engine.StorySignals
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.*

/** Deterministic, trip-local selection. Manual choices are never displaced by an automatic limit. */
internal object JourneyPhotoCurator {
    private val order = compareBy<PhotoStoryMoment> { it.effectiveStoryTimestampEpochMs }
        .thenBy { it.captureTimestampEpochMs }.thenBy { it.mediaId }

    private class Pool(val anchor: StoryAnchor, val day: String, val limit: Int,
                       val remaining: MutableList<PhotoStoryMoment>, val weight: Double) {
        val chosen = mutableListOf<PhotoStoryMoment>()
        val moving = anchor.parentType == "MOVEMENT"
        var center = 0.0
        var separation = 1.0
    }

    fun select(anchors: List<StoryAnchor>, candidates: Map<String, PhotoStoryMoment>,
               visits: List<Visit>, segments: List<MovementSegment>, profile: StoryDurationProfile,
               taste: Map<String, Int> = emptyMap(),
               positions: MutableMap<String,List<PhotoStoryMoment>> = mutableMapOf()): List<PhotoStoryMoment> {
        val legs = segments.associateBy { it.id }
        val zones = visits.associate { it.id to it.timezoneId }
        val tier = profile.ordinal
        val pools = anchors.mapNotNull { anchor ->
            val raw = anchor.clusters.mapNotNull { candidates[it.clusterId] }.sortedWith(order)
            if (raw.isEmpty()) return@mapNotNull null
            val leg = if (anchor.parentType == "MOVEMENT") legs[anchor.parentId] else null
            if (leg?.isRecordingGap == true) return@mapNotNull null
            val zone = leg?.startTimezoneId ?: zones[anchor.parentId]
            val day = raw.first().photo.assignedDayIso ?: Instant.ofEpochMilli(anchor.startTimestampEpochMs)
                .atZone(runCatching { ZoneId.of(zone) }.getOrDefault(ZoneOffset.UTC)).toLocalDate().toString()
            val located = if (leg == null) raw else positions.getOrPut(anchor.anchorId) {
                RoutePhotoPosition(leg).locate(raw)
            }
            val extent = if (leg == null) 0.0 else max(leg.distanceMeters/15000.0, leg.durationMillis/900000.0)
            val limit = if (leg != null) min(listOf(4,8,14)[tier], 1 + ceil(extent*(.6+tier*.5)).toInt())
                else if (anchor.isHighImportance) listOf(2,3,6)[tier]
                else if (tier==2 && raw.size>=3) 3
                else if (tier>0 && raw.size >= 3 && raw.mapNotNull { it.photo.visualFeatures?.category }.distinct().size>1) 2 else 1
            val weight = if (leg != null) ln(1+extent) + .1*ln(1.0+raw.size) else anchor.importanceScore.toDouble()
            Pool(anchor,day,limit,located.toMutableList(),weight)
        }
        // A day can be fragmented into hundreds of short legs. Rank their positions along
        // the entire route so equally sized legs near the start cannot consume every slot.
        val road = pools.filter { it.moving }.sortedBy { it.anchor.startTimestampEpochMs }
        val span = road.sumOf { max(1.0, legs.getValue(it.anchor.parentId).distanceMeters) }
        var offset = 0.0
        for (pool in road) {
            val length = max(1.0, legs.getValue(pool.anchor.parentId).distanceMeters)
            pool.center = (offset + length/2) / span
            offset += length
        }
        val extraDays = (pools.map { it.day }.distinct().size - 2).coerceIn(0,7)
        // Grow for long trips with road media, without lengthening a visits-only cut for the same week.
        val base = listOf(15,35,60)[tier]
        val roadCapacity = pools.filter { it.moving }.sumOf { min(it.limit, it.remaining.size) }
        val budget = base + min(roadCapacity, extraDays * listOf(3,7,12)[tier])
        val selected = linkedMapOf<String, PhotoStoryMoment>()
        val favorites = candidates.values.filter { it.photo.isRepresentative }.mapNotNull { it.photo.visualFeatures }
        val favoriteLabels = favorites.flatMap { it.labels }.toSet()
        val favoriteCategories = favorites.map { it.category }.toSet() - "other"
        val evaluator = PlaceStories()
        val scenes = mutableMapOf<String,Scene>()
        val variety = mutableMapOf<String, Int>()
        fun pick(pool: Pool, moment: PhotoStoryMoment) {
            if (selected.containsKey(moment.mediaId)) return
            if (pool.moving && pool.chosen.isEmpty()) {
                for (other in road) other.separation = min(other.separation,abs(pool.center-other.center))
            }
            pool.chosen.add(moment)
            selected[moment.mediaId] = moment
            moment.photo.visualFeatures?.category?.let { variety[it] = (variety[it] ?: 0)+1 }
        }
        for (pool in pools) {
            pool.remaining.filter { it.photo.isRepresentative }.forEach {
                pick(pool, it.copy(reasons=it.reasons+"manual"))
            }
            pool.remaining.removeAll { it.photo.isRepresentative }
        }

        fun choose(pool: Pool): Boolean {
            if (pool.chosen.size >= pool.limit) return false
            pool.remaining.removeAll { it.mediaId in selected }
            var winner: PhotoStoryMoment? = null
            var top = Double.NEGATIVE_INFINITY
            for (moment in pool.remaining) {
                val photo = moment.photo
                val features = photo.visualFeatures
                val position = moment.routeFraction
                val gap = if (position == null) 0.0 else pool.chosen.minOfOrNull {
                    abs(position - it.routeFraction!!)
                } ?: (1.0 - abs(position-.5)) * .35
                // Do not fill the story with a single roadside burst, even when slots remain.
                if (position != null && pool.chosen.isNotEmpty() && gap < .45 / pool.limit) continue
                if (features != null && pool.chosen.any {
                    RepresentativeMediaSelector.visuallyDuplicate(it.photo, photo)
                }) continue
                val liked = features != null && (features.category in favoriteCategories ||
                    features.labels.any { it in favoriteLabels })
                val scene = scenes.getOrPut(photo.id) {
                    evaluator.scene(photo, pool.anchor.spatialAnchor.takeUnless { pool.moving }, pool.moving)
                }
                // Only diversify within a stop. The route spread and manual selections keep priority.
                val chapter = when {
                    pool.moving -> 0
                    pool.chosen.isEmpty() && scene.role == SceneRole.VIEW && favoriteCategories.isEmpty() -> 65
                    pool.chosen.any { (scenes[it.mediaId] ?: evaluator.scene(it.photo)).role == scene.role } -> -150
                    pool.chosen.isNotEmpty() -> 65
                    else -> 0
                }
                val repeated = features != null && pool.chosen.any { chosen ->
                    val other = chosen.photo.visualFeatures ?: return@any false
                    val common = features.labels.count { it in other.labels }
                    common >= 2 && common * 3 >= features.labels.size + other.labels.size
                }
                val fresh = features != null && features.category != "other" && features.category !in variety
                val related = features != null && pool.chosen.any { choice ->
                    val past = choice.photo.visualFeatures ?: return@any false
                    StorySignals.related(features.hash, past.hash, features.labels, past.labels)
                }
                val distinct = pool.chosen.none { prior ->
                    prior.photo.visualFeatures?.category == features?.category &&
                        prior.photo.visualFeatures?.subjectCandidate == features?.subjectCandidate
                }
                val separated = pool.chosen.all { prior ->
                    abs(prior.effectiveStoryTimestampEpochMs - moment.effectiveStoryTimestampEpochMs) >= 180000L
                }
                // A longer chapter must add a new subject or another moment, never just fill its quota.
                val extra = !pool.moving && tier == 2 && pool.chosen.size >= 3
                if (extra && (features == null || features.emptyFrame || related ||
                    !(distinct || (separated && !repeated)))) continue
                val personal = features?.let { StorySignals.preference(it.category,it.labels,taste) } ?: 0
                val intent = StorySignals.contextBonus(tier, (features?.faceCount ?: 0)>0,
                    scene.corroborated, distinct, related)
                val score = RepresentativeMediaSelector.scorePhoto(photo) + personal + intent + gap*1450 +
                    (if (liked) (if (pool.moving) 60 else 140) else 0) + scene.bonus + chapter +
                    (if (fresh) 45 else 0) - (if (repeated) 125 else 0)
                if (score > top) {
                    top = score
                    winner = moment.copy(reasons=moment.reasons + buildList {
                        if (pool.moving) add("route")
                        if (scene.corroborated) add(if(features?.geographicHint==true) "sightHint" else "subject")
                        else if (scene.matchingTags) add("setting")
                        if (!pool.moving) add(scene.role.key)
                        if (liked) add("preference")
                        if (personal > 0) add("taste")
                        if (extra) add(if (distinct) "newSubject" else "laterMoment")
                        if ((features?.portraitBonus ?: 0) >= 45) add("portrait")
                        if (fresh) add("variety")
                        if ((features?.qualityScore ?: 0) >= 320) add("quality")
                        if (isEmpty()) add("visit")
                    })
                }
            }
            val best = winner ?: return false
            pick(pool,best)
            return true
        }

        // Round-robin by local diary day, then spread across parents before deepening any one stop.
        fun fill(moving: Boolean, target: Int) {
            val active = pools.filter { it.moving == moving }.toMutableList()
            val counts = active.groupBy { it.day }.mapValues { (_, group) -> group.sumOf { it.chosen.size } }.toMutableMap()
            val priority = compareBy<Pool> { counts[it.day] ?: 0 }.thenBy { it.chosen.size }
                .thenByDescending { it.weight + (if (moving) it.separation*20 else 0.0) }.thenBy { it.anchor.startTimestampEpochMs }.thenBy { it.anchor.anchorId }
            while (active.isNotEmpty() && selected.size < target) {
                val pool = active.minWith(priority)
                if (!choose(pool)) active.remove(pool)
                else counts[pool.day] = counts.getValue(pool.day) + 1
            }
        }
        val pinnedOnRoad = selected.values.count { it.routeFraction != null }
        val reserve = (budget*.40).roundToInt() - pinnedOnRoad
        fill(true, min(budget, selected.size+max(0,reserve)))
        fill(false,min(budget,base+selected.values.count { it.routeFraction != null }))
        fill(true,budget)
        return selected.values.sortedWith(order)
    }
}
