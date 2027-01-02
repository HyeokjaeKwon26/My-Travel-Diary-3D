package com.traveler.feature.map.environment

import com.traveler.feature.map.environment.GeoDetail.Key
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlin.math.*
import com.traveler.core.model.TransportMode

/** Same XYZ grid for trip storage, interactive view and export. A compact journey
 * gets a full 5x5 field around its stops, including the oblique camera margin.
 * A road trip keeps its broad corridor and distributes detail among key scenes. */
internal object CameraTiles {
    fun around(center: Key, radius:Int): List<Key> {
        require(radius in 0..3 && center.z in 6..14)
        val n = 1 shl center.z
        return buildList {
            for (r in 0..radius) for (dy in -r..r) for (dx in -r..r) {
                if (max(abs(dx),abs(dy)) != r || center.y + dy !in 0 until n) continue
                add(Key(center.z, Math.floorMod(center.x+dx,n), center.y+dy))
            }
        }
    }

    fun plan(model:TravelMapRenderModel):List<Key> {
        val legacy=RoutePack.plan(model)
        val centers=legacy.filter { it.z==14 }.map { it.parent() }.distinct().ifEmpty {
            legacy.filter { it.z==12 }.take(8).map { Key(13, it.x*2,it.y*2) }
        }
        if (centers.isEmpty()) return legacy
        val result=linkedSetOf<Key>()
        val reserve=if (legacy.size<=96) 96 else 54
        val keyframes=RoutePack.sample(centers,10)
        fun addRings(keys:List<Key>,radius:Int) {
            val areas=keys.map { around(it,radius) }
            for (i in 0 until (radius*2+1).let { it*it }) for (area in areas) {
                if (result.size>=reserve) return
                area.getOrNull(i)?.let { result.add(it) }
            }
        }
        addRings(keyframes,1)
        addRings(keyframes.map { it.parent() }.distinct(),1)
        addRings(keyframes,2)
        addRings(keyframes.map { it.parent().parent() }.distinct(),1)
        // A long flight or road trip must not spend the entire quota at departure.
        val context = legacy.filter { it.z<=10 }.take(36)
        val overview=(context+result+legacy).distinct()
        val stops=model.visits.filterNot { it.placeName=="Private place" }.map { it.location }
        val tracks=RoutePack.sample(model.segments.filterNot { it.isRecordingGap ||
            it.effectiveMode==TransportMode.AIRPLANE },512)
        val walking=linkedSetOf<Key>()
        val points=linkedSetOf<Key>()
        val crossed=linkedSetOf<Key>()
        val perTrack=min(4096,65536/max(1,tracks.size))
        var work=65536
        for(leg in tracks) {
            val onFoot=leg.effectiveMode==TransportMode.WALK || leg.effectiveMode==TransportMode.RUN ||
                leg.effectiveMode==TransportMode.BICYCLE
            var prev=ChartRoute.xy(leg.startPoint)
            fun step(point:com.traveler.core.common.geo.GeoPoint) {
                if(onFoot) walking+=RoutePack.key(point,14)
                points+=RoutePack.key(point,13)
                val next=ChartRoute.xy(point)
                // Avoid requesting invented corridors for long, sparse jumps.
                if(work>0 && abs(next.second-prev.second)<.026 &&
                    abs(Math.IEEEremainder(next.first-prev.first,16.0))<.026) {
                    work-=RoutePack.walk(prev,next,13,crossed)
                }
                prev=next
            }
            step(leg.startPoint)
            if(leg.simplifiedPoints.isNotEmpty())RoutePack.sample(leg.simplifiedPoints,perTrack).forEach(::step)
            else RoutePack.sample(leg.rawPoints,perTrack).forEach { step(it.coordinate) }
            step(leg.endPoint)
        }
        val focus=stops.distinct().map { RoutePack.key(it,14) }.distinct()
        val core=focus.map { it.parent() }.distinct()
        val plan=linkedSetOf<Key>()
        fun include(candidates:Collection<Key>,quota:Int=RoutePack.MAX) {
            val free=min(quota,RoutePack.MAX-plan.size)
            if(free<=0)return
            val next=candidates.distinct().filterNot(plan::contains)
            if(next.size<=free)plan.addAll(next)
            else repeat(free) { plan.add(next[((it+.5)*next.size/free).toInt()]) }
        }
        // Prioritise stops and distributed samples even on a partial download.
        // Reserve space in the first pass for real walking observations. Neighbours
        // cover streets at tile edges. Never interpolate a walk across a recording gap.
        val local=RoutePack.sample(walking.toList(),24)
        // Never spend the whole first connection on regional rings. Fetch
        // a usable street and footprint at the first observed walking point,
        // then bridge to stops, the first road and the broader route.
        val start=local.firstOrNull() ?: focus.firstOrNull()
        if(start!=null) include(listOf(start.parent(),start))
        include(points.take(1))
        include(local.map { it.parent() },6)
        include(local,6)
        include(core,4)
        // Complete a usable context before distributing isolated fine cells.
        // Keep the first on-foot sample and its parent first for short connections.
        val anchors=(listOfNotNull(start?.parent(),points.firstOrNull())+core+local.map { it.parent() }).distinct()
        fun cover(centres:List<Key>,radius:Int,quota:Int) {
            val limit=minOf(RoutePack.MAX,plan.size+quota)
            for(key in centres) {
                val ring=around(key,radius)
                if(plan.size+ring.count { it !in plan }<=limit)plan.addAll(ring)
                if(plan.size>=limit)break
            }
        }
        cover(anchors.take(1).map { it.parent() },1,9)
        cover(anchors.take(1),1,9)
        include(context)
        cover(RoutePack.sample(anchors.map { it.parent() }.distinct(),6),1,32)
        include(local.map { it.parent() },10)
        include(local,10)
        include(core,if(local.isEmpty()) 92 else 60)
        include(focus,if(local.isEmpty()) 64 else 32)
        if(local.isNotEmpty()) {
            // A lower-resolution apron is cheaper than extending every footprint
            // tile. Keep the streets connected at the edge of an oblique view.
            include(local.map { it.parent() }.distinct().flatMap { around(it,1) },16)
            include(local.flatMap { around(it,1) },24)
        }
        include(points,64)
        include(overview)
        // Spend spare capacity on complete neighbourhoods, not on isolated
        // corner tiles. Preserve room for known points later on a long trip.
        val room=(RoutePack.MAX-plan.size-points.size.coerceAtMost(480)-walking.size.coerceAtMost(80)).coerceAtLeast(0)
        val hubs=RoutePack.sample(anchors,12)
        cover(hubs.map { it.parent() }.distinct(),2,minOf(room/3,96))
        cover(hubs,2,minOf(room/3,108))
        cover(RoutePack.sample((local+focus).distinct(),8),1,minOf(room/3,72))
        include(walking,80)
        include(core,128)
        include(points,480)
        include(focus,72)
        include(crossed,150)
        include(points)
        include(crossed)
        include(core)
        include(focus)
        if(core.size>1 && (points.size>12 || core.size>4))
            include(RoutePack.sample(core,128).flatMap { around(it,1) })
        return plan.toList()
    }
}
