package com.traveler.core.diagnostics

import java.util.concurrent.CancellationException

/** Only numeric durations and a closed vocabulary. Nothing leaves this process. */
internal enum class Operation(val caption: String) {
    MAP_DIRECTORY("지도 목록"), MAP_TILE("지도 상세 요청"), UPDATE("업데이트 정보"),
    INDEX("서재 준비"), SEARCH("서재 검색"), ANALYSIS("사진 분석"),
    VIDEO("영상 제작"), BACKUP("자동 백업"), TASK("기타 작업")
}
internal enum class Outcome { OK, ERROR, CANCELLED }
internal data class Timing(val op: Operation, val millis: Long, val outcome: Outcome)
internal data class MetricSummary(val op: Operation, val successes: Int, val errors: Int, val cancelled: Int,
                                  val median: Long?, val p95: Long?)

internal object SessionMetrics {
    private val samples = mutableMapOf<Operation, ArrayDeque<Timing>>()
    @Synchronized fun record(sample: Timing) {
        val ring = samples.getOrPut(sample.op) { ArrayDeque(128) }
        if (ring.size >= 128) ring.removeFirst()
        ring.addLast(sample)
    }
    @Synchronized fun clear() = samples.clear()
    fun snapshot(): List<MetricSummary> {
        val copy = synchronized(this) { samples.mapValues { it.value.toList() } }
        return copy.map { (op, values) ->
            val times = values.filter { it.outcome == Outcome.OK }.map { it.millis }.sorted()
            fun pct(p: Int) = times.getOrNull((times.size * p + 99) / 100 - 1)
            MetricSummary(op, times.size, values.count { it.outcome == Outcome.ERROR },
                values.count { it.outcome == Outcome.CANCELLED }, pct(50), pct(95))
        }.sortedBy { it.op.ordinal }
    }
    inline fun <T> measure(op: Operation, block: () -> T): T {
        val start = System.nanoTime()
        var outcome = Outcome.OK
        try { return block() }
        catch (e: CancellationException) { outcome = Outcome.CANCELLED; throw e }
        catch (e: Throwable) { outcome = Outcome.ERROR; throw e }
        finally { record(Timing(op, (System.nanoTime() - start) / 1_000_000, outcome)) }
    }
}
