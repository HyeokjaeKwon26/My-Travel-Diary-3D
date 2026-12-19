package com.traveler.core.media

import org.junit.Assert.*
import org.junit.Test

class PhotoTriageTest {
    @Test fun partialResultsCannotReplaceDetailedOnes() {
        val v=PhotoVisualFeatures(1,1f,1f,listOf(1f),labelsComputed=true,faceScreened=true)
        assertTrue(PhotoTriage.reusable(v,null,false))
        assertFalse(PhotoTriage.reusable(v,null,true))
        assertFalse(PhotoTriage.reusable(v,"asia",false))
        val full=v.copy(faceScreened=false,facesComputed=true)
        assertTrue(PhotoTriage.reusable(full,null,true))
        assertFalse(PhotoTriage.reusable(full.copy(labelsComputed=false),null,true))
        val bursts=BurstIndex()
        bursts.remember("a",full.copy(faceCount=1))
        assertTrue(bursts.sensitiveNeighbor(v.copy(hash=5L)))
        assertFalse(bursts.sensitiveNeighbor(v.copy(hash=-1L)))
    }
    @Test fun skipColdStartupForShortAlbums() {
        assertFalse(PhotoTriage.splitPass(36,2))
        assertTrue(PhotoTriage.splitPass(64,2))
        assertTrue(PhotoTriage.splitPass(36,8))
        assertFalse(PhotoTriage.splitPass(1,8))
    }
    @Test fun overlappingReaderReleasesUnclaimedFrames() = kotlinx.coroutines.runBlocking {
        val made = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val closed = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
        val failure = runCatching {
            kotlinx.coroutines.withTimeout(5000) {
                analyzeWindow((1..4).toList(), {
                    made.add(it)
                    if (it==2) ready.complete(Unit)
                    it
                }, { closed.add(it) }) { i, frame ->
                    assertEquals(i,frame)
                    ready.await()
                    error("interrupt")
                }
            }
        }
        assertEquals("interrupt",failure.exceptionOrNull()?.message)
        assertEquals(listOf(1,2),made.toList())
        assertEquals(made.toList(),closed.sorted())
    }

    @Test fun accelerationMustMatchAndActuallySaveTime() {
        assertTrue(PhotoTriage.worthAccelerating(100,75))
        assertFalse(PhotoTriage.worthAccelerating(100,90))
        assertFalse(PhotoTriage.worthAccelerating(0,10))
        val ref=floatArrayOf(.5f,.801f)
        assertTrue(PhotoTriage.equivalent(ref,ref.copyOf()))
        assertFalse(PhotoTriage.equivalent(ref,floatArrayOf(.5f,.799f)))
        assertFalse(PhotoTriage.equivalent(ref,floatArrayOf(.5f,.82f)))
        assertFalse(PhotoTriage.equivalent(ref,floatArrayOf(.5f,Float.NaN)))
        assertFalse(PhotoTriage.equivalent(floatArrayOf(.2f,.201f),floatArrayOf(.202f,.201f)))
    }
    @Test fun uncertainScenesAndKnownSightsAlwaysRunRecognition() {
        val meal=listOf("food","pizza")
        assertTrue(PhotoTriage.skipSight(meal,true,false){false})
        assertFalse(PhotoTriage.skipSight(meal,true,false){true})
        assertFalse(PhotoTriage.skipSight(meal+listOf("sky"),true,false){false})
        assertFalse(PhotoTriage.skipSight(meal,true,true){false})
        assertFalse(PhotoTriage.skipSight(meal,false,false){false})
        assertFalse(PhotoTriage.skipSight(emptyList(),true,false){false})
    }
    @Test fun protectFacesEvenWithoutAPersonLabel() {
        val scene=listOf("bridge","sky")
        assertFalse(PhotoTriage.needsPortrait(false,scene,0))
        assertTrue(PhotoTriage.needsPortrait(false,scene,1))
        assertTrue(PhotoTriage.needsPortrait(false,scene,null))
        assertTrue(PhotoTriage.needsPortrait(false,listOf("person"),0))
        assertTrue(PhotoTriage.needsPortrait(true,scene,0))
        assertTrue(PhotoTriage.needsPortrait(false,emptyList(),0))
    }
    @Test fun groupByTimeWithoutMergingDifferentInputs() {
        assertArrayEquals(booleanArrayOf(true,false,true,false,true),
            BurstIndex.candidates(listOf(6000L, null, 0L, 99000L, 12000L)))
        val b=BurstIndex()
        val p=PhotoVisualFeatures(0,1f,1f,emptyList(),labelsComputed=true,facesComputed=true)
        b.remember("pixels1",p)
        assertEquals(p,b.find("pixels1"))
        assertNull(b.find("pixels2"))
        b.remember("noLabels",p.copy(labelsComputed=false))
        assertNull(b.find("noLabels"))
        repeat(16){ b.remember("other$it",p) }
        assertNull(b.find("pixels1"))
    }

    @Test fun onlyEmptyFramesCanBypassPrecision() {
        assertTrue(PhotoTriage.emptyFrame(IntArray(4096), false))
        assertTrue(PhotoTriage.emptyFrame(IntArray(4096){ -1 }, false))
        assertFalse(PhotoTriage.emptyFrame(IntArray(4096), true))
        assertFalse(PhotoTriage.emptyFrame(IntArray(4096).also { it[202] = 0x170710 }, false))
        assertFalse(PhotoTriage.emptyFrame(intArrayOf(0xffffff, 0x0), false))
    }
}
