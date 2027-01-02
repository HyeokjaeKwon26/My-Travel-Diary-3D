package com.traveler.feature.trip

import android.content.Context
import com.traveler.core.terrain.JourneyTerrain
import com.traveler.core.terrain.TerrainTilePlanner
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.core.tasks.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.map.environment.*
import kotlinx.coroutines.*

internal data class OfflinePart(val title:String, val ready:Int, val total:Int, val bytes:Long=0) {
    val complete get()=ready>=total
}

internal object OfflineKit {
    suspend fun inspect(c:Context, trip:Trip) = withContext(Dispatchers.IO) {
        val model=trip.displayRoute().memoryRenderModel()
        val files=TripMediaFiles.status(c,trip)
        val regions=trip.landmarkPlan().values.distinct()
        val charts=ChartRoute.plan(model).intersect(ChartStore.catalog(c).keys)
        val stored=ChartStore.snapshot(c,charts).keys
        val keys=com.traveler.feature.map.environment.CameraTiles.plan(model)
        val env=EnvironmentStore.load(c,model,false)
        buildList {
            add(OfflinePart("앱 보관 사진·영상",files.saved,files.total))
            add(OfflinePart("명소 인식 모델",regions.count { it.installed(c) },regions.size,
                regions.filterNot { it.installed(c) }.sumOf { it.size }))
            add(OfflinePart("상세 하천",stored.size,charts.size,
                (charts-stored).sumOf { ChartStore.catalog(c).getValue(it).size.toLong() }))
            add(OfflinePart("경로 상세 지도",RoutePack.saved(c,keys),keys.size))
            add(OfflinePart("자연환경",env.count,planEnvironment(model).size))
            val plan=TerrainTilePlanner.plan(model)
            val data=JourneyTerrain.status(c,plan)
            add(OfflinePart("3D 지형",data.ready,data.total))
        }.filter { it.total>0 }
    }

    suspend fun prepare(c:Context,trip:Trip,report:(Float,String)->Unit) {
        val model=trip.displayRoute().memoryRenderModel()
        val errors=mutableListOf<String>()
        suspend fun step(name:String, block:suspend ()->Unit) {
            currentCoroutineContext().ensureActive()
            try { report(0f,name);block() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_:Exception) { errors.add(name) }
        }
        step("사진과 영상 보관") { TripMediaFiles.keep(c,trip) { n,t->report(n.toFloat()/maxOf(1,t),"원본 보관 · $n / $t") } }
        for (region in trip.landmarkPlan().values.distinct()) if (!region.installed(c)) {
            step(region.title) { region.install(c) { report(it,region.title+" 명소 모델") } }
        }
        step("상세 하천") {
            val ids=ChartRoute.plan(model).intersect(ChartStore.catalog(c).keys)
            ChartStore.prepare(c,ids,{ n,t->report(n.toFloat()/maxOf(1,t),"하천 · $n / $t") })
        }
        step("자연환경") { EnvironmentStore.load(c,model,true) { n,t->report(n.toFloat()/maxOf(1,t),"자연환경 · $n / $t") } }
        step("경로 상세 지도") {
            RoutePack.prepare(c,com.traveler.feature.map.environment.CameraTiles.plan(model)) { n,t-> report(n.toFloat()/maxOf(1,t),"상세 지도 · $n / $t") }
        }
        step("3D 지형") {
            val plan=JourneyTerrain.prepare(c,model)
            if (plan.paused) JourneyTerrain.resume(c,plan.key,false)
        }
        val missing=inspect(c,trip).filterNot { it.complete || it.title=="3D 지형" }.map { it.title }
        check(errors.isEmpty() && missing.isEmpty()) {
            "저장된 항목은 유지됩니다. 연결과 여유 공간을 확인한 뒤 이어서 준비하세요. "+(errors+missing).distinct().joinToString()
        }
        report(1f,"오프라인 자료 확인 완료")
    }
}

@Composable internal fun OfflineDialog(id:String, close:()->Unit) {
    val c=LocalContext.current
    val tasks by TravelTasks.state.collectAsState()
    val task=tasks.firstOrNull { it.kind=="OFFLINE" && id in it.trips }
    var parts by remember(id) { mutableStateOf<List<OfflinePart>?>(null) }
    var failure by remember(id) { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(id,task?.status,revision) {
        failure=null
        try {
            val trip=requireNotNull(TripRepositoryImpl(TravelerDatabase.getDatabase(c)).getTripById(id))
            parts=OfflineKit.inspect(c,trip)
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { failure=e.message ?: "저장 상태를 확인할 수 없습니다." }
    }
    val running=task?.active==true
    val done=parts?.isNotEmpty()==true && parts.orEmpty().all { it.complete }
    AlertDialog(onDismissRequest=close,title={Text("오프라인 준비")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(if (done) "계획된 자료가 모두 저장됐습니다." else "사진과 영상은 앱에 복사하고, 이 여행에 필요한 지도와 명소 모델을 받습니다.")
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text("Wi-Fi에서 경로 지도 자동 저장",Modifier.weight(1f))
                Switch(checked=autoEnabled(c),onCheckedChange={ c.getSharedPreferences("offline_charts",0).setRouteWifi(it) })
            }
            Text("일기를 열면 재생하지 않는 동안 종량제가 아닌 Wi-Fi에서 필요한 상세 지도를 받습니다. 오프라인 모드에서는 받지 않습니다. OpenFreeMap에 구역 번호와 IP 주소가 전달되며 경로를 추정할 수 있습니다.",style=MaterialTheme.typography.bodySmall)
            if (parts==null && failure==null) LinearProgressIndicator()
            parts.orEmpty().forEach { part ->
                Row {
                    Text(part.title,Modifier.weight(1f))
                    Text(if(part.complete) "완료" else part.ready.toString()+" / "+part.total)
                }
                LinearProgressIndicator(progress={ (part.ready.toFloat()/part.total).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
            }
            val bytes=parts.orEmpty().sumOf { it.bytes }
            if (bytes>0) Text("추가 다운로드 최소 "+Formatter.formatFileSize(c,bytes)+" · 원본 및 상세 지도 별도")
            Text("네트워크 요금이 발생할 수 있습니다. 일부 지역은 기본 지도로 표시됩니다. 3D 지형은 별도 작업으로 계속 받습니다.",style=MaterialTheme.typography.bodySmall)
            if (running || !done) task?.let { Text(it.message) }
            failure?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            TextButton({ revision++ }) { Text("저장 상태 다시 확인") }
        }
    },dismissButton={TextButton(close){Text("닫기")}},confirmButton={
        if (running && task!=null) TextButton({ TravelTasks.cancel(c,task) }) { Text("중단") }
        else if (!done) Button(enabled=parts!=null,onClick={
            try { TravelTasks.enqueue(c,TravelTask(kind="OFFLINE",label="오프라인 준비",trips=listOf(id))) }
            catch(e:Exception) { failure=e.message }
        }) { Text(if (task==null) "한 번에 준비" else "이어서 준비") }
    })
}
