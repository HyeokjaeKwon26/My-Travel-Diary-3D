package com.traveler.feature.map.environment

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

internal class MapWait(val millis: Long, cause: IOException? = null) :
    IOException("지도 서버가 응답하지 않습니다. 잠시 후 다시 시도해 주세요.", cause)

internal class MapStatus(val code: Int, val retryMillis: Long, val directory: Boolean = false) :
    IOException("지도 응답 오류 $code")

internal fun retryAfterMillis(value: String?, date: Long, now: Long): Long {
    val seconds = value?.trim()?.toLongOrNull()
    return if (seconds != null) seconds.coerceIn(0L, Int.MAX_VALUE.toLong()) * 1000
    else (date - now).coerceAtLeast(0)
}

/** One circuit for the OpenFreeMap host only, shared by live views and explicit route packs.
 * A single request can probe after cooldown. No disk lookup waits for this lock. */
internal class TileServer(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val jitter: () -> Long = { Random.nextLong(250) }
) {
    private val lock = Mutex()
    private var until: Long? = null
    private var failures = 0

    suspend fun <T : Any> request(block: suspend () -> T): T = lock.withLock {
        val remaining = until?.minus(clock()) ?: 0L
        if (remaining > 0) throw MapWait(remaining)
        try {
            val value = withTimeoutOrNull(15_000L) { block() }
                ?: throw SocketTimeoutException("지도 응답 시간 초과")
            until = null
            failures = 0
            value
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            val status = error as? MapStatus
            // A missing tile or a malformed payload must not silence other tiles.
            if (status != null && !status.directory && status.code !in listOf(403, 408, 429)
                && status.code !in 500..599) throw status
            val backoff = (1_000L shl failures).coerceAtMost(60_000L) + jitter()
            failures = minOf(6, failures + 1)
            val pause = maxOf(backoff, status?.retryMillis ?: 0L, if (status?.code == 403) 300_000L else 0L)
            until = clock() + pause
            throw MapWait(pause, error)
        }
    }
}

/** Conflated viewport updates and a single cancellable timer share one consumer.
 * Re-read the latest foreground demand after a wake, including a stationary viewport. */
internal class VisibleRequests<K : Any>(private val demand: () -> List<K>) {
    private val changes = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var fetching: Pair<K, Job>? = null

    fun changed() {
        fetching?.let { (key, job) -> if (key !in demand()) job.cancel() }
        changes.trySend(Unit)
    }

    suspend fun run(load: suspend (K) -> Unit) = supervisorScope {
        var wait = 0L
        val rejected = LinkedHashMap<K, Long>()
        while (isActive) {
            if (wait == 0L) changes.receive()
            else withTimeoutOrNull(wait) { changes.receive() }
            wait = 0L
            for (key in demand()) {
                ensureActive()
                if (key !in demand()) continue
                if ((rejected[key] ?: Long.MIN_VALUE) > System.nanoTime()) continue
                rejected.remove(key)
                val request = async(start = CoroutineStart.LAZY) { if (key in demand()) load(key) }
                fetching = key to request
                try {
                    request.await()
                } catch (cancel: CancellationException) {
                    ensureActive() // A hidden tile cancels only its child. A closed session cancels everything.
                } catch (retry: MapWait) {
                    wait = retry.millis
                    break
                } catch (_: Exception) {
                    // Bound negative caching of missing, corrupt or unwriteable individual tiles.
                    rejected[key] = System.nanoTime() + 300_000_000_000L
                    if (rejected.size > 128) rejected.remove(rejected.keys.first())
                } finally {
                    fetching = null
                }
            }
        }
    }
}
