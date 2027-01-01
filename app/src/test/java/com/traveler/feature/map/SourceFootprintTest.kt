package com.traveler.feature.map

import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.TransportMode
import com.traveler.core.model.Visit
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelPlaybackState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceFootprintTest {
    private val info = SourceFootprint(680, 620, DiaryBox(11f, 360f, 95f, 444f))

    @Test fun usesBothAxesAndNeverReservesControlsInVideo() {
        assertSame(info.row, info.project(680, 620, false))
        assertEquals(DiaryBox(5.5f, 270f, 47.5f, 333f), info.project(340, 465, false))
        assertNull(info.project(680, 620, true))
        assertNull(info.copy(width = 0).project(680, 620, false))
        assertNull(info.project(0, 620, false))
    }

    @Test fun longCreditStaysLocalAndBlockedCandidatesAreRejected() {
        val credit = DiaryBox(6f, 200f, 182f, 248f)
        var result: DiaryBox? = null
        assertTrue(credit.nearbyCaption(16f, 202f, 110f, 23f, 360f, 1f) { l,t,r,b ->
            result = DiaryBox(l,t,r,b)
            !credit.intersects(l,t,r,b)
        })
        assertEquals(DiaryBox(16f,171f,126f,194f), result)
        assertFalse(credit.nearbyCaption(16f, 202f, 110f, 23f, 360f, 1f) { _,_,_,_ -> false })
        val rtl = DiaryBox(306f, 200f, 354f, 248f)
        assertTrue(rtl.nearbyCaption(240f, 212f, 110f, 23f, 360f, 1f) { _,_,r,_ -> r == 300f })
    }

    @Test fun carLeavesASmallOpeningBesideTheButton() {
        val button = DiaryBox(6f, 203f, 54f, 251f)
        val car = DiaryBox(104f, 149f, 172f, 211f)
        var used: DiaryBox? = null
        assertTrue(button.nearbyCaption(15f, 206f, 94f, 23f, 360f, 1f) { l,t,r,b ->
            used = DiaryBox(l,t,r,b)
            b <= 240f && !button.intersects(l,t,r,b) && !car.intersects(l,t,r,b)
        })
        assertEquals(DiaryBox(60f,214f,154f,237f), used)
    }

    @Test fun movingTheButtonCannotPromoteAClippedStopOverLocalNames() {
        val point = GeoPoint(42.35, -71.08)
        val visit = Visit("back-bay", "Boston Back Bay", location=point,
            startTimestampEpochMs=1L, endTimestampEpochMs=2L)
        val model = TravelMapRenderModel(listOf(visit), emptyList())
        val state = TravelPlaybackState(.12f, 1L, GeoPoint(42.36,-71.07), TransportMode.CAR, 0f,
            cameraCenter=point, cameraSpanLat=.1, cameraSpanLng=.1)
        val type = MapLettering(ApplicationProvider.getApplicationContext(), JourneyTheme.ORIGINAL)
        val control = info.copy(row=DiaryBox(11f,433f,95f,517f))
        for (source in listOf(null,control,null)) {
            type.sourceFootprint = source
            type.layout(680,620,model,state,point,.05,.05,false,false,{ p,xy ->
                xy[0]=60f
                xy[1]=574f
                p === point
            }, { _,_ -> fail("A stop behind the controls became visible") })
            assertTrue(type.visibleNames.isEmpty())
        }
    }

    @Test fun twoAirportAreaFlagsShareANarrowGapWithoutCoveringTheControl() {
        val toronto = GeoPoint(43.68, -79.63)
        val niagara = GeoPoint(43.08, -79.07)
        val model = TravelMapRenderModel(listOf(toronto,niagara).mapIndexed { i,p ->
            Visit("v$i", if (i==0) "Toronto Pearson Airport" else "Niagara Falls", location=p,
                startTimestampEpochMs=1L, endTimestampEpochMs=2L)
        }, emptyList())
        val state = TravelPlaybackState(.43f, 1L, GeoPoint(43.1, -78.0), TransportMode.AIRPLANE, 0f,
            cameraCenter=niagara, cameraSpanLat=3.0, cameraSpanLng=3.0)
        val type = MapLettering(ApplicationProvider.getApplicationContext(), JourneyTheme.ORIGINAL)
        val obstacles = mutableListOf<RectF>()
        type.sourceFootprint = info
        type.layout(680,620,model,state,niagara,1.5,1.5,false,false,{ p,xy ->
            when {
                p===toronto -> { xy[0]=267f; xy[1]=375f; true }
                p===niagara -> { xy[0]=280f; xy[1]=390f; true }
                p===state.currentPosition -> { xy[0]=336f; xy[1]=375f; true }
                else -> false
            }
        }, { _,box -> obstacles.add(RectF(box)) })
        assertEquals(setOf("Toronto Pearson Airport","Niagara Falls"),type.visibleNames)
        assertEquals(2,obstacles.size)
        assertFalse(RectF.intersects(obstacles[0],obstacles[1]))
        for (box in obstacles) assertFalse(info.row.intersects(box.left,box.top,box.right,box.bottom))
    }

    @Test fun pausedDestinationRemainsVisibleWhenControlsMoveAcrossIt() {
        val point = GeoPoint(43.08, -79.07)
        val visit = Visit("niagara", "Niagara Falls", location = point,
            startTimestampEpochMs = 1, endTimestampEpochMs = 2)
        val model = TravelMapRenderModel(listOf(visit), emptyList())
        val state = TravelPlaybackState(.44f, 1L, GeoPoint(43.15, -79.02), TransportMode.AIRPLANE, 0f,
            cameraCenter = point, cameraSpanLat = .1, cameraSpanLng = .1)
        for (theme in JourneyTheme.entries) {
            val type = MapLettering(ApplicationProvider.getApplicationContext(), theme)
            for (w in listOf(680, 510, 340)) {
                val h = w * 620 / 680
                fun draw(controls: SourceFootprint?, film: Boolean = false): RectF {
                    type.sourceFootprint = controls
                    val drawn = mutableListOf<RectF>()
                    type.layout(w,h,model,state,point,.05,.05,film,theme.styled,{ p,xy ->
                        xy[0] = 64f * w / 680
                        xy[1] = 480f * h / 620
                        p === point
                    }, { _, box -> drawn.add(RectF(box)) })
                    assertEquals(setOf("Niagara Falls"), type.visibleNames)
                    return drawn.single()
                }
                val base = draw(null)
                val blocked = checkNotNull(info.project(w,h,false))
                fun overlaps(r: RectF) = blocked.intersects(r.left,r.top,r.right,r.bottom)
                assertTrue(overlaps(base))
                val moved = draw(info)
                assertFalse(overlaps(moved))
                assertEquals(base.width(), moved.width(), .001f)
                assertEquals(moved, draw(info))
                assertEquals(base, draw(info.copy(row = DiaryBox(11f,525f,95f,609f))))
                assertFalse(overlaps(draw(info)))
                assertEquals(base, draw(info, film = true))
                assertEquals(base, draw(null))
            }
        }
    }
}
