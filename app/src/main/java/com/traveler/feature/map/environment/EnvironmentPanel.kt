package com.traveler.feature.map.environment

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.*
import java.util.Locale
import kotlinx.coroutines.flow.first

internal object EnvironmentPolicy {
    private val prefsName = "environment_320"
    private fun prefs(c: Context) = c.getSharedPreferences(prefsName,0)
    fun mode(c: Context) = prefs(c).getInt("mode",1).coerceIn(0,2)
    fun select(c: Context, choice: Int) = prefs(c).edit().putInt("mode",choice).apply()
    fun offline(c: Context) = c.getSharedPreferences("scene_preferences",0).getString("motion",null)=="OFFLINE"
    fun permits(context: Context): Boolean {
        if (offline(context)) return false
        val mode = mode(context)
        if (mode==0) return false
        val network = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = network.getNetworkCapabilities(network.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
            (mode==2 || (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)))
    }
}

/** Freeze all data before the encoder starts. An interrupted or unavailable download
 * must leave a reproducible, offline-capable render and must never stall the encoder. */
internal suspend fun exportEnvironment(context: Context, model: TravelMapRenderModel,
    progress: (Float)->Unit): TripEnvironment = withContext(Dispatchers.IO) {
    val climate = Climate.load(context)
    val detail = if (!EnvironmentPolicy.permits(context)) null else withTimeoutOrNull(35_000L) {
        EnvironmentStore.load(context,model,true,{ EnvironmentPolicy.permits(context) }) { done,total ->
            if (total>0) progress(done.toFloat()/total)
        }
    }
    TripEnvironment(detail ?: EnvironmentStore.load(context,model,false), climate, model)
}

internal class EnvironmentSession {
    var current by mutableStateOf<TripEnvironment?>(null)
    var revision by mutableIntStateOf(0)
    var status by mutableStateOf("환경 지도 준비 중")
    var bytes by mutableLongStateOf(0L)
}

@Composable
internal fun rememberEnvironment(model: TravelMapRenderModel, enabled: Boolean, offline: Boolean,
                                playing: Boolean): EnvironmentSession {
    val context = LocalContext.current.applicationContext
    val session = remember(model,enabled) { EnvironmentSession() }
    val running by rememberUpdatedState(playing)
    LaunchedEffect(session,offline,session.revision) {
        if (!enabled) {
            session.status="기본 지도에서는 환경 효과를 사용하지 않습니다."
            session.bytes = withContext(Dispatchers.IO) { EnvironmentStore.bytes(context) }
            return@LaunchedEffect
        }
        val climate = withContext(Dispatchers.IO) {
            com.traveler.feature.map.Localities.load(context)
            ReliefLight.get(context).Sampler().material()
            Climate.load(context)
        }
        val local = EnvironmentStore.load(context,model,false)
        session.current = TripEnvironment(local,climate,model)
        val online = !offline && EnvironmentPolicy.permits(context)
        val snapshot = if (online) {
            session.status="상세 환경 지도 확인 중"
            EnvironmentStore.load(context,model,true,{ EnvironmentPolicy.permits(context) }) { done,total ->
                session.status="경로 주변 확인 중  $done / $total"
            }
        } else local
        session.bytes = withContext(Dispatchers.IO) { EnvironmentStore.bytes(context) }
        session.status = if (snapshot.count==0) "전 세계 기본 자료 적용" else "상세 자료 ${snapshot.count}개 구역 적용"
        if (snapshot !== local && snapshot.count>0) {
            // A new raster must not replace the scene mid-shot.
            if (running) {
                session.status="상세 자료 준비 완료 · 일시 정지하면 적용"
                snapshotFlow { running }.first { !it }
                session.status="상세 자료 ${snapshot.count}개 구역 적용"
            }
            session.current=TripEnvironment(snapshot,climate,model)
        }
    }
    return session
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnvironmentPanel(session: EnvironmentSession? = null, offline: Boolean? = null) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var selected by remember { mutableIntStateOf(EnvironmentPolicy.mode(context)) }
    var confirm by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    val stopped = offline ?: EnvironmentPolicy.offline(context)
    Column(Modifier.fillMaxWidth().testTag("environment-settings"), verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text("여행지 풍경 · 현지 계절", style=MaterialTheme.typography.titleSmall)
        Text("여행 날짜와 토지 피복, 월별 평년 기온·강수량으로 표현합니다. 실제 날씨와 다를 수 있습니다.",
            fontSize=12.sp,lineHeight=17.sp)
        Text(if (stopped) "오프라인 모드 · 저장된 자료만 사용" else "상세 환경 지도 다운로드 · 재생과 영상 공통",
            fontSize=12.sp,lineHeight=17.sp)
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            listOf("받지 않음","Wi-Fi","모든 연결").forEachIndexed { i,name ->
                FilterChip(selected==i,onClick={
                    selected=i
                    EnvironmentPolicy.select(context,i)
                    session?.let { it.revision++ }
                },label={Text(name,fontSize=12.sp)},enabled=!stopped,
                    modifier=Modifier.testTag("environment-mode-$i"))
            }
        }
        Text(if (selected==0 || stopped) "내장 지도와 저장된 상세 자료를 사용합니다."
            else "GitHub에서 경로 주변 구역 파일을 받습니다. 요청한 구역과 IP 주소가 전송됩니다.",
            fontSize=11.sp,lineHeight=16.sp)
        if (session!=null) Text(session.status, fontSize=12.sp)
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={credits=true}) { Text("자료 출처") }
            if (session!=null && session.bytes>0) TextButton(onClick={confirm=true}) {
                Text("상세 자료 삭제 · "+String.format(Locale.ROOT,"%.2f MB",session.bytes/1000000.0))
            }
        }
    }
    if (confirm && session!=null) AlertDialog(onDismissRequest={confirm=false},
        title={ Text("상세 환경 자료를 삭제할까요?") },
        text={ Text("여행 기록과 사진은 유지됩니다. 자동 다운로드를 끄고 환경 지도 캐시만 지웁니다.") },
        dismissButton={ TextButton(onClick={confirm=false}) { Text("취소") } },
        confirmButton={ TextButton(onClick={
            confirm=false
            EnvironmentPolicy.select(context,0)
            selected=0
            scope.launch { EnvironmentStore.clear(context); session.revision++ }
        }) { Text("삭제") } })
    if (credits) AlertDialog(onDismissRequest={credits=false},title={Text("환경 지도 출처")},
        text={ Text("토지 피복 · Rolf Simoes / OpenGeoHub, MODIS MCD12Q1 v061 (2021), 재분류·축소, CC BY-SA 4.0. 남위 62° 이남은 Natural Earth 육지를 빙설로 근사했습니다.\n\n기후 · Beck 외 (2023), 1991–2020 평년값, CC BY 4.0. 고도와 지형 음영 · NOAA ETOPO 2022. 고도 자료로 경사면의 명암을 계산했습니다.\n\n도시와 산 이름 · GeoNames (geonames.org), CC BY 4.0. 일부 명칭을 한국어로 표기하고 좌표와 표시 순위를 가공했습니다. 행정구역 · Natural Earth.",fontSize=13.sp,lineHeight=19.sp) },
        dismissButton={ val uri=androidx.compose.ui.platform.LocalUriHandler.current
            TextButton(onClick={uri.openUri("https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps")}) { Text("출처 및 라이선스") } },
        confirmButton={TextButton(onClick={credits=false}) { Text("닫기") }})
}
