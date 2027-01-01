package com.traveler.feature.map.environment

import com.traveler.feature.map.environment.GeoDetail.Key
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlin.math.*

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
        val keyframes=centers.take(10)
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
        return (context+result+legacy).distinct().take(RoutePack.MAX)
    }
}
