package com.traveler.feature.video

import java.util.BitSet
import kotlin.math.abs

/** Apply the limit before opening media or an encoder. Editor previews remain
 * available so that an overlong edit can be shortened without losing work. */
internal fun filmLengthWarning(seconds: Float): String? = when {
    !seconds.isFinite() || seconds <= 0f -> "영상 길이를 확인할 수 없습니다. 다른 구성을 선택해 주세요."
    seconds > 3600f -> "영상은 60분까지 저장할 수 있어요. 짧은 구성을 선택하거나 장면 편집에서 사진 수와 시간을 줄여 주세요."
    else -> null
}

/**
 * Presentation samples of the *closed* MP4. Decode order may differ from presentation
 * order. Counting packets alone cannot detect one repeated timestamp replacing a
 * missing frame, or a missing middle section of the soundtrack.
 */
internal class FilmSamples(private val fps:Int, expected:Int, private val audio:Boolean) {
    init { require(fps in 1..240 && expected in 1..fps*3601) }
    private val video=LongArray(expected)
    private val audioBins=BitSet()
    private var received=0
    private val durationUs=expected*1_000_000L/fps

    fun video(timeUs:Long) {
        check(received<video.size && timeUs in -100_000..durationUs+500_000) { "영상 프레임의 재생 시각이 잘못되었습니다." }
        video[received++]=timeUs
    }
    fun sound(timeUs:Long) {
        if (audio && timeUs in 0..durationUs) audioBins.set((timeUs/100_000L).toInt())
    }
    fun verify() {
        check(received==video.size) { "영상에 누락된 프레임이 있습니다." }
        video.sort()
        val origin=video[0]
        // A muxer may offset both tracks slightly to account for AAC encoder delay.
        check(abs(origin)<=100_000L) { "영상의 시작 시간이 어긋났습니다." }
        for(i in 1 until received) {
            val error=abs((video[i]-origin)*fps - i*1_000_000L)
            check(error < 500_000L && video[i]>video[i-1]) { "영상 프레임의 간격이 고르지 않습니다. ($i)" }
        }
        // AAC packets are about 23 ms long. Ignore start padding and the final
        // partial packet; the end timestamp is checked independently by the caller.
        if (audio) {
            val end=((durationUs-350_000L)/100_000L).toInt()
            check(audioBins.nextClearBit(1)>=end) { "배경음 또는 영상 음성에 빈 구간이 있습니다." }
        }
    }
}
