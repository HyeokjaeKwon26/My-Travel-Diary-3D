package com.traveler.feature.map.threed

import kotlin.math.*

/** Applies only to interactive maps. Export has its own frame clock and immutable local cache. */
enum class MapMotion(val label: String, val hint: String) {
    SMOOTH("부드러운 재생", "빠른 이동에서는 넓은 범위를 유지하고 지도 교체를 줄입니다."),
    BALANCED("균형", "재생 속도에 맞춰 지도의 선명도와 전환 속도를 조절합니다."),
    DETAIL("고화질", "확대할 때 더 자세한 도로 지도를 우선합니다."),
    OFFLINE("오프라인", "재생 중에는 내장 지도와 기기에 저장된 지도만 사용합니다.");

    fun scale(speed: Float) = when {
        this == DETAIL -> 1.0
        this == SMOOTH -> if (speed >= 2f) .44 else .66
        speed >= 2.75f -> .55
        speed >= 1.75f -> .78
        else -> 1.0
    }
    fun fadeMs(speed: Float) = when {
        speed >= 2f -> 285L
        this == SMOOTH -> 400L
        else -> 310L
    }
    fun leadSeconds(speed: Float) = (.82f * speed).coerceIn(.45f,2.6f)
    companion object {
        fun restore(value: String?) = entries.firstOrNull { it.name == value } ?: BALANCED
    }
}

internal fun mixProgress(elapsed: Long, duration: Long): Float {
    val t = (elapsed.toFloat()/duration.coerceAtLeast(1L)).coerceIn(0f,1f)
    return (t*t*t*(10f+t*(6f*t-15f))).coerceIn(0f,1f)
}

/** Stop the level from bouncing at a tile boundary. Never exceed the visible request cap. */
internal class StableZoom {
    private var level = -1
    private var candidate = -1
    private var since = 0L
    fun plan(f: MapFootprint, w: Int, h: Int, mode: MapMotion, speed: Float, now: Long): StreetTilePlan {
        val raw = StreetTilePlan.visible(f,w,h,scale=mode.scale(speed))
        // Pick a level that fits even at the next tile boundary, before applying hysteresis.
        val safe = if (raw.tiles.size <= 19) raw.zoom else StreetTilePlan.ceiling(f,24,raw.zoom)
        val target = if (safe == raw.zoom) raw else StreetTilePlan.visible(f,w,h,fixedZoom=safe)
        if (level < 0 || abs(level-target.zoom)>1) {
            candidate=-1
            level=target.zoom
            return target
        }
        if (target.zoom==level) {
            candidate=-1
            return target
        }
        if (candidate!=target.zoom) { candidate=target.zoom; since=now }
        val previous = StreetTilePlan.visible(f,w,h,fixedZoom=level)
        if (previous.zoom==level && (now-since < 180 || target.zoom>level && target.tiles.size>19)) return previous
        candidate=-1
        level=target.zoom
        return target
    }
}
