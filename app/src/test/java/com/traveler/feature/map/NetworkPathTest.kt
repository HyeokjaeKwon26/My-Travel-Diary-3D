package com.traveler.feature.map

import com.traveler.feature.map.environment.NetworkPath
import com.traveler.feature.map.environment.NetworkPath.Point
import com.traveler.feature.map.environment.NetworkPath.Link
import com.traveler.core.model.TransportMode.*
import org.junit.Test

class NetworkPathTest {
    private val a=Point(0.0,0.0)
    private val b=Point(45.0,18.0)
    private val c=Point(94.0,0.0)
    private val path=listOf(Link(a,b,"primary"),Link(b,c,"primary"))
    @Test fun followsOnlyConnectedVertices() {
        check(NetworkPath.connect(CAR,a,c,path)==listOf(a,b,c))
        check(NetworkPath.connect(CAR,a,c,path.reversed())==listOf(a,b,c))
        check(NetworkPath.connect(CAR,a,c,path.take(1))==null)
        check(NetworkPath.connect(CAR,a,c,listOf(path.first(),path.last().copy(grade="tunnel")))==null)
        check(NetworkPath.connect(CAR,a,c,path.map { it.copy(direction=-1) })==null)
        check(NetworkPath.connect(CAR,c,a,path.map { it.copy(direction=-1) })==listOf(c,b,a))
    }
    @Test fun equalForksParallelStreetsAndLongDetoursAbstain() {
        val mid=Point(45.0,-18.0)
        check(NetworkPath.connect(CAR,a,c,path+listOf(Link(a,mid,"primary"),Link(mid,c,"primary")))==null)
        check(NetworkPath.connect(CAR,a,c,listOf(Link(a,Point(0.0,200.0),"primary"),Link(Point(0.0,200.0),c,"primary")))==null)
        val parallel=listOf(Link(Point(0.0,3.0),Point(94.0,3.0),"primary"),Link(Point(0.0,-3.0),Point(94.0,-3.0),"primary"))
        check(NetworkPath.connect(CAR,a,c,parallel)==null)
    }
    @Test fun separatesModes() {
        for((mode,kind) in listOf(CAR to "secondary",BUS to "busway",TRAIN to "rail",
            SUBWAY to "transit",FERRY to "ferry",WALK to "path",BICYCLE to "track")) {
            check(NetworkPath.connect(mode,a,c,path.map{it.copy(kind=kind)})==listOf(a,b,c))
        }
        for(mode in listOf(AIRPLANE,UNKNOWN,FERRY,TRAIN,WALK))
            check(NetworkPath.connect(mode,a,c,path)==null)
    }
}
