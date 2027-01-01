package com.traveler.feature.map

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.MutableStateFlow

// Published by the actual renderer. Cached tiles are still OpenStreetMap when the phone is offline.
internal class MapSources {
    val streets = MutableStateFlow(false)
    var status by mutableStateOf("")
    var measured by mutableStateOf<SourceFootprint?>(null)
    var controlsHidden by mutableStateOf(false)
    val footprint get() = measured?.let { if (controlsHidden) it.copy(controlsHidden = true) else it }
}
internal val LocalMapSources = staticCompositionLocalOf<MapSources?> { null }
private const val osm = "https://www.openstreetmap.org/copyright"

@Composable
internal fun MapSourceButton(sources: MapSources, modifier: Modifier, onOpen: () -> Unit, onClose: () -> Unit) {
    val visible by sources.streets.collectAsState()
    var show by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    fun close() { show = false; onClose() }
    // Measure inside the alignment padding. Include the full touch target and any
    // visible attribution, relative to the map, even when the diary itself scrolls.
    Row(modifier.onGloballyPositioned { row ->
        val map = row.parentLayoutCoordinates ?: return@onGloballyPositioned
        val start = map.localPositionOf(row, Offset.Zero)
        sources.measured = SourceFootprint(map.size.width, map.size.height,
            DiaryBox(start.x, start.y, start.x + row.size.width, start.y + row.size.height))
    }, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onOpen(); show = true },
            modifier = Modifier.size(48.dp).testTag("map-sources")) {
            Icon(Icons.Outlined.Info, "지도 정보", tint = Atlas.card,
                modifier = Modifier.size(34.dp).background(Atlas.hud, CircleShape)
                    .border(1.dp, Atlas.edge, CircleShape).padding(6.dp))
        }
        // Standard tile service policy requires visible attribution, including during playback.
        // Keep the credit and the play button in separate touch targets on small maps.
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 400
        val creditSize = if (narrow) (11f / scale.coerceAtLeast(1f)).sp else 11.sp
        if (visible) Text("© OpenStreetMap", fontSize = creditSize, lineHeight = 14.sp,
            color = Atlas.card, textDecoration = TextDecoration.Underline,
            modifier = Modifier.testTag("osm-visible").background(Atlas.hud, RoundedCornerShape(7.dp))
                .clickable { runCatching { uri.openUri(osm) } }.padding(horizontal = 6.dp, vertical = 5.dp))
    }
    if (show) AlertDialog(onDismissRequest = ::close, title = { Text("지도 정보") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("화면 위쪽이 북쪽입니다.", color = Atlas.pine)
                if (sources.status.isNotBlank()) Text(sources.status, color = Atlas.secondary)
                HorizontalDivider()
                Text("지표 색상과 위성 사진은 NASA Earth Observatory의 Blue Marble Next Generation(2004년 7월), 지형 음영은 NOAA ETOPO 2022를 사용합니다. 위성 화면은 광역용 합성 영상이며 촬영 시점과 여행일이 다를 수 있습니다.")
                TextButton({ uri.openUri("https://science.nasa.gov/earth/earth-observatory/blue-marble-next-generation/base-topography/") }) { Text("NASA 위성 자료 보기") }
                Text("기본 지도와 행정구역은 Natural Earth, 도시와 산 이름은 GeoNames(CC BY 4.0) 자료를 사용합니다. 지명 일부를 번역하고 위치와 표시 순서를 조정했습니다.")
                Text("상세 지도는 OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors 자료로 그립니다.")
                TextButton({ uri.openUri("https://openfreemap.org/") }, contentPadding = PaddingValues(0.dp)) {
                    Text("OpenFreeMap 지도 자료 ↗")
                }
                Text("상세 도로 지도는 © OpenStreetMap contributors의 자료를 사용합니다. 지도 데이터는 ODbL로 제공됩니다.")
                TextButton({ runCatching { uri.openUri(osm) } }, contentPadding = PaddingValues(0.dp)) {
                    Text("OpenStreetMap 저작권과 이용 조건 ↗")
                }
                TextButton({ uri.openUri("https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0") },
                    contentPadding=PaddingValues(0.dp)) { Text("해안선과 하천 · GSHHG 2.3.7 · LGPL v3+ ↗") }
                Text("지형과 자연환경", style = MaterialTheme.typography.titleSmall)
                Text("고도와 음영은 NOAA ETOPO 2022 및 Mapzen / USGS 자료를 사용합니다. 토지 피복은 MODIS MCD12Q1을 가공한 Rolf Simoes / OpenGeoHub 자료(CC BY-SA 4.0), 기후는 Beck 외(2023)의 자료(CC BY 4.0)를 사용합니다.")
                TextButton({ runCatching { uri.openUri("https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps") } },
                    contentPadding = PaddingValues(0.dp)) { Text("환경 지도 자료와 라이선스 ↗") }
            }
        }, confirmButton = { TextButton(::close) { Text("닫기") } })
}
