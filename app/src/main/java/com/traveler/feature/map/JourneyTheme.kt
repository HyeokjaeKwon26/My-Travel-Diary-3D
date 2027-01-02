package com.traveler.feature.map

import android.content.Context
import com.traveler.R

/** Stable wire IDs are shared by preferences and the durable export queue. */
enum class JourneyTheme(
    val id: String, val label: String, val hint: String, val sheet: Int,
    val land: Int, val water: Int, val ink: Int, val route: Int, val casing: Int, val ahead: Int, val hud: Int
) {
    ORIGINAL("original", "기본 지도", "가까이서는 거리와 건물, 멀리서는 지형", 0, 0xffecebdb.toInt(), 0xff91c4d8.toInt(),
        0xff2b2638.toInt(), 0xffbb682c.toInt(), 0xffffeed4.toInt(), 0xff655b62.toInt(), 0xe3101a22.toInt()),
    TERRAIN("terrain", "자연 지형", "산과 숲, 계곡의 높낮이를 따라갑니다", 0, 0xffbed599.toInt(), 0xff75b4cb.toInt(),
        0xff234435.toInt(), 0xffb84922.toInt(), 0xfffff1d5.toInt(), 0xff677064.toInt(), 0xe3102422.toInt()),
    SATELLITE("satellite", "위성 지도", "NASA 위성 합성 · 2004년 7월 · 광역용", 0, 0xff355637.toInt(), 0xff103957.toInt(),
        0xff202933.toInt(), 0xfff6ad50.toInt(), 0xff282520.toInt(), 0xffc7d5c7.toInt(), 0xee112933.toInt()),
    HYBRID("hybrid", "위성 + 도로", "위성 지도에 도로와 시가지를 겹쳐 봅니다", 0, 0xff526a4a.toInt(), 0xff204764.toInt(),
        0xff223630.toInt(), 0xffffac56.toInt(), 0xff202723.toInt(), 0xffd5d3c7.toInt(), 0xee112933.toInt()),
    CINEMA("cinema", "시네마", "부드러운 지형 음영과 따뜻한 색감", 0, 0xffe9d5ac.toInt(), 0xff6ca3ac.toInt(),
        0xff524839.toInt(), 0xffbb5c2a.toInt(), 0xffffeace.toInt(), 0xff756656.toInt(), 0xe3272925.toInt()),
    SCROLL("scroll", "삼국지 산수화", "한지와 먹선, 붉은 붓길", R.drawable.journey_scroll,
        0xfff1d6a7.toInt(), 0xff458788.toInt(), 0xff422919.toInt(), 0xffb53214.toInt(), 0xffffebba.toInt(), 0xff502d1d.toInt(), 0xea352216.toInt()),
    MINI("mini", "미니어처 어드벤처", "작은 모형과 햇살 가득한 길", R.drawable.journey_mini,
        0xfff3c486.toInt(), 0xff239c9a.toInt(), 0xff412a24.toInt(), 0xffed690e.toInt(), 0xfffff0cc.toInt(), 0xff075750.toInt(), 0xeb322922.toInt()),
    PIXEL("pixel", "픽셀 RPG", "16비트 마을과 노란 길", R.drawable.journey_pixel,
        0xffffc57b.toInt(), 0xff2489be.toInt(), 0xff292044.toInt(), 0xffffd544.toInt(), 0xff251c42.toInt(), 0xfffff1bd.toInt(), 0xfa211e42.toInt()),
    ATLAS("atlas", "국립공원 여행 지도", "수채화와 등고선, 남색 길", R.drawable.journey_atlas,
        0xffffe6bb.toInt(), 0xff349791.toInt(), 0xff183f38.toInt(), 0xffffb22a.toInt(), 0xff103658.toInt(), 0xff113959.toInt(), 0xee103e32.toInt()),
    REALM("realm", "문명 대륙", "육각 지형, 성채와 황금 가도", R.drawable.journey_mini,
        0xffb7c477.toInt(), 0xff147a88.toInt(), 0xff1e4036.toInt(), 0xffffc441.toInt(), 0xff422c27.toInt(), 0xfffff2c8.toInt(), 0xf11d3833.toInt());

    val styled get() = sheet != 0
    val imagery get() = this == SATELLITE || this == HYBRID
    val streets get() = this != SATELLITE && this != TERRAIN
    companion object {
        // Retain legacy IDs for old jobs. No picker or restored job should select imagery.
        val choices = entries.filterNot { it.imagery }
        fun from(id: String?) = choices.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

enum class ThemeTarget(val key: String) {
    PLAYBACK("journey"), EXPORT("movie");
    private fun prefs(context: Context) = context.getSharedPreferences("map_art", Context.MODE_PRIVATE)
    fun read(context: Context) = JourneyTheme.from(prefs(context).getString(key, null))
    fun save(context: Context, theme: JourneyTheme) = prefs(context).edit().putString(key, JourneyTheme.from(theme.id).id).apply()
}
