package com.traveler.feature.home

import android.content.Context
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.model.Trip
import com.traveler.feature.atlas.AtlasDay
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Bounded, process-local projections. Never retain complete trips, permissions or decoded bitmaps. */
internal object LibraryIndex {
    private val sequence = AtomicLong()
    private val versions = mutableMapOf<String,Long>()
    private data class Key(val id:String,val stamp:Long,val features:Long,val copies:Long,val taste:Map<String,Int>,val label:String,val count:Int)
    private class Pool<T>(val weight:(List<T>)->Int) {
        private val entries = LinkedHashMap<Key,List<T>>(16,.75f,true)
        private var size = 0
        private fun units(v: List<T>) = weight(v).coerceAtLeast(1)
        suspend fun read(key:Key, create:suspend ()->List<T>):List<T> {
            synchronized(entries) { entries[key]?.let { return it } }
            val value = create()
            val cost = units(value)
            if (cost <= 8000) synchronized(entries) {
                entries.put(key,value)?.let { size -= units(it) }
                size += cost
                while (size > 16000) size -= units(entries.remove(entries.keys.first())!!)
            }
            return value
        }
        fun drop(id:String) = synchronized(entries) {
            entries.keys.filter { it.id == id }.forEach { size -= units(entries.remove(it)!!) }
        }
    }
    private val photos=Pool<ShelfDay> { it.sumOf { d -> d.mediaCount + 3 } }
    private val world=Pool<AtlasDay> { it.sumOf { d -> d.media + d.paths.sumOf { line -> line.size } + 3 } }
    @Synchronized fun changed(id:String) {
        versions[id]=sequence.incrementAndGet()
        photos.drop(id)
        world.drop(id)
    }
    private fun key(c:Context,row:Trip,taste:Map<String,Int>):Key {
        val hash=TripMediaFiles.hash(row.id)
        return Key(row.id,synchronized(this){ versions[row.id] ?: 0L },
            File(c.filesDir,"trip_memories/$hash.json").lastModified(), File(c.filesDir,"trip_media/$hash").lastModified(),
            taste.toMap(),row.title,row.totalMediaCount)
    }
    suspend fun shelf(c:Context,row:Trip,block:suspend ()->List<ShelfDay>)=photos.read(key(c,row,emptyMap()),block)
    suspend fun atlas(c:Context,row:Trip,taste:Map<String,Int>,block:suspend ()->List<AtlasDay>)=world.read(key(c,row,taste),block)
}
