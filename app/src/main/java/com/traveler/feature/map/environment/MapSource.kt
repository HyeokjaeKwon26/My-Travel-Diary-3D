package com.traveler.feature.map.environment

import com.traveler.core.diagnostics.SessionMetrics
import com.traveler.core.diagnostics.Operation
import com.traveler.BuildConfig
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import org.json.JSONObject

/** Only accept the expected HTTPS origin and bounded decompressed responses. */
internal class MapSource(private val allowed:()->Boolean) {
    private val enabled get()=allowed()
    fun directoryUrl(): String {
        val root = "https://tiles.openfreemap.org/planet"
        val template = JSONObject(String(get(root,262144),Charsets.UTF_8)).getJSONArray("tiles").getString(0)
        val suffix = "/{z}/{x}/{y}.pbf"
        require(template.startsWith("$root/") && template.endsWith(suffix))
        val revision = template.removePrefix("$root/").removeSuffix(suffix)
        require(revision.matches(Regex("[A-Za-z0-9_-]{1,96}")))
        return template
    }

    fun get(url: String, max: Int): ByteArray = SessionMetrics.measure(
         if (url.endsWith("/planet")) Operation.MAP_DIRECTORY else Operation.MAP_TILE
     ) { fetch(url, max) }

     private fun fetch(url: String, max: Int): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            check(enabled)
            connection.instanceFollowRedirects=false
            connection.setRequestProperty("User-Agent","MyTravelDiary/${BuildConfig.VERSION_NAME} (+https://github.com/HyeokjaeKwon26/My-Travel-Diary)")
            connection.connectTimeout=4500
            connection.readTimeout=6500
            if (connection.responseCode == 204) return ByteArray(0)
            check(connection.responseCode == 200)
            val source = connection.inputStream.buffered()
            source.mark(2)
            val compressed = source.read()==31 && source.read()==139
            source.reset()
            return (if (compressed) GZIPInputStream(source) else source).use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(enabled && output.size()+n <= max)
                    output.write(buffer,0,n)
                }
                output.toByteArray()
            }
        } finally {connection.disconnect() }
    }

}
