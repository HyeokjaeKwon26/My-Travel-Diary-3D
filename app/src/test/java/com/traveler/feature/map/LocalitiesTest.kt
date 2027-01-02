package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class LocalitiesTest {
    private val assets = File("src/main/assets")
    private val db = Localities(File(assets,"places/localities.bin").readBytes())

    @Test fun realPlaceNamesAndPeaksAreSeparateFromDiaryStops() {
        val view = db.Window()
        fun nearby(lat: Double,lon: Double) = view.around(GeoPoint(lat,lon),.16,.28)
        assertTrue(nearby(37.75,128.45).any { it.peak && it.text=="오대산" })
        assertTrue(nearby(35.75,139.65).any { !it.peak && it.text=="도쿄" })
        assertTrue(nearby(37.56,126.98).any { it.text.startsWith("서울") })
        assertTrue(nearby(48.8566,2.3522).any { it.text=="파리" || it.text=="Paris" })
        assertTrue(nearby(0.0,-150.0).isEmpty())
    }

    @Test fun datelineQueriesWrapAndNeverRepeatABucket() {
        val view = db.Window()
        val a = view.around(GeoPoint(-16.5,179.94),2.0,2.0).toList()
        val b = view.around(GeoPoint(-16.5,-179.95),2.0,2.0).toList()
        assertEquals(a,b)
        assertTrue(a.any { it.point.longitude < -175 })
        assertTrue(a.any { it.point.longitude > 175 })
        assertEquals(a.size,a.toSet().size)
        val world = view.around(GeoPoint(0.0,0.0),90.0,180.0)
        assertTrue(world.size in 50..720)
        assertEquals(world.size,world.toSet().size)
        assertTrue(world.zipWithNext().all { it.first.rank>=it.second.rank })
    }

    @Test fun reliefOffsetsAndCountryIdsMatchBundledData() {
        val file = File(assets,"environment/world.hshade")
        val b = ByteBuffer.wrap(file.inputStream().use { it.readNBytes(650*4) })
        assertEquals(0x52454c31,b.int)
        var total = b.capacity().toLong()
        repeat(649) { total+=b.int.also { size -> assertTrue(size>=0) } }
        assertEquals(file.length(),total)
        val regions=File(assets,"places/regions.bin").inputStream().use { ByteBuffer.wrap(it.readNBytes(6)) }
        assertEquals(regions.getShort(4).toInt(),File(assets,"places/countries.txt").readLines().size)
    }

    @Test fun movingPriorityPreservesRankBoundariesAndRepeatNames() {
        val p = GeoPoint(0.0,0.0)
        val ranks = listOf(255,165,165,164,110,110,109,0)
        val towns = ranks.mapIndexed { i, rank -> Localities.Place(p, "T${i%5}",rank,false) }
        for (mask in 0 until 32) {
            val previous = (0..4).filter { mask and (1 shl it) != 0 }.map { "T$it" }.toSet()
            val expected = towns.sortedWith(compareByDescending<Localities.Place> {
                when { it.rank>=165 -> 2; it.rank>=110 -> 1; else -> 0 }
            }.thenByDescending { it.text in previous })
            val result = mutableListOf<Localities.Place>()
            visitTowns(towns, previous) { result.add(it) }
            assertEquals(expected,result)
        }
    }

    @Test fun projectedLatitudeStaysExactWhenCrossingTheDateLine() {
        val pt = FloatArray(2)
        val expected = FloatArray(2)
        for (ref in listOf(-179.95,0.0,179.95)) {
            val view = com.traveler.feature.map.renderer.TravelViewportCalculator(
                720,1544,referenceLng=ref,viewportMinX=.94,viewportMinY=.58,spanX=.13,spanY=.28)
            for (lat in listOf(-90.0,-44.0,0.0,42.95,90.0)) for (lng in listOf(-179.98,23.24,179.98)) {
                view.toScreen(lat,lng,expected)
                val y=com.traveler.core.common.geo.WebMercator.project(lat,0.0).y
                val unwrapped=com.traveler.core.common.geo.WebMercator.unwrapLongitude(ref,lng)
                view.toScreenAtY(y,unwrapped,pt)
                assertArrayEquals(expected,pt,0f)
            }
        }
    }
}
