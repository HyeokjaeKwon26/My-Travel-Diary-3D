package com.traveler.feature.trip

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import org.junit.Assert.*
import org.junit.Test

class BookRouteTest {
    private fun visit(n:Int,name:String,lat:Double=32.23541+n) = Visit("original-$n", name,
        placeAddress="an address", location=GeoPoint(lat,127.42871),
        startTimestampEpochMs=n*1200L, endTimestampEpochMs=n*1200L+1000)

    @Test fun labelsCannotSupplyMarkupLinksPathsOrPrivateNames() {
        for (unsafe in listOf("집","123 Main St","회사","37.5603, 126.0696","../../gone",
            "file:///private","https://test.invalid/","javascript:alert()","a\\b","<script>","A\nB")) {
            assertFalse(unsafe,BookRoute.publishable(visit(1,unsafe)))
        }
        assertFalse(BookRoute.publishable(visit(1,"표시 이름").copy(placeId="work")))
        assertTrue(BookRoute.publishable(visit(1,"서울역")))
        val raw="</title><script src='https://host.invalid'>"
        val text=PhotoExhibition.htmlText(raw)
        assertFalse(text.contains("<"))
        assertFalse(text.contains(">"))
    }

    @Test fun selectedChaptersOnlyWithNoTrackOrPrivateNeighbours() {
        fun day(n:Int,vararg stops:Visit)=TripDay(n,"2026-01-0$n",items=stops.map { TripDayItem.VisitItem(it) })
        val t=Trip("id","trip","2026-01-01","2026-01-02",0.0,days=listOf(
            day(1,visit(0,"Home"),visit(1,"근처 카페",32.23542),visit(2,"시청"),visit(3,"공원")),
            day(2,visit(4,"Another stop"))))
        val selected=setOf("2026-01-01")
        val p=checkNotNull(BookRoute.plan(t,selected,true,true))
        assertEquals(listOf("시청","공원"),p.visits.map { it.placeName })
        assertTrue(p.visits.all { it.placeAddress==null && it.id.startsWith("stop-") })
        val edited=t.copy(routeEdits=RouteEdits(hidden=setOf("original-0"))).displayRoute()
        val after=checkNotNull(BookRoute.plan(edited,selected,true,true))
        assertEquals(p.visits,after.visits)
        assertEquals(1,p.segments.size)
        assertTrue(p.photos.isEmpty() && p.segments.single().rawPoints.isEmpty())
        assertNull(BookRoute.plan(t,selected,true,false))
        assertNull(BookRoute.plan(t,selected,false,true))
        assertNull(BookRoute.plan(t,setOf("2026-01-02"),true,true))
    }
}
