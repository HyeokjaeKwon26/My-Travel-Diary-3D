package com.traveler.feature.home

import android.content.Context
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.model.Trip
import com.traveler.feature.atlas.AtlasDay
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.KSerializer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicLong

/** Versioned, disposable projections only. The Room data and the saved photo analysis remain authoritative. */
internal object LibraryIndex {
    @Volatile private var root:File? = null
    private var installedBytes:Long? = null
    @Synchronized fun attach(c:Context) {
        val path = File(c.cacheDir,"library-v12")
        if (path != root) {
            root = path
            installedBytes = null
            trimMemory()
        }
    }
    private const val MAX_RECORD = 4 * 1024 * 1024
    private const val LIMIT = 32 * 1024 * 1024
    private fun file(name:String,id:String) = root?.let { File(it,"$name-${TripMediaFiles.hash(id)}") }
    @Synchronized private fun publish(temp:File,target:File,key:Key) {
        if ((versions[key.id] ?: 0L) != key.stamp) return
        val oldBytes = target.length()
        val newBytes = temp.length()
        if (!temp.renameTo(target)) return
        // One listing per cold cache or eviction, not one per indexed trip. A dropped
        // file may overestimate the running count until the next sweep, never the reverse.
        val estimate = installedBytes?.let { it - oldBytes + newBytes }
        if (estimate != null && estimate <= LIMIT) { installedBytes = estimate; return }
        val files = target.parentFile?.listFiles()?.filter { !it.name.endsWith(".tmp") }
            ?: run { installedBytes = null; return }
        var total = files.sumOf { it.length() }
        if (total > LIMIT) for (old in files.sortedBy { it.lastModified() }) {
            val bytes = old.length()
            if (old.delete()) total -= bytes
            if (total <= LIMIT * 3 / 4) break
        }
        installedBytes = total
    }
    private val sequence = AtomicLong()
    private val versions = mutableMapOf<String,Long>()
    private data class Key(val id:String,val stamp:Long,val features:Long,val copies:Long,val taste:Map<String,Int>,val label:String,val count:Int,val created:Long)
    private class Pool<T>(private val name:String,serializer:KSerializer<T>,val weight:(List<T>)->Int) {
        private val codec=ListSerializer(serializer)
        private fun readDisk(path:File,signature:String):List<T>? = try {
            if (!path.isFile || path.length()>MAX_RECORD) null
            else GZIPInputStream(path.inputStream().buffered()).bufferedReader().use { input ->
                if(input.readLine()!=signature) null else Json.decodeFromString(codec,input.readText())
            }
        } catch (_:Exception) { null }
        private fun saveDisk(key:Key,path:File,signature:String,value:List<T>) {
            try {
                val dir=path.parentFile ?: return
                dir.mkdirs()
                val tmp=File.createTempFile("index", ".tmp",dir)
                try {
                    GZIPOutputStream(tmp.outputStream().buffered()).bufferedWriter().use {
                        it.write(signature); it.newLine(); it.write(Json.encodeToString(codec,value))
                    }
                    if (tmp.length()<=MAX_RECORD) publish(tmp,path,key)
                } finally { tmp.delete() }
            } catch (_:Exception) { /* storage is optional */ }
        }
        private val entries = LinkedHashMap<Key,List<T>>(16,.75f,true)
        private var size = 0
        private fun units(v: List<T>) = weight(v).coerceAtLeast(1)
        suspend fun read(key:Key, create:suspend ()->List<T>):List<T> {
            synchronized(entries) { entries[key]?.let { return it } }
            val path = file(name,key.id)
            val signature = TripMediaFiles.hash(key.copy(stamp=0L,taste=key.taste.toSortedMap()).toString())
            val disk = path?.let { readDisk(it,signature) }
            currentCoroutineContext().ensureActive()
            val value = disk ?: create()
            currentCoroutineContext().ensureActive()
            if (disk==null && path!=null && units(value)<=8000) saveDisk(key,path,signature,value)
            val cost = units(value)
            if (cost <= 8000) synchronized(entries) {
                entries.put(key,value)?.let { size -= units(it) }
                size += cost
                while (size > 16000) size -= units(entries.remove(entries.keys.first())!!)
            }
            return value
        }
        fun clear() = synchronized(entries) { entries.clear(); size=0 }
        fun drop(id:String) = synchronized(entries) {
            file(name,id)?.delete()
            entries.keys.filter { it.id == id }.forEach { size -= units(entries.remove(it)!!) }
        }
    }
    private val photos=Pool("shelf",ShelfDay.serializer()) { it.sumOf { d -> d.mediaCount + 3 } }
    private val world=Pool("atlas",AtlasDay.serializer()) { it.sumOf { d -> d.media + d.paths.sumOf { line -> line.size } + 3 } }
    fun trimMemory() { photos.clear(); world.clear() }
    @Synchronized fun changed(id:String) {
        versions[id]=sequence.incrementAndGet()
        photos.drop(id)
        world.drop(id)
    }
    private fun key(c:Context,row:Trip,taste:Map<String,Int>):Key {
        val hash=TripMediaFiles.hash(row.id)
        return Key(row.id,synchronized(this){ versions[row.id] ?: 0L },
            File(c.filesDir,"trip_memories/$hash.json").lastModified(), File(c.filesDir,"trip_media/$hash").lastModified(),
            taste.toMap(),row.title,row.totalMediaCount,row.createdAtEpochMs)
    }
    suspend fun shelf(c:Context,row:Trip,block:suspend ()->List<ShelfDay>)=photos.read(key(c,row,emptyMap()),block)
    suspend fun atlas(c:Context,row:Trip,taste:Map<String,Int>,block:suspend ()->List<AtlasDay>)=world.read(key(c,row,taste),block)
}
