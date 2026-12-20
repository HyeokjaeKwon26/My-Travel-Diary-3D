package com.traveler.feature.map.renderer

import org.junit.Test

class SurfaceWindowTest {
    @Test fun coverageAndWrapAreIndependentOfLongitudeBranch() {
        for(z in 0..16) for(offset in listOf(-1.001,-.001,.999,1.999)){
            val scale=256.0*(1 shl z)
            val view=SurfaceWindow.covering(offset,.30,scale,scale,1024,768)
            check(view.z in 0..6 && view.cols in 1..8 && view.rows in 1..8)
            check(view.x.toDouble()/view.n<=offset)
            check((view.x+view.cols).toDouble()/view.n>=offset+1024/scale)
            val twin=view.copy(x=view.x-view.n)
            for(row in 0 until view.rows) for(col in 0 until view.cols) {
                check(view.key(col,row) in 0..5460)
                check(view.key(col,row)==twin.key(col,row))
            }
        }
    }
    @Test fun reserveCoversBordersAndPolarLimits() {
        val v=SurfaceWindow.covering(0.0,-.04,16384.0,16384.0,1920,1080)
        check(v.y==0 && v.x < 0)
        check(v.contains(v.copy(x=v.x+1,cols=v.cols-1)))
        check(!v.contains(v.copy(x=v.x-1)))
    }
}
