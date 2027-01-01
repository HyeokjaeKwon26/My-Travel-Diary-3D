package com.traveler.core.timeline

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import org.junit.Test

class MotionGuardTest {
    private fun point(t:Long,x:Double)=LocationPoint("p$t",t*1000,GeoPoint(0.0,x),LocationSource.TIMELINE_JSON)
    private val a=point(0,0.0)
    private val b=point(3,.004)
    private val c=point(6,.0001)
    @Test fun rejectsIsolatedImpossibleReversalOnly() {
        val fixes=listOf(a,b,c)
        for(mode in listOf(TransportMode.WALK,TransportMode.FERRY,TransportMode.CAR))
            check(MotionGuard.filter(fixes,mode)==listOf(a,c))
        check(MotionGuard.filter(fixes,TransportMode.TRAIN)==listOf(a,c))
        for(points in listOf(listOf(a,point(500,.004),point(1000,0.0)),
            listOf(a,b,c,point(9,.004)),listOf(a,b.copy(source=LocationSource.MANUAL_USER),c),
            listOf(a,b.copy(timestampEpochMs=0),c),listOf(a,point(3,.004),point(6,.008))))
            check(MotionGuard.filter(points,TransportMode.WALK)==points)
        check(MotionGuard.filter(fixes,TransportMode.AIRPLANE)==fixes)
    }
    @Test fun travelSpeedAndAccuracyMatter() {
        val points=listOf(a,point(3,.002),c)
        check(MotionGuard.filter(points,TransportMode.CAR)==points)
        check(MotionGuard.filter(points,TransportMode.WALK)==listOf(a,c))
        val noisy=listOf(a,point(3,.002).copy(coordinate=GeoPoint(0.0,.002,accuracyMeters=250f)),c)
        check(MotionGuard.filter(noisy,TransportMode.WALK)==noisy)
    }
}
