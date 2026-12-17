package com.traveler.feature.video.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.*

internal fun cacheCell(point: GeoPoint,z: Int): String {
    val n = 1 shl z
    val lat = Math.toRadians(point.latitude.coerceIn(-85.05112878,85.05112878))
    val x = floor((point.longitude + 180.0) / 360.0 * n).toInt()
    val y = floor((1 - asinh(tan(lat)) / PI) * n / 2).toInt()
    return "$z-${Math.floorMod(x,n)}-${y.coerceIn(0,n-1)}"
}
internal data class Coverage(val label:String,val matches:Int,val count:Int,val heights:Int)
private fun scan(c: Context, model: TravelMapRenderModel, styled:Boolean):List<Coverage> {
    val suffix = ".mvt"
    val names = File(c.cacheDir,"street_maps_v1").list().orEmpty().filter { it.endsWith(suffix) }.toHashSet()
    val heights = File(c.filesDir,"terrain_tiles_v2").list().orEmpty().toHashSet()
    names.addAll(com.traveler.feature.map.environment.RoutePack.folder(c).list().orEmpty().filter { it.endsWith(suffix) })
    fun row(label:String, samples:List<GeoPoint>):Coverage {
        val points=samples.distinct()
        val detail=points.count { point -> (9..17).any { cacheCell(point,it)+suffix in names } }
        return Coverage(label,detail,points.size,points.count { pt -> (7..13).any { cacheCell(pt,it)+".height" in heights } })
    }
    return model.segments.mapIndexed { index, segment ->
        val path = segment.simplifiedPoints
        val middle = (1..3).mapNotNull { n ->
            val t=n/4.0
            when {
                path.size > 4 -> path[((path.size-1)*t).roundToInt()]
                segment.rawPoints.size>4 -> segment.rawPoints[((segment.rawPoints.size-1)*t).roundToInt()].coordinate
                else -> {
                    val a=segment.startPoint
                    val b=segment.endPoint
                    val dx=((b.longitude-a.longitude+540)%360)-180
                    GeoPoint(a.latitude*(1-t)+b.latitude*t,((a.longitude+dx*t+540)%360)-180)
                }
            }
        }
        val km=String.format(java.util.Locale.ROOT,"%.1f km",segment.distanceMeters/1000)
        row("${index+1}구간  ·  $km",listOf(segment.startPoint)+middle+segment.endPoint)
    }.ifEmpty { model.visits.mapIndexed { i, stop -> row(stop.placeName ?: "방문지 ${i+1}", listOf(stop.location)) } }
}

@Composable internal fun MapCoverage(model:TravelMapRenderModel,styled:Boolean) {
    val c=LocalContext.current
    var expanded by remember {mutableStateOf(false)}
    var revision by remember {mutableIntStateOf(0)}
    val rows by produceState<List<Coverage>?>(null,model,styled,revision) {
        value = withContext(Dispatchers.IO) { scan(c,model,styled) }
    }
    val samples = rows.orEmpty().sumOf { it.count }
    com.traveler.feature.map.environment.ChartPanel(model)
    if (samples==0) return
    val covered = rows.orEmpty().sumOf { it.matches }
    OutlinedButton({ revision++; expanded=true },Modifier.fillMaxWidth()){
        Text("지도 준비 상태   ·   " + if (covered==0) "기본 지도" else "상세 자료 $covered/$samples")
    }
    if (expanded) AlertDialog(onDismissRequest={expanded=false}, title={Text("구간별 지도 준비 상태")},text={
        Column {
            Text("경로에서 구간당 최대 다섯 지점을 골라 기기에 저장된 " +
                "상세 벡터 지도" + "를 확인합니다. 화면 배율과 실제 이동 경로에 따라 달라질 수 있습니다.",style=MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.heightIn(max=328.dp)) {
                items(rows.orEmpty()) { row ->
                    HorizontalDivider(Modifier.padding(vertical=10.dp))
                    Text(row.label,style=MaterialTheme.typography.titleSmall)
                    Text(when (row.matches) {
                        0 -> "기본 지도"
                        row.count -> "상세 자료 있음"
                        else -> "일부 상세 자료 · ${row.matches}/${row.count}"
                    } + if(row.heights<0) "" else "  ·  지형 타일 ${row.heights}/${row.count}")
                }
            }
            Text("필요한 구간은 일기에서 인터넷 상세 지도를 켜고 먼저 살펴보세요. 영상 제작 중에는 새 지도 자료를 받지 않습니다.",Modifier.padding(top=12.dp),style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton({expanded=false}){Text("확인")}})
}
