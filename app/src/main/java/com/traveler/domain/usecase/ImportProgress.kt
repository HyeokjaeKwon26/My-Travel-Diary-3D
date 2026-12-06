package com.traveler.domain.usecase

/** Overall percentage is weighted completed work; it never advances on a timer. */
data class ImportProgress(val stage: String, val fraction: Float, val completed: Int? = null, val total: Int? = null)

class ImportProgressEstimator(private val startedMs: Long) {
    private var lastFraction = 0f
    private var lastAdvanceMs = startedMs
    fun remaining(progress: ImportProgress, nowMs: Long, korean: Boolean = false): String {
        if(progress.fraction > lastFraction) { lastAdvanceMs = nowMs; lastFraction = progress.fraction }
        if(progress.fraction >= 1f) return if (korean) "완료" else "Complete"
        if(nowMs-lastAdvanceMs > 15_000) return if (korean) "작업 중 · 남은 시간을 다시 계산하고 있습니다" else "Still processing · estimate updating"
        if(progress.fraction < .12f || nowMs-startedMs < 4000) return if (korean) "남은 시간 계산 중" else "Calculating remaining time…"
        val seconds = ((nowMs-startedMs)/1000.0 * (1-progress.fraction)/progress.fraction).coerceAtLeast(1.0)
        fun duration(s: Double): String = if (s < 60)
            s.toInt().coerceAtLeast(1).toString() + (if (korean) "초" else " sec")
        else kotlin.math.ceil(s/60).toInt().toString() + (if (korean) "분" else " min")
        if (korean) return "약 ${duration(seconds*.7)}~${duration(seconds*1.5)} 남음"
        return "About ${duration(seconds*.7)}–${duration(seconds*1.5)} remaining"
    }
}
