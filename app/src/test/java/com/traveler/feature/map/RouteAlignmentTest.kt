package com.traveler.feature.map

import com.traveler.core.model.TransportMode.*
import com.traveler.feature.map.environment.RouteAlignment
import com.traveler.feature.map.environment.RouteAlignment.Edge
import org.junit.Test

class RouteAlignmentTest {
    @Test fun straightFixesRequireUnambiguousCompatibleTrack() {
        val road=Edge("primary",0.0,.5,1.0,.5)
        val parallel=road.copy(y=.506,v=.506)
        fun match(vararg edges:Edge)=RouteAlignment.project(CAR,.5,.504,.05,0.0,.04,0.0,1000.0,edges.toList())
        check(match(road)==(.5 to .5))
        check(match(road,parallel)==null)
        check(match(road.copy(kind="rail"))==null)
        check(match(road.copy(y=.42,v=.42))==null)
        check(match(road.copy(u=.2))==null)
        check(RouteAlignment.project(CAR,.5,.504,.05,0.0,-.04,0.0,1000.0,listOf(road))==null)
        check(RouteAlignment.project(CAR,.5,.504,.5,0.0,.04,0.0,1000.0,listOf(road))==null)
    }
    @Test fun transportIsNeverInferredAcrossWater() {
        check(RouteAlignment.compatible(FERRY,"ferry") && !RouteAlignment.compatible(FERRY,"primary"))
        check(RouteAlignment.compatible(TRAIN,"rail") && !RouteAlignment.compatible(TRAIN,"minor"))
        check(RouteAlignment.compatible(WALK,"path") && !RouteAlignment.compatible(WALK,"motorway"))
        check(!RouteAlignment.compatible(AIRPLANE,"rail"))
    }
}
