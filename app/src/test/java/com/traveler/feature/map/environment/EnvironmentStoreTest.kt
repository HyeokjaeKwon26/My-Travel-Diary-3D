package com.traveler.feature.map.environment

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.GeometryProvenance
import com.traveler.core.model.MovementSegment
import com.traveler.core.model.TransportMode
import com.traveler.core.model.TransportPrediction
import com.traveler.core.model.Visit
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class EnvironmentStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = "t05_30"
    private val id = 5 * 36 + 30
    private val data = gzip(ByteArray(110 * 110) { 7 })

    private fun gzip(raw: ByteArray) = ByteArrayOutputStream().also { compressed ->
        GZIPOutputStream(compressed).use { it.write(raw) }
    }.toByteArray()

    private fun manifest(bytes: ByteArray = data, names: List<String> = listOf(key)): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val packs = names.joinToString(",") { """"$it":{"bytes":${bytes.size},"sha256":"$hash"}""" }
        return """{"schema":1,"version":"world-v1.0.0","pixelsPerDegree":11,"packs":{$packs}}"""
    }

    @Test fun packagedWorldAndReleaseIndexAreReadableOffline() {
        val assets = listOf("src/main/assets/environment", "app/src/main/assets/environment")
            .map(::File).first { it.isDirectory }
        val release = EnvironmentRelease.parse(File(assets, "manifest.json").readBytes())
        assertTrue(key in release.packs)
        val world = File(assets, "world.bin").inputStream().use { LandCover(CoverGrid.world(it)) }
        assertEquals(9, world.at(37.5547, 126.9707))
        assertEquals(0, world.count)
    }

    @Test fun northUpGridWrapsAndFallsBackAtUnknownCells() {
        val coarse = ByteArray(3600 * 1800) { 1 }
        coarse[0] = 3
        coarse[coarse.lastIndex] = 4
        val detail = ByteArray(110 * 110)
        detail[0] = 5
        detail[1] = 6
        detail[110] = 7
        detail[detail.lastIndex] = 14
        val base = LandCover(CoverGrid.world(gzip(coarse).inputStream()))
        val tiles = mutableMapOf(id to CoverGrid.tile(gzip(detail).inputStream(), 11))
        val snapshot = base.withTiles(tiles)
        tiles.clear()
        assertEquals(1, snapshot.count)
        assertEquals(0, base.count)
        assertEquals(5, snapshot.at(40.0, 120.0))
        assertEquals(6, snapshot.at(40.0, 120.1))
        assertEquals(7, snapshot.at(39.9, 120.0))
        assertEquals(14, snapshot.at(30.001, 129.999))
        assertEquals(1, snapshot.at(35.0, 125.0))
        assertEquals(1, snapshot.at(30.0, 130.0))
        assertEquals(3, snapshot.at(90.0, 180.0))
        assertEquals(3, snapshot.at(90.0, -540.0))
        assertEquals(4, snapshot.at(-90.0, 179.999))
        assertEquals(0, snapshot.at(Double.NaN, 0.0))
        assertEquals(0, snapshot.at(45.0, Double.POSITIVE_INFINITY))
    }

    @Test fun crossingPlanUsesShortestLongitudeAndSkipsFlightsAndGaps() {
        fun segment(a: Double, b: Double, mode: TransportMode) = MovementSegment(
            "s", 0, 1, GeoPoint(35.0, a), GeoPoint(35.0, b),
            distanceMeters = 10.0, durationMillis = 1, transport = TransportPrediction(mode, 1f, "")
        )
        val route = listOf(
            segment(179.5, -179.5, TransportMode.FERRY),
            segment(-120.0, 75.0, TransportMode.CAR).copy(userOverrideMode = TransportMode.AIRPLANE),
            segment(45.0, 100.0, TransportMode.CAR).copy(id = "bridge_1",
                geometryProvenance = GeometryProvenance.CONTINUITY_ESTIMATE),
            segment(111.0, 132.0, TransportMode.TRAIN)
        )
        val model = TravelMapRenderModel(listOf(Visit("visit", location = GeoPoint(35.0, 126.0),
            startTimestampEpochMs = 1, endTimestampEpochMs = 2)), route)
        assertEquals(listOf(key, "t05_35", "t05_00", "t05_29", "t05_31"), planEnvironment(model).map(::tileName))
        val many = List(36) { i -> model.visits.first().copy(location = GeoPoint(5.0, -179.0 + i * 10)) }
        assertEquals(MAX_TILES, planEnvironment(model.copy(visits = many)).size)
    }

    @Test fun rejectsUnsupportedSchemaTraversalInvalidScaleAndImpossibleCells() {
        val valid = manifest()
        for ((from, to) in listOf(
            "schema\":1" to "schema\":2", "world-v1.0.0" to "../escape", key to "t18_00",
            key to "t17_36", "Degree\":11" to "Degree\":241", "sha256\":\"" to "sha256\":\"x",
            "bytes\":${data.size}" to "bytes\":100000000"
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                EnvironmentRelease.parse(valid.replace(from, to).toByteArray())
            }
        }
        for (raw in listOf(ByteArray(12101), ByteArray(12099), ByteArray(12100) { 15 })) {
            val invalid = gzip(raw)
            val spec = EnvironmentRelease.parse(manifest(invalid).toByteArray()).packs.getValue(key)
            assertThrows(Exception::class.java) { spec.decode(invalid, 11) }
        }
        val spec = EnvironmentRelease.parse(valid.toByteArray()).packs.getValue(key)
        assertThrows(IllegalArgumentException::class.java) { spec.decode(data.reversedArray(), 11) }
        assertThrows(IllegalArgumentException::class.java) { spec.decode(data.copyOf(data.size - 1), 11) }
    }

    @Test fun unsafeRedirectNeverOpensSecondConnection() {
        val release = EnvironmentRelease.parse(manifest().toByteArray())
        val url = release.url(key)
        assertTrue(permittedReleaseUri(URI(url)))
        assertTrue(permittedReleaseUri(URI("https://release-assets.githubusercontent.com/path?sig=123")))
        for (bad in listOf(url.replace("https:", "http:"), url.replace("github.com", "github.com.evil"),
            url.replace("github.com", "github.com:8443"), url.replace("github.com", "user@github.com"),
            url.replace("My-Travel-Diary-Maps", "Other"), url.replace(key, "..%2f$key"))) {
            assertFalse(permittedReleaseUri(URI(bad)))
        }
        var opened = 0
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                fetchEnvironment(MANIFEST_URL, 100, { true }) { uri ->
                    opened++
                    object : HttpURLConnection(uri.toURL()) {
                        override fun connect() = Unit
                        override fun disconnect() = Unit
                        override fun usingProxy() = false
                        override fun getResponseCode() = 302
                        override fun getHeaderField(name: String?) = "https://attacker.invalid/x"
                    }
                }
            }
        }
        assertEquals(1, opened)
        assertThrows(IllegalArgumentException::class.java) { data.inputStream().bounded(data.size - 1) }
    }

    @Test fun interruptedUpdatePreservesOfflineSnapshotAndRejectsCorruption() = runBlocking {
        val directory = tmp.newFolder()
        val cache = EnvironmentCache(directory)
        val progress = mutableListOf<Pair<Int, Int>>()
        val snapshot = cache.load(listOf(id), { url, _ ->
            if (url == MANIFEST_URL) manifest().toByteArray() else data
        }, { error("unneeded") }) { done, total -> progress.add(done to total) }
        assertEquals(listOf(0 to 1, 1 to 1), progress)
        assertEquals(7, snapshot.getValue(id).at(2.0, 2.0))
        assertTrue(cache.bytes() > 0)
        val next = gzip(ByteArray(12100) { 10 })
        File(directory, "manifest.json").setLastModified(1L)
        val previous = cache.load(listOf(id), { url, _ ->
            if (url == MANIFEST_URL) manifest(next).toByteArray() else next.reversedArray()
        }, { error("unneeded") }) { _, _ -> }
        assertEquals(7, previous.getValue(id).at(2.0, 2.0))
        suspend fun offline() = EnvironmentCache(directory).load(listOf(id), null,
            { throw AssertionError("offline should not require a manifest") }) { _, _ -> }
        assertEquals(7, offline().getValue(id).at(2.0, 2.0))
        File(directory, "$key.tile").appendBytes(byteArrayOf(0))
        assertTrue(offline().isEmpty())
        cache.clear()
        assertEquals(0L, cache.bytes())
        assertEquals(7, snapshot.getValue(id).at(2.0, 2.0))
    }

    @Test fun embeddedIndexAndLruWorkWhenLatestReleaseIsUnavailable() = runBlocking {
        val directory = tmp.newFolder()
        val cache = EnvironmentCache(directory, data.size * 2L + 180)
        val index = EnvironmentRelease.parse(manifest(names = (id..id + 2).map(::tileName)).toByteArray())
        suspend fun load(vararg ids: Int) = cache.load(ids.toList(), { url, _ ->
            if (url == MANIFEST_URL) error("no latest release")
            data
        }, { index }) { _, _ -> }
        load(id, id + 1)
        val stale = File(directory, "${tileName(id + 1)}.tile")
        stale.setLastModified(1L)
        load(id, id + 2)
        assertFalse(stale.exists())
        assertTrue(File(directory, "$key.tile").isFile)
        assertTrue(cache.bytes() <= data.size * 2L + 180)
    }

    @Test fun cancellationIsNeverConvertedIntoOfflineSuccess() {
        val cache = EnvironmentCache(tmp.newFolder())
        assertThrows(CancellationException::class.java) {
            runBlocking {
                cache.load(listOf(id), { _, _ -> throw CancellationException() },
                    { error("unneeded") }) { _, _ -> }
            }
        }
    }
}
