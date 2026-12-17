package com.traveler.feature.map.environment

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.video.FilmLight
import java.net.URI
import java.nio.ByteBuffer
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ChartPlanningTest {
    private fun route(lon0:Double,lon1:Double,bridge:Boolean=false):Set<Int> {
        val segment=MovementSegment(if(bridge) "bridge_0" else "road",0,1000,GeoPoint(37.0,lon0),GeoPoint(37.0,lon1),
            distanceMeters=100.0,durationMillis=1000,transport=TransportPrediction(TransportMode.CAR,1f,"test"),
            geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)
        return ChartRoute.plan(TravelMapRenderModel(emptyList(),listOf(segment)))
    }
    @Test fun datelineTakesShortWayInBothDirections() {
        val ids=route(179.3,-178.9)
        assertEquals(ids,route(-178.9,179.3))
        assertEquals(setOf(15,0),ids.map { it%16 }.toSet())
    }
    @Test fun noSyntheticBridgeCorridor() {
        assertTrue(route(-117.0,-45.5).size>route(-117.0,-45.5,true).size)
        assertTrue(route(-117.0,-45.5).all { it in 0..255 })
    }
    @Test fun polarClampAndEmptyRoute() {
        assertTrue(ChartRoute.plan(TravelMapRenderModel(emptyList(),emptyList())).isEmpty())
        for(lat in listOf(90.0,-90.0)) assertTrue(ChartRoute.plan(
            TravelMapRenderModel(emptyList(),emptyList(),focusedLocation=GeoPoint(lat,180.0))).all { it in 0..255 })
    }
    @Test fun continuousDuskAndZoom() {
        var previous=0f
        var maximum=0f
        for(i in 0..1000) {
            val amount=FilmLight(i/1000f,0f).duskMix
            assertTrue(amount>=previous)
            maximum=max(maximum,amount-previous)
            previous=amount
        }
        assertTrue(maximum<.003f)
        assertEquals(1f,previous)
        for (i in 7..13) {
            val a=DetailZoom.at(4.0/2.0.pow(i-.0001),1024)
            val b=DetailZoom.at(4.0/2.0.pow(i+.0001),1024)
            assertEquals(a.level-1+a.mix,b.level-1+b.mix,.001f)
        }
    }
    @Test fun compressedAndExpandedChecksAreIndependent() {
        val raw=ByteBuffer.allocate(1032).putInt(0x4d544336).putInt(251).array()
        val sink=java.io.ByteArrayOutputStream()
        GZIPOutputStream(sink).use { it.write(raw) }
        val blob=sink.toByteArray()
        val spec=ChartSpec(251,blob.size,raw.size,ChartStore.digest(ByteBuffer.wrap(blob)),ChartStore.digest(ByteBuffer.wrap(raw)))
        assertArrayEquals(raw,ChartStore.validate(spec,blob))
        assertTrue(runCatching { ChartStore.validate(spec.copy(rawSha="0".repeat(64)),blob) }.isFailure)
        assertTrue(runCatching { ChartStore.validate(spec.copy(id=10),blob) }.isFailure)
        blob[17]=(blob[17].toInt() xor 1).toByte()
        assertTrue(runCatching { ChartStore.validate(spec,blob) }.isFailure)
        assertTrue(permittedReleaseUri(URI(spec.url)))
        assertFalse(permittedReleaseUri(URI(spec.url.replace("251","256"))))
        assertFalse(permittedReleaseUri(URI(spec.url+"?other=1")))
    }
}
