package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.environment.RoutePack
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.core.model.*
import org.junit.Test

class MapSevenTest {
    @Test fun boundedOfflineCoverage() {
        val route=List(12000) { GeoPoint(33.5,110.0+it*.001) }
        val leg=MovementSegment("a",0,900000L,route.first(),route.last(),simplifiedPoints=route,
            distanceMeters=720000.0,durationMillis=900000L,transport=TransportPrediction(TransportMode.CAR,.98f,"test"))
        val model=TravelMapRenderModel(emptyList(),listOf(leg))
        val plan=RoutePack.plan(model)
        val sharp = route.count { RoutePack.key(it,12) in plan }
        val missing = route.count { p -> listOf(9,10,12).none { RoutePack.key(p,it) in plan } }
        println("route detail=$sharp missing=$missing")
        check(sharp >= 3500 && missing == 0)
        val sparse = RoutePack.plan(model.copy(segments=listOf(leg.copy(simplifiedPoints=emptyList()))))
        check(route.all { RoutePack.key(it,10) in sparse })
        check(plan.size in 20..96 && plan.distinct()==plan && plan==RoutePack.plan(model))
        check(RoutePack.key(route.first(),12) in plan && RoutePack.key(route.last(),12) in plan)
        check(plan.any { it.z==10 && it.x==RoutePack.key(route[6000],10).x } || plan.count { it.z==10 }>12)
        check(RoutePack.plan(TravelMapRenderModel(emptyList(),emptyList())).isEmpty())
    }
    @Test fun dateLine() {
        val a = GeoPoint(1.0,179.96)
        val b = GeoPoint(1.0,-179.96)
        val segment = MovementSegment("cross",0,100,a,b,distanceMeters=9000.0,durationMillis=100,
            transport=TransportPrediction(TransportMode.CAR,1f,"test"))
        check(RoutePack.plan(TravelMapRenderModel(emptyList(),listOf(segment))).all {
            it.x<5 || it.x>=(1 shl it.z)-5
        })
        for(lon in listOf(-179.999,179.999)) {
            val plan=RoutePack.plan(TravelMapRenderModel(emptyList(),emptyList(),focusedLocation=GeoPoint(0.0,lon)))
            check(plan.all { it.x<4 || it.x>=(1 shl it.z)-4 })
            check(plan.any { it.x==0 } && plan.any { it.x==(1 shl it.z)-1 })
        }
    }
}
