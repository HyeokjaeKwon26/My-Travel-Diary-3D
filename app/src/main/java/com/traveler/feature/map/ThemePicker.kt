package com.traveler.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalMapTheme = compositionLocalOf { JourneyTheme.ORIGINAL }
internal val LocalThemeChange = compositionLocalOf<(JourneyTheme) -> Unit> { {} }
internal val mapHud: Color @Composable get() = Color(LocalMapTheme.current.hud)
internal val mapEdge: Color @Composable get() = when (LocalMapTheme.current) {
    JourneyTheme.REALM -> Color(0xffe6b855)
    JourneyTheme.SCROLL -> Color(0xffd7a95c)
    JourneyTheme.PIXEL -> Color(0xfff3d48b)
    else -> Atlas.edge
}
internal val mapCorner: androidx.compose.ui.unit.Dp @Composable get() = when (LocalMapTheme.current) {
    JourneyTheme.PIXEL -> 3.dp
    JourneyTheme.SCROLL -> 10.dp
    else -> 20.dp
}

@Composable
internal fun ThemePicker(theme: JourneyTheme = LocalMapTheme.current, movie: Boolean = false,
                         onSelect: (JourneyTheme) -> Unit = LocalThemeChange.current) {
    var open by remember { mutableStateOf(false) }
    val target = if (movie) "영상 지도 테마" else "여정 지도 테마"
    Row(Modifier.fillMaxWidth().testTag(if (movie) "movie-theme" else "journey-theme")
        .clip(RoundedCornerShape(12.dp)).background(Atlas.well)
        .clickable { open = true }.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        ThemeSwatch(theme)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(target, fontSize = 11.sp, lineHeight = 15.sp, color = Atlas.secondary)
            Text(theme.label, fontSize = 14.sp, lineHeight = 19.sp, color = Atlas.deep, fontWeight = FontWeight.Bold)
        }
        Text("변경", color = Atlas.pine, fontSize = 13.sp)
    }
    if (open) ThemeSheet(theme, movie, { open = false }) { onSelect(it); open = false }
}

@Composable
internal fun ThemeSheet(theme: JourneyTheme, movie: Boolean, dismiss: () -> Unit, choose: (JourneyTheme) -> Unit) {
    AlertDialog(onDismissRequest = dismiss, containerColor = Atlas.card,
        title = { Text(if (movie) "영상 지도 테마" else "여정 지도 테마", color = Atlas.deep) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(if (movie) "저장할 영상에만 적용합니다." else "영상 제작 테마는 따로 선택할 수 있습니다.",
                    color = Atlas.secondary, fontSize = 13.sp)
                JourneyTheme.entries.forEach { style ->
                    val selected = theme == style
                    val shape = RoundedCornerShape(12.dp)
                    Row(Modifier.fillMaxWidth().testTag("style-" + style.id).clip(shape)
                        .background(if (selected) Atlas.tint else Atlas.paper)
                        .border(1.dp, if (selected) Atlas.pine else Atlas.rule, shape)
                        .selectable(selected, role = Role.RadioButton, onClick = { choose(style) }).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ThemeSwatch(style)
                        Column(Modifier.padding(start = 9.dp).weight(1f)) {
                            Text(style.label, color = Atlas.deep, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
                            Text(style.hint, color = Atlas.secondary, fontSize = 11.sp, lineHeight = 16.sp)
                        }
                        if (selected) Text("✓", color = Atlas.pine, fontWeight = FontWeight.Bold)
                    }
                }
                Text("위성 화면은 NASA의 2004년 7월 지구 합성 영상입니다. 도시를 확대해 도로를 보려면 ‘위성 + 도로’를 선택하세요.",
                    fontSize = 11.sp, lineHeight = 16.sp, color = Atlas.secondary)
                Text("다섯 가지 일러스트 테마는 여행 지역과 현지 계절을 반영합니다. 나무와 건물은 환경을 나타내는 삽화입니다. 기본 설정에서는 Wi-Fi로 지역 자료를 받습니다.",
                    fontSize = 11.sp, lineHeight = 16.sp, color = Atlas.secondary)
            }
        }, confirmButton = { TextButton(onClick = dismiss) { Text("닫기", color = Atlas.pine) } })
}

@Composable
private fun ThemeSwatch(style: JourneyTheme) {
    val context = LocalContext.current
    val art = remember(style) { if (style.styled) MapSymbols.get(context,style) else null }
    Canvas(Modifier.size(64.dp,48.dp).clip(RoundedCornerShape(7.dp)).background(Color(style.land))) {
        val c = drawContext.canvas.nativeCanvas
        val w = size.width
        val h = size.height
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.color = style.water
        c.drawCircle(w*.76f,-h*.46f,w*.73f,p)
        val road = android.graphics.Path().apply { moveTo(0f,h*.88f); cubicTo(w*.3f,h*.45f,w*.62f,h*1.2f,w,h*.44f) }
        p.style = android.graphics.Paint.Style.STROKE
        p.color = style.casing; p.strokeWidth = h*.13f; c.drawPath(road,p)
        p.color = style.route; p.strokeWidth = h*.073f; c.drawPath(road,p)
        art?.draw(c,1,w*.35f,h*.37f,w*.6f)
        art?.draw(c,3,w*.69f,h*.70f,w*.53f)
    }
}
