package com.traveler.feature.map.environment

import com.traveler.BuildConfig
import com.traveler.core.diagnostics.Operation
import com.traveler.core.diagnostics.SessionMetrics
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException
import kotlinx.coroutines.*
import org.json.JSONObject
import kotlin.coroutines.EmptyCoroutineContext

/** HTTPS requests to the fixed vector service. Both wire and expanded sizes are bounded. */
internal class MapSource(
    private val server: TileServer = provider,
    private val open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val allowed: () -> Boolean
) {
    private companion object {
        const val ROOT = "https://tiles.openfreemap.org/planet"
        val provider = TileServer()
    }

    suspend fun directoryUrl(): String = SessionMetrics.measure(Operation.MAP_DIRECTORY) {
        server.request {
            try {
                val data = fetch(ROOT, 262144)
                val template = JSONObject(String(data, Charsets.UTF_8)).getJSONArray("tiles").getString(0)
                val suffix = "/{z}/{x}/{y}.pbf"
                require(template.startsWith("$ROOT/") && template.endsWith(suffix))
                val revision = template.removePrefix("$ROOT/").removeSuffix(suffix)
                require(revision.matches(Regex("[A-Za-z0-9_-]{1,96}")))
                template
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (status: MapStatus) {
                throw status
            } catch (error: Exception) {
                throw IOException("지도 목록을 확인할 수 없습니다.", error)
            }
        }
    }

    suspend fun get(url: String, max: Int): ByteArray = SessionMetrics.measure(Operation.MAP_TILE) {
        require(url.startsWith("$ROOT/") && max in 1..GeoDetail.LIMIT)
        server.request { fetch(url, max) }
    }

    // HttpURLConnection reads are blocking. Cancel the connection off the UI thread
    // when the viewport, consent, parent scope or overall deadline changes.
    private suspend fun fetch(url: String, max: Int): ByteArray = suspendCancellableCoroutine { pending ->
        io.dispatch(EmptyCoroutineContext) {
            if (!pending.isActive) return@dispatch
            pending.resumeWith(runCatching {
                fun checkDemand() {
                    if (!pending.isActive || !allowed()) throw CancellationException("Map no longer visible")
                }
                checkDemand()
                val connection = open(url)
                pending.invokeOnCancellation {
                    io.dispatch(EmptyCoroutineContext) { runCatching { connection.disconnect() } }
                }
                try {
                    checkDemand()
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("User-Agent", "MyTravelDiary/${BuildConfig.VERSION_NAME} (+https://github.com/HyeokjaeKwon26/My-Travel-Diary)")
                    connection.setRequestProperty("Accept-Encoding", "gzip")
                    connection.connectTimeout = 4500
                    connection.readTimeout = 6500
                    val status = connection.responseCode
                    if (status == 204) return@runCatching ByteArray(0)
                    if (status != 200) {
                        val seconds = connection.getHeaderField("Retry-After")
                        val date = connection.getHeaderFieldDate("Retry-After", -1L)
                        throw MapStatus(status, retryAfterMillis(seconds, date, System.currentTimeMillis()), url == ROOT)
                    }
                    val source = object : FilterInputStream(connection.inputStream) {
                        private var remaining = max + 64 * 1024
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            checkDemand()
                            val n = super.read(b, off, len)
                            if (n > 0) remaining -= n
                            require(remaining >= 0)
                            return n
                        }
                    }.buffered()
                    source.mark(2)
                    val compressed = source.read() == 31 && source.read() == 139
                    source.reset()
                    (if (compressed) GZIPInputStream(source) else source).use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16_384)
                        while (true) {
                            checkDemand()
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(output.size() + n <= max)
                            output.write(buffer, 0, n)
                        }
                        output.toByteArray()
                    }
                } catch (error: IOException) {
                    checkDemand()
                    if (error is ZipException || error is EOFException)
                        throw IllegalArgumentException("지도 파일 형식 오류", error)
                    throw error
                } finally {
                    connection.disconnect()
                }
            })
        }
    }
}
