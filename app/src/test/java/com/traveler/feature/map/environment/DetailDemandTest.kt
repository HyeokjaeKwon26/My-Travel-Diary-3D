package com.traveler.feature.map.environment

import com.traveler.feature.map.environment.GeoDetail.Key
import org.junit.Test

class DetailDemandTest {
    @Test fun forecastCannotDisplaceTheVisibleMapOrTheClosestUnderlay() {
        val current = (0 until 24).map { Key(14, it, 8) }
        val future = (0 until 24).map { Key(14, it + 400, 300) }
        val requested = DetailDemand.plan(current, future) { true }
        check(requested.size <= 48)
        check(requested.take(24) == current)
        check(requested.containsAll(current.map { it.parent() }))
        check(requested.contains(future.first()))
        check(requested.distinct() == requested)
    }

    @Test fun missingLevelsUseAncestorsAndThenChildrenOnlyOnDemand() {
        val a=Key(12,1,1)
        val b=Key(12,211,250)
        val c=Key(14,8221,555)
        val d=Key(14,14222,777)
        val parent=a.parent().parent().parent().parent()
        val child=b.copy(z=13,x=423,y=501)
        val available=setOf(parent,child,c,c.parent(),d.parent().parent())
        val requested=DetailDemand.plan(listOf(a,b,c),listOf(d),available::contains)
        check(requested.toSet()==available)
        check(requested.indexOf(child)<requested.indexOf(d.parent().parent()))
        check(DetailDemand.plan(listOf(a), emptyList()) { false }.isEmpty())
    }
}
