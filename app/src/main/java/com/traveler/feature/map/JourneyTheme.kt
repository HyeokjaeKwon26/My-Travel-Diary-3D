package com.traveler.feature.map

import android.content.Context
import com.traveler.R

/** Stable wire IDs are shared by preferences and the durable export queue. */
enum class JourneyTheme(
    val id: String, val label: String, val hint: String, val sheet: Int,
    val land: Int, val water: Int, val ink: Int, val route: Int, val casing: Int, val ahead: Int, val hud: Int
) {
    ORIGINAL("original", "기존 지도", "기본 지형과 도로", 0, 0xffefe8dc.toInt(), 0xffb9cad6.toInt(),
        0xff2b2638.toInt(), 0xffbb682c.toInt(), 0xffffeed4.toInt(), 0xff655b62.toInt(), 0xe3101a22.toInt()),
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

    val styled get() = this != ORIGINAL
    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

enum class ThemeTarget(val key: String) {
    PLAYBACK("journey"), EXPORT("movie");
    private fun prefs(context: Context) = context.getSharedPreferences("map_art", Context.MODE_PRIVATE)
    fun read(context: Context) = JourneyTheme.from(prefs(context).getString(key, null))
    fun save(context: Context, theme: JourneyTheme) = prefs(context).edit().putString(key, theme.id).apply()
}
