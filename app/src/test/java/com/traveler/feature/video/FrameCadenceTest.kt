package com.traveler.feature.video
import org.junit.Test
class FrameCadenceTest {
    @Test fun cadence() {
        for (hz in listOf(60,90,120)) {
            val clock = FrameCadence()
            val shown = (0 until hz*60).filter { clock.due(it*1_000_000_000L/hz,30) }
            check(shown.size==1800 && shown.zipWithNext().all { it.second-it.first==hz/30 })
            check(clock.due(95_000_000_000L,20))
            check(!clock.due(95_005_000_000L,20))
        }
    }
}
