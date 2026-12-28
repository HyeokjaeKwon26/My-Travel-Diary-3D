package com.traveler.feature.map.threed

import com.traveler.core.terrain.TerrainPack
import com.traveler.core.terrain.TerrainSpatialIndex
import com.traveler.core.terrain.TerrainSeams
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class TerrainGeometryTest {
    private fun grid(west:Double, north:Double, size:Int=9, z:(Int,Int)->Double?={ _,_->1500.0 }) =
        TerrainPack(name="Fixture",attribution="Test",verticalDatum="test",
            west=west,east=west+.125,north=north,south=north-.125,rows=size,columns=size,
            heights=List(size*size) { z(it/size,it%size) }).validate()

    @Test fun adjacentGridsKeepAllCellsAndAgreeOnPositionLightAndUV() {
        val packs=TerrainSeams.stitch(List(24) { i ->
            grid(20.0+(i%6)*.125,45.0-(i/6)*.125) { r,c ->
                1700+200*sin(((i%6)*8+c)*.2)+50*cos(((i/6)*8+r)*.3)
            }
        })
        val lookup=TerrainSpatialIndex(packs)
        val clip=FloatArray(16) { if(it%5==0) 1f else 0f }
        assertEquals(24,packs.count { TerrainBounds(it).visible(clip) })
        val hidden=clip.copyOf().apply { this[12]=4f }
        assertFalse(packs.any { TerrainBounds(it).visible(hidden) })
        for(film in listOf(true,false)) {
            val tiles=packs.map { TerrainGeometry(it,film,lookup::elevation) }
            fun same(i:Int,a:Int,j:Int,b:Int) {
                for(c in 0..5) assertEquals("tiles $i/$j attribute $c",tiles[i].vertices[6*a+c],
                    tiles[j].vertices[6*b+c],.00001f)
            }
            for((i,tile) in tiles.withIndex()) {
                assertEquals(8*8*6,tile.indexCount)
                if(i%6 in 1..4 && i/6 in 1..2) assertEquals(0,tile.rimCount)
                for(k in 0..8) {
                    if(i%6<5) same(i,9*k+8,i+1,9*k)
                    if(i/6<3) same(i,72+k,i+6,k)
                }
            }
        }
    }

    @Test fun missingSamplesNeverCreateGeometryAndTheRimStartsAtTheMeasuredEdge() {
        val p=grid(12.0,35.0) { r,c -> if(r==4 && c==4) null else 1200.0+c*10 }
        val tile=TerrainGeometry(p,false) { null }
        assertEquals((8*8-4)*6,tile.indexCount)
        assertTrue(tile.indices.take(tile.indexCount).none { it.toInt()==40 })
        assertArrayEquals(tile.vertices.copyOfRange(0,6),tile.rim.copyOfRange(0,6),0f)
        assertEquals(1f,tile.rim[6*8+3],0f)
        // Four exposed sides, plus one eight-segment quarter-circle at each corner.
        assertEquals((4*8+4*8)*8*6,tile.rimCount)
        assertTrue((0 until tile.rimSize).all { tile.rim[it*6+3]==1f })
        assertTrue(tile.rimIndices.take(tile.rimCount).all { (it.toInt() and 65535)<tile.rimSize })
    }

    @Test fun largestIndexAndDateLineHaveNoWrapOrFalseExposedSide() {
        val p=grid(179.875,10.0,256)
        val q=grid(-180.0,10.0,256)
        val index=TerrainSpatialIndex(listOf(p,q))
        val tile=TerrainGeometry(p,false,index::elevation)
        assertEquals(65536,tile.gridSize)
        assertEquals(65535,tile.indices[tile.indexCount-1].toInt() and 65535)
        assertTrue(tile.rimCount<4*255*8*6)
        assertTrue(tile.vertices.all(Float::isFinite))
    }
}
