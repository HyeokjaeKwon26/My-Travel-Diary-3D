package com.traveler.feature.map.environment

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

private const val DETAIL_MEMORY = 16 * 1024 * 1024
private const val DISK_LIMIT = 64L * 1024 * 1024
private const val INDEX_TTL = 24L * 60 * 60 * 1000

private inline fun <T> optional(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal object EnvironmentStore {
    @Volatile private var bundled: LandCover? = null
    private val caches = mutableMapOf<File, EnvironmentCache>()

    fun base(context: Context): LandCover = bundled ?: synchronized(this) {
        bundled ?: LandCover(optional {
            context.assets.open("environment/world.bin").use { CoverGrid.world(it) }
        }).also { bundled = it }
    }

    @Synchronized private fun store(context: Context): EnvironmentCache {
        val directory = File(context.noBackupFilesDir, "environment_v1")
        return caches.getOrPut(directory) { EnvironmentCache(directory) }
    }

    fun bytes(context: Context): Long = store(context).bytes()
    suspend fun clear(context: Context) = withContext(Dispatchers.IO) { store(context).clear() }

    suspend fun load(
        context: Context, model: TravelMapRenderModel, download: Boolean,
        permitsDownload: () -> Boolean = { true },
        progress: (Int, Int) -> Unit = { _, _ -> }
    ): LandCover = withContext(Dispatchers.IO) {
        val fallback = base(context)
        val plan = planEnvironment(model)
        if (plan.isEmpty()) return@withContext fallback
        val manager = if (download) optional { context.getSystemService(ConnectivityManager::class.java) } else null
        val network = optional { manager?.activeNetwork }
        fun online(): Boolean {
            if (manager == null || network == null || !permitsDownload() || manager.activeNetwork != network) return false
            val caps = manager.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        // Bind the sockets as well as checking policy on redirects. A disappearing
        // Wi-Fi network must not transfer a pending request to mobile data.
        val remote: (suspend (String, Int) -> ByteArray)? = if (network != null && optional { online() } == true) {
            { url, limit ->
                fetchEnvironment(url, limit, ::online) { uri -> network.openConnection(uri.toURL()) as HttpURLConnection }
            }
        } else null
        val tiles = store(context).load(plan, remote, {
            context.assets.open("environment/manifest.json").use { EnvironmentRelease.parse(it.bounded(MANIFEST_LIMIT)) }
        }, progress)
        fallback.withTiles(tiles)
    }
}

/** One replaceable file per region. Keep its checksum and scale with the compressed
 * bytes so that a partial update, an expired index, or an offline export can still
 * read the last verified copy. No journey identifiers or coordinates are stored. */
internal class EnvironmentCache(private val directory: File, private val diskLimit: Long = DISK_LIMIT) {
    private val downloads = Mutex()
    @Volatile private var generation = 0L
    private val index = File(directory, "manifest.json")

    fun bytes(): Long = directory.listFiles()?.sumOf { it.length() } ?: 0L

    @Synchronized fun clear() {
        generation++
        directory.listFiles()?.forEach { if (it.isFile) it.delete() }
    }

    @Synchronized private fun save(file: File, epoch: Long, write: (DataOutputStream) -> Unit) {
        if (epoch != generation) return
        directory.mkdirs()
        val temp = File(directory, "pending.part")
        try {
            DataOutputStream(temp.outputStream().buffered()).use(write)
            require(temp.length() <= diskLimit)
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            var total = bytes()
            if (total > diskLimit) {
                val oldest = directory.listFiles().orEmpty().filter { it != file }.sortedBy { it.lastModified() }
                for (candidate in oldest) {
                    val length = candidate.length()
                    if (candidate.delete()) total -= length
                    if (total <= diskLimit) break
                }
            }
        } finally {
            temp.delete()
        }
    }

    private suspend fun release(
        epoch: Long, fetch: suspend (String, Int) -> ByteArray,
        embedded: () -> EnvironmentRelease
    ): EnvironmentRelease? {
        val cached = optional { index.inputStream().use { EnvironmentRelease.parse(it.bounded(MANIFEST_LIMIT)) } }
        if (cached != null && System.currentTimeMillis() - index.lastModified() in 0 until INDEX_TTL) return cached
        return optional {
            val bytes = fetch(MANIFEST_URL, MANIFEST_LIMIT)
            val latest = EnvironmentRelease.parse(bytes)
            optional { save(index, epoch) { it.write(bytes) } }
            latest
        } ?: cached ?: optional { embedded() }
    }

    private class Local(val spec: PackSpec, val resolution: Int, val grid: CoverGrid)

    private fun read(file: File, key: String, budget: Int): Local? = optional {
        DataInputStream(file.inputStream().buffered()).use { input ->
            require(input.readUTF() == key)
            val resolution = input.readInt()
            val spec = PackSpec(input.readInt(), input.readUTF())
            spec.validate(resolution)
            require(100 * resolution * resolution <= budget)
            val data = ByteArray(spec.bytes)
            input.readFully(data)
            require(input.read() == -1)
            val grid = spec.decode(data, resolution)
            file.setLastModified(System.currentTimeMillis())
            Local(spec, resolution, grid)
        }
    }

    suspend fun load(
        plan: List<Int>, fetch: (suspend (String, Int) -> ByteArray)?,
        embedded: () -> EnvironmentRelease, progress: (Int, Int) -> Unit
    ): Map<Int, CoverGrid> {
        val epoch = generation
        // An export reading local files never queues behind an in-flight HTTP request.
        if (fetch != null) downloads.lock()
        try {
            if (epoch != generation) return emptyMap()
            val release = if (fetch != null) release(epoch, fetch, embedded) else null
            val tiles = mutableMapOf<Int, CoverGrid>()
            var available = DETAIL_MEMORY
            var failures = 0
            val keys = plan.take(MAX_TILES)
            progress(0, keys.size)
            for ((i, id) in keys.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (epoch != generation) break
                val key = tileName(id)
                val file = File(directory, "$key.tile")
                val local = read(file, key, available)
                val spec = release?.packs?.get(key)
                var grid = local?.grid
                if (release != null && fetch != null && spec != null && failures < 3 &&
                    (local == null || spec != local.spec || release.pixelsPerDegree != local.resolution)) {
                    val resolution = release.pixelsPerDegree
                    if (100 * resolution * resolution <= available) {
                        val fresh = optional {
                            val data = fetch(release.url(key), spec.bytes)
                            val decoded = spec.decode(data, resolution)
                            currentCoroutineContext().ensureActive()
                            optional {
                                save(file, epoch) {
                                    it.writeUTF(key)
                                    it.writeInt(resolution)
                                    it.writeInt(spec.bytes)
                                    it.writeUTF(spec.sha256)
                                    it.write(data)
                                }
                            }
                            decoded
                        }
                        if (fresh == null) failures++ else grid = fresh
                    }
                }
                if (grid != null) {
                    tiles[id] = grid
                    available -= grid.size
                }
                progress(i + 1, keys.size)
            }
            return tiles
        } finally {
            if (fetch != null) downloads.unlock()
        }
    }
}
