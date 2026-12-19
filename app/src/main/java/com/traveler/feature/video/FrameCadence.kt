package com.traveler.feature.video

/** Carry the fractional deadline forward. Never queue catch-up frames after a stall. */
internal class FrameCadence {
    private var next = 0L
    private var rate = 0
    fun due(now: Long, fps: Int): Boolean {
        val step = 1_000_000_000L / fps
        if (fps!=rate || now-next >= step || next==0L) {
            rate=fps
            next=now
        }
        if (now+500_000L < next) return false
        next+=step
        return true
    }
}
