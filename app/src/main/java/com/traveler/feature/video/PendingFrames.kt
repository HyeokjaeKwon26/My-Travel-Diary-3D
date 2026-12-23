package com.traveler.feature.video

import java.nio.ByteBuffer

/** Retain codec-owned slices only until the second format is announced. */
internal class PendingFrames(private val limit: Int = 32 * 1024 * 1024) {
    private class Frame(val audio: Boolean, val data: ByteArray, val time: Long, val flags: Int)
    private val frames = mutableListOf<Frame>()
    private var bytes = 0
    fun add(audio: Boolean, buffer: ByteBuffer, time: Long, flags: Int) {
        val size = buffer.remaining()
        check(size <= limit - bytes) { "인코더가 오디오와 영상 정보를 제때 보내지 않았습니다." }
        val copy = ByteArray(size)
        buffer.duplicate().get(copy)
        frames.add(Frame(audio, copy, time, flags))
        bytes += size
    }
    fun flush(write: (Boolean, ByteArray, Long, Int) -> Unit) {
        frames.forEach { write(it.audio, it.data, it.time, it.flags) }
        frames.clear()
        bytes = 0
    }
}
