package com.traveler.feature.map.threed

import kotlin.math.*
import org.junit.Test

class RibbonVisibilityTest {
    private val identity = FloatArray(16) { if (it%5==0) 1f else 0f }

    @Test fun continuousDrawRangeKeepsEdgesThatCrossIntoFrame() {
        val pts = List(8001) { Vec3((it-4000)*.05,0.0,0.0) }
        val range=RibbonVisibility(pts)
        range.update(identity,.01)
        check(range.startVertex in 1..(3980*6))
        check(range.startVertex+range.vertexCount >= 4020*6)
        check(range.vertexCount < 6*400)
        val edge=RibbonVisibility(listOf(Vec3(-2.0,1.01,0.0),Vec3(2.0,1.01,0.0)))
        edge.update(identity,.02);check(edge.vertexCount==6)
        edge.update(identity,.001);check(edge.vertexCount==0)
        val empty=RibbonVisibility(emptyList())
        empty.update(identity,.5);check(empty.vertexCount==0)
    }

    @Test fun randomizedPerspectiveNeverDropsVisibleTriangles() {
        val rng=kotlin.random.Random(899)
        repeat(90) {
            val pts = List(1500) { i -> Vec3(i/110.0-6.0,sin(i*.04),cos(i*.002)) }
            val tr = FloatArray(16) { rng.nextDouble(-1.1,1.1).toFloat() }
            val span=RibbonVisibility(pts)
            span.update(tr,.07)
            pts.forEachIndexed { i,p ->
                val v=p+Vec3(0.04,-.03,.01)
                fun clip(k:Int)=tr[k]*v.x+tr[k+4]*v.y+tr[k+8]*v.z+tr[k+12]
                if ((0..2).all { abs(clip(it))<=clip(3) }) {
                    if(i>0) check((i-1)*6>=span.startVertex)
                    if(i<pts.lastIndex) check(i*6<span.startVertex+span.vertexCount)
                }
            }
        }
    }
}
