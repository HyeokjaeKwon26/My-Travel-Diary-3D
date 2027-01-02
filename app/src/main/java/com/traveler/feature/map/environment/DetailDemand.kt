package com.traveler.feature.map.environment

import com.traveler.feature.map.environment.GeoDetail.Key

/**
 * Priority order for LOCAL files. Keep the current view and the nearest usable fallback
 * ahead of predicted tiles. Loading four ancestors for every future tile can otherwise
 * evict the actual visible map from the LRU during a fast flight.
 */
internal object DetailDemand {
    const val CAPACITY = 48

    fun plan(visible:List<Key>, upcoming:List<Key>, available:(Key)->Boolean):List<Key> =
        plan(visible,upcoming,CAPACITY,available)

    // A worker must not evict its own first (centre) tile while decoding
    // parents or prefetching neighbours on devices with a smaller bitmap LRU.
    fun plan(visible:List<Key>, upcoming:List<Key>, capacity:Int, available:(Key)->Boolean):List<Key> {
        require(capacity in 1..CAPACITY)
        val chosen=linkedSetOf<Key>()
        val examined=HashMap<Key,Boolean>()
        fun take(key:Key):Boolean {
            if (key in chosen) return true
            if (chosen.size>=capacity || !examined.getOrPut(key) { available(key) }) return false
            chosen.add(key)
            return true
        }
        fun collect(keys:List<Key>) {
            if (chosen.size>=capacity) return
            // First, every visible exact tile. Then only the nearest available
            // ancestor, also used by the zoom and arrival dissolves.
            keys.forEach { take(it) }
            val holes=mutableListOf<Key>()
            for (key in keys) {
                if (chosen.size>=capacity) return
                val floor=maxOf(6,key.z-4)
                var parent=key.parent()
                while (parent.z>=floor && !take(parent)) parent=parent.parent()
                if (key !in chosen && parent.z<floor && key.z<14) holes+=key
            }
            for(key in holes) for (dx in 0..1) for (dy in 0..1) {
                if(chosen.size>=capacity) return
                take(Key(key.z+1,key.x*2+dx,key.y*2+dy))
            }
        }
        collect(visible)
        collect(upcoming)
        return chosen.toList()
    }
}
