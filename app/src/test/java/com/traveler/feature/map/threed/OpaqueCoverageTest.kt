package com.traveler.feature.map.threed

import java.nio.FloatBuffer
import org.junit.Test

class OpaqueCoverageTest {
    @Test fun requireAllEdgesAndOpticalAxis() {
        val m=FloatArray(16) { if (it%5==0) 1f else 0f }
        val grid=FloatBuffer.allocate(65*65*9)
        for (i in 0..64) for(j in 0..64) {
            grid.put((65*i+j)*9,(j-32)/24f)
            grid.put((65*i+j)*9+1,(i-32)/24f)
        }
        check(OpaqueCoverage.covers(grid,m))
        m[12]=4f
        check(!OpaqueCoverage.covers(grid,m))
        m[12]=0f
        grid.put(32*9+1,-1.01f)
        check(!OpaqueCoverage.covers(grid,m))
        check(!OpaqueCoverage.covers(FloatBuffer.allocate(0),m))
        m[3]=Float.NaN
        check(!OpaqueCoverage.covers(grid,m))
    }
}
