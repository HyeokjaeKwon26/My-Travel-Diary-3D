package com.traveler.feature.home

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Combine only requests from cards currently in composition. No unbounded queue or second image cache. */
internal class VisibleAlbums<T : Any>(
    scope: CoroutineScope,
    private val maxPage: Int,
    private val load: suspend (List<String>) -> Map<String,T>
) {
    private class Request<T>(val id: String, val reply: CompletableDeferred<T?>)
    private val queue = Channel<Request<T>>(maxPage * 2, onUndeliveredElement = { it.reply.cancel() })

    init {
        require(maxPage > 0)
        scope.launch {
            for (first in queue) {
                val requests = mutableListOf(first)
                try {
                    if (first.reply.isActive) delay(12)
                    while (requests.size < maxPage) requests += queue.tryReceive().getOrNull() ?: break
                    val ids = requests.filter { it.reply.isActive }.map { it.id }.distinct()
                    if (ids.isEmpty()) continue
                    val result = try {
                        load(ids)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        // Preserve other albums if one saved trip is damaged.
                        val valid = mutableMapOf<String,T>()
                        if (ids.size > 1) for (id in ids) {
                            if (requests.none { it.id == id && it.reply.isActive }) continue
                            try { valid.putAll(load(listOf(id))) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { /* show a placeholder */ }
                        }
                        valid
                    }
                    requests.forEach { it.reply.complete(result[it.id]) }
                } finally { requests.forEach { it.reply.cancel() } }
            }
        }.invokeOnCompletion { queue.cancel() }
    }

    suspend fun get(id: String): T? {
        val reply = CompletableDeferred<T?>(currentCoroutineContext()[Job])
        try {
            queue.send(Request(id,reply))
            return reply.await()
        } finally { reply.cancel() }
    }
}
