package com.traveler.core.timeline

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.LocationPoint
import org.junit.Test

class RouteEvolutionPartitionTest {
    private fun point(x: Double)=GeoPoint(1.0,x*.001)
    @Test fun laterReturnWinsWhenDistancePenaltySaturates() {
        val origin = point(0.0)
        val turnaround = point(180.0)
        val end = point(-90.0)
        val track = listOf(origin, turnaround, origin, end)
        val (first, second) = RoutePartition.split(track, origin, .68)
        check(first == track.take(3) && second == track.drop(2))
        check(RoutePartition.split(track, origin, .01).second.contains(turnaround))
    }

    @Test fun stopBetweenObservationsNeverRewinds() {
        val track=listOf(0.0,11.0,18.4,29.5,35.0).map(::point)
        val stop=point(14.0)
        val (a,b)=RoutePartition.split(track,stop,.42)
        check(a.last()==stop && b.first()==stop && b[1]==track[2])
        check((a+b).zipWithNext().all { it.first.longitude<=it.second.longitude })
    }
    @Test fun trueReturnAndDatelineArePreserved() {
        val loop=listOf(0.0,10.0,20.0,10.0,0.0).map(::point)
        val (a,b)=RoutePartition.split(loop,point(15.0),.64)
        check(a.contains(point(20.0)) && b[1]==point(10.0))
        val d=listOf(179.5,179.8,-179.9,-179.6).map{GeoPoint(1.0,it)}
        check(RoutePartition.split(d,GeoPoint(1.0,179.95),.5).second[1]==d[2])
    }
    @Test fun boundaryRequiresEvidenceFromBothSides() {
        val prior=point(1.0)
        val next=point(2.5)
        val fixes=listOf(LocationPoint("a",0L,prior),LocationPoint("b",70000L,next))
        check(RoutePartition.boundary(prior,next,fixes,98000L)==next)
        check(RoutePartition.boundary(prior,next,fixes,120000L)==prior)
        check(RoutePartition.boundary(prior,next,fixes.takeLast(1),98000L)==prior)
    }
}
