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
}
