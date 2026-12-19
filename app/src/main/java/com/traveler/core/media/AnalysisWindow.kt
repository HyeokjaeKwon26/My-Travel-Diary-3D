package com.traveler.core.media

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** One frame being read, one in inference. The hand-off owns any unreceived frame. */
internal suspend fun <T : Any> analyzeWindow(
    indices: List<Int>,
    read: (Int) -> T,
    release: (T) -> Unit,
    consume: suspend (Int, T) -> Unit
) = coroutineScope {
    val channel = Channel<T>(capacity = Channel.RENDEZVOUS, onUndeliveredElement = release)
    val producer = launch(Dispatchers.IO) {
        for (i in indices) {
            ensureActive()
            channel.send(read(i))
        }
    }
    try {
        for (i in indices) {
            val input = channel.receive()
            try { consume(i,input) } finally { release(input) }
        }
    } finally {
        channel.cancel()
        producer.cancel()
    }
}
