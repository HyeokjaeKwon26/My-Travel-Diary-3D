package com.traveler.feature.map.environment

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

private const val RELEASES = "/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/"
internal const val MANIFEST_LIMIT = 256 * 1024
internal const val MANIFEST_URL = "https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/latest/download/manifest.json"
private val versionTag = Regex("world-v[0-9]{1,8}\\.[0-9]{1,8}\\.[0-9]{1,8}")
private val tileKey = Regex("t(?:0[0-9]|1[0-7])_(?:[0-2][0-9]|3[0-5])")
private val digestHex = Regex("[a-fA-F0-9]{64}")
private val json = Json { ignoreUnknownKeys = true }

@Serializable
internal data class PackSpec(val bytes: Int, val sha256: String) {
    fun validate(resolution: Int) {
        require(resolution in 11..240)
        require(bytes in 18..(100 * resolution * resolution + 4096) && digestHex.matches(sha256))
    }

    fun decode(data: ByteArray, resolution: Int): CoverGrid {
        validate(resolution)
        require(data.size == bytes)
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        require(digest.indices.all { i ->
            (digest[i].toInt() and 255) == sha256.substring(i * 2, i * 2 + 2).toInt(16)
        })
        return CoverGrid.tile(data.inputStream(), resolution)
    }
}

@Serializable
internal data class EnvironmentRelease(
    val schema: Int, val version: String, val pixelsPerDegree: Int, val packs: Map<String, PackSpec>
) {
    fun url(key: String): String {
        require(key in packs && tileKey.matches(key) && versionTag.matches(version))
        return "https://github.com${RELEASES}download/$version/$key.gz"
    }

    companion object {
        fun parse(data: ByteArray): EnvironmentRelease {
            require(data.size in 1..MANIFEST_LIMIT)
            val release = json.decodeFromString<EnvironmentRelease>(data.decodeToString(throwOnInvalidSequence = true))
            with(release) {
                require(schema == 1 && versionTag.matches(version))
                require(packs.size in 1..648)
                for ((key, spec) in packs) {
                    require(tileKey.matches(key))
                    spec.validate(pixelsPerDegree)
                }
            }
            return release
        }
    }
}

internal fun permittedReleaseUri(uri: URI): Boolean {
    if (uri.scheme != "https" || uri.port != -1 || uri.rawUserInfo != null || uri.rawFragment != null) return false
    return when (uri.host) {
        "github.com" -> uri.rawQuery == null && (uri.toString() == MANIFEST_URL ||
            uri.rawPath.matches(Regex("${RELEASES}download/charts-v1[.]0[.]0/chart-(?:[01][0-9]{2}|2[0-4][0-9]|25[0-5])[.]mtc")) ||
            uri.rawPath.matches(Regex("${RELEASES}download/${versionTag.pattern}/(?:manifest\\.json|${tileKey.pattern}\\.gz)")))
        "release-assets.githubusercontent.com", "objects.githubusercontent.com" -> true
        else -> false
    }
}

/** The only requests are the public index and fixed region filenames. GitHub's CDN
 * uses expiring signed queries, so validate each redirect before opening a socket. */
internal suspend fun fetchEnvironment(
    url: String, limit: Int, connected: () -> Boolean,
    open: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }
): ByteArray {
    var uri = URI(url)
    require(uri.host == "github.com")
    repeat(5) {
        currentCoroutineContext().ensureActive()
        require(permittedReleaseUri(uri) && connected())
        val connection = open(uri)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("User-Agent", "MyTravelDiary-Environment")
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (connection.responseCode) {
                301, 302, 303, 307, 308 -> uri = uri.resolve(connection.getHeaderField("Location") ?: error("Redirect"))
                200 -> {
                    require(connection.contentLengthLong <= limit)
                    val coroutine = currentCoroutineContext()
                    return connection.inputStream.use { input -> input.bounded(limit) { coroutine.ensureActive() } }
                }
                else -> error("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }
    error("Too many redirects")
}

internal fun InputStream.bounded(limit: Int, checkActive: () -> Unit = {}): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        checkActive()
        val n = read(buffer)
        if (n < 0) return output.toByteArray()
        require(n <= limit - output.size())
        output.write(buffer, 0, n)
    }
}
