package com.traveler.feature.home

import android.content.Context
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.model.Trip
import com.traveler.domain.repository.LIBRARY_PAGE_SIZE
import com.traveler.domain.repository.TripRepository
import kotlinx.coroutines.CancellationException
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
        private fun signature(key: Key) =
            TripMediaFiles.hash(key.copy(stamp=0L,taste=key.taste.toSortedMap()).toString())

        private fun remember(key: Key, value: List<T>) = synchronized(LibraryIndex) {
            // Hold the locks in the same order as changed(). A stale batch must not
            // reinsert an entry dropped by a concurrent edit.
            val cost = units(value)
            if (cost <= 8000 && current(key)) synchronized(entries) {
                entries.put(key,value)?.let { size -= units(it) }
                size += cost
                while (size > 16000) size -= units(entries.remove(entries.keys.first())!!)
            }
        }

        suspend fun cached(key: Key): List<T>? {
            synchronized(entries) { entries[key]?.let { return it } }
            val path = file(name,key.id) ?: return null
            val value = readDisk(path,signature(key)) ?: return null
            currentCoroutineContext().ensureActive()
            remember(key,value)
            return value
        }

        suspend fun store(key: Key, value: List<T>): List<T> {
            currentCoroutineContext().ensureActive()
            val path = file(name,key.id)
            if (path!=null && units(value)<=8000 && current(key)) saveDisk(key,path,signature(key),value)
            remember(key,value)
            return value
        }

        suspend fun read(key:Key, create:suspend ()->List<T>):List<T> =
            cached(key) ?: store(key, create())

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
    @Synchronized private fun current(key: Key) = (versions[key.id] ?: 0L) == key.stamp

    // Probe both caches first, then batch *only* misses. Publish in caller order:
    // two trips may have the same day and the atlas uses a stable date sort.
    private suspend fun <T> collect(
        c: Context, rows: List<Trip>, repo: TripRepository, pool: Pool<T>, taste: Map<String,Int>,
        progress: (Int) -> Unit, project: (Trip) -> List<T>
    ): Pair<List<T>,Int> {
        val output = mutableListOf<T>()
        var failed = 0
        for (start in rows.indices step LIBRARY_PAGE_SIZE) {
            val page = rows.subList(start, minOf(start + LIBRARY_PAGE_SIZE, rows.size))
            val keys = page.map { key(c,it,taste) }
            val hits = keys.map {
                currentCoroutineContext().ensureActive()
                pool.cached(it)
            }
            val needed = keys.indices.filter { hits[it] == null }.map { keys[it].id }
            val fresh = if (needed.isEmpty()) emptyMap() else try {
                repo.projectPage(needed, project)
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                // A damaged row must not hide a whole page. Isolate the affected trip below.
                emptyMap()
            }
            for (i in page.indices) {
                currentCoroutineContext().ensureActive()
                try {
                    val key = keys[i]
                    val value = hits[i] ?: fresh[key.id]?.let { pool.store(key,it) }
                    output += if (value!=null && current(key)) value else {
                        val retry = LibraryIndex.key(c,page[i],taste)
                        val updated = pool.read(retry) { project(requireNotNull(repo.getTripById(retry.id))) }
                        check(current(retry))
                        updated
                    }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { failed++ }
                progress(start+i+1)
            }
        }
        return output to failed
    }

    suspend fun shelfPage(c: Context, rows: List<Trip>, repo: TripRepository,
                          progress: (Int) -> Unit, project: (Trip) -> List<ShelfDay>) =
        collect(c,rows,repo,photos,emptyMap(),progress,project)

    suspend fun atlasPage(c: Context, rows: List<Trip>, repo: TripRepository, taste: Map<String,Int>,
                          progress: (Int) -> Unit, project: (Trip) -> List<AtlasDay>) =
        collect(c,rows,repo,world,taste,progress,project)

    suspend fun shelf(c:Context,row:Trip,block:suspend ()->List<ShelfDay>)=photos.read(key(c,row,emptyMap()),block)
    suspend fun atlas(c:Context,row:Trip,taste:Map<String,Int>,block:suspend ()->List<AtlasDay>)=world.read(key(c,row,taste),block)
}
