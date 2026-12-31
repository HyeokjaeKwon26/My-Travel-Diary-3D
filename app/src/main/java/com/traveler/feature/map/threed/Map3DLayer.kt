package com.traveler.feature.map.threed

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.traveler.core.terrain.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.*

internal val LocalFallbackChart = androidx.compose.runtime.compositionLocalOf<com.traveler.feature.map.environment.ChartLayer?> { null }
internal val LocalEcology = androidx.compose.runtime.compositionLocalOf<com.traveler.feature.map.environment.Ecology?> { null }

@Composable
fun Map3DLayer(model:TravelMapRenderModel,timeline:TravelStoryTimeline,frames:State<TravelPlaybackState>?, playing:Boolean=false,
               showOptions:Boolean=false, onDismissOptions:()->Unit={}, controlsBottomInset:Dp=112.dp,
               playbackSpeed:Float=1f, onSceneReady:(Boolean)->Unit={}, fallback:@Composable ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var sceneReady by remember { mutableStateOf(false) }
    var use3D by remember { mutableStateOf(true) }
    val preferences = remember { context.getSharedPreferences("scene_preferences", 0) }
    var motion by remember { mutableStateOf(MapMotion.restore(preferences.getString("motion",null))) }
    val offline = motion==MapMotion.OFFLINE
    val theme = com.traveler.feature.map.LocalMapTheme.current
    LaunchedEffect(model,theme) { EarthSurface.prime(context,model,theme) }
    val charts = com.traveler.feature.map.environment.rememberCharts(model,playing,offline)
    val environment = com.traveler.feature.map.environment.rememberEnvironment(model,theme.styled,offline,playing)
    val layers = environment.current
    val ecology by remember(layers, frames) {
        derivedStateOf(structuralEqualityPolicy()) { layers?.frame(frames?.value) }
    }
    var qualityMode by remember { mutableStateOf(runCatching { QualityMode.valueOf(preferences.getString("qualityMode", "AUTO")!!) }.getOrDefault(QualityMode.AUTO)) }
    var qualityStatus by remember { mutableStateOf("자동 품질 조절") }
    val calm=true // RC4 intentionally ignores the older orbit/follow-heading preference.
    val mapScale = 1.0
    var internetMaps by remember { mutableStateOf(preferences.getBoolean("internetMaps",true)) }
    var mapStatus by remember { mutableStateOf("Reference map · loading street detail") }
    val sources = com.traveler.feature.map.LocalMapSources.current
    val uriHandler=androidx.compose.ui.platform.LocalUriHandler.current
    var credits by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var packs by remember { mutableStateOf<List<TerrainPack>>(emptyList()) }
    var plan by remember(model) { mutableStateOf<TerrainJourneyPlan?>(null) }
    var terrainStatus by remember(model) { mutableStateOf(TerrainStatus()) }
    var storedBytes by remember { mutableStateOf(0L) }
    var pinned by remember { mutableStateOf(false) }
    var limitMb by remember { mutableStateOf((JourneyTerrain.budget(context)/1_000_000).toInt()) }
    val activePlayback by rememberUpdatedState(playing)
    LaunchedEffect(model,offline) {
        try {
            val prepared=JourneyTerrain.prepare(context,model, offline)
            plan=prepared;pinned=prepared.pinned
            val initialStatus = JourneyTerrain.status(context,prepared)
            if (packs.isEmpty() || !activePlayback) packs=JourneyTerrain.load(context,prepared.key)
            var loaded=initialStatus.ready
            while(isActive) {
                terrainStatus=JourneyTerrain.status(context,prepared)
                storedBytes=withContext(Dispatchers.IO) { JourneyTerrain.store(context).bytes() }
                if(!activePlayback && loaded!=terrainStatus.ready) {
                    packs=JourneyTerrain.load(context,prepared.key);loaded=terrainStatus.ready
                }
                delay(2000)
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { message=e.message;packs=withContext(Dispatchers.IO) { TerrainRepository.load(context) } }
    }
    fun action(block:suspend ()->Unit) { scope.launch {
        try { block() } catch(e:CancellationException) { throw e }
        catch(e:Exception) { message=e.message ?: "Could not update terrain" }
    } }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            try { packs=TerrainRepository.importPack(context,uri);message="Terrain ready for offline playback" }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { message=e.message ?: "Could not import terrain pack" }
        }
    }
    val scene by produceState<SceneGeometry?>(null,model,timeline,packs,charts?.generation ?: 0L) {
        value=withContext(Dispatchers.Default) { SceneGeometry(model,timeline,packs) }
    }
    Box(Modifier.fillMaxSize()) {
        if(use3D) {
            if(scene!=null && (!theme.styled || ecology!=null)) androidx.compose.runtime.CompositionLocalProvider(
                LocalEcology provides ecology
            ) { Travel3DSurface(scene!!,frames,calm,Modifier.fillMaxSize(),mapScale,internetMaps && !offline && !playing,{mapStatus=it},{sceneReady=it},qualityMode,{qualityStatus=it},
                motion, if (playing) playbackSpeed else 0f) {
                message=it;use3D=false
            } }
        } else androidx.compose.runtime.CompositionLocalProvider(
            LocalEcology provides ecology, LocalFallbackChart provides charts
        ) { fallback() }
        if(use3D && !sceneReady) Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text("지도를 준비하고 있습니다",Modifier.padding(8.dp))
        }
        val details = when {
            !use3D -> "기본 지도"
            mapStatus.startsWith("Street detail") -> "상세 지도 " + mapStatus.substringAfter("detail ").substringBefore(" ·")
            mapStatus.contains("oading") -> "상세 지도를 불러오는 중입니다."
            else -> "기본 지도"
        }
        SideEffect {
            onSceneReady(!use3D || sceneReady)
            sources?.status = details
            if (!use3D) sources?.streets?.value = false
        }
        // Uncertainty applies to the displayed journey, independent of data licences.
        val estimates by remember(frames, scene, use3D) {
            derivedStateOf(structuralEqualityPolicy()) {
                val state = frames?.value
                buildList {
                    if (state?.isRecordingGap == false && state.currentSegment?.geometryProvenance ==
                        com.traveler.core.model.GeometryProvenance.CONTINUITY_ESTIMATE) add("추정 경로")
                    if (use3D && scene?.uncertain(state) == true) add("추정 고도")
                }
            }
        }
        if (estimates.isNotEmpty()) Text(estimates.joinToString(" · "), color = Color(0xFFF4B860),
            fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = if (frames == null) 60.dp else controlsBottomInset + 52.dp)
                .background(Color(0xDE101A22), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 4.dp))
    }
    if(showOptions) AlertDialog(onDismissRequest=onDismissOptions,title={Text("3D 지도와 지형")},text={
        Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            com.traveler.feature.map.ThemePicker()
            com.traveler.feature.map.environment.ChartPanel(model,offline)
            com.traveler.feature.map.environment.EnvironmentPanel(environment, offline)
            MapMotionPicker(motion) { motion=it;preferences.edit().putString("motion",it.name).apply() }
            HorizontalDivider()
            Text("기기 성능과 발열")
            QualityMode.entries.forEach { mode -> Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = qualityMode == mode, onClick = { qualityMode = mode; preferences.edit().putString("qualityMode", mode.name).apply() })
                Text(mode.label)
            } }
            Text(qualityStatus, fontSize = 12.sp)
            Text("발열이 높거나 절전 모드이면 선명하게 설정해도 품질을 낮춥니다. 저장 영상의 해상도 설정은 별도입니다.", fontSize = 11.sp)
            HorizontalDivider()
            Text("오프라인 준비 상태")
            Text("기본 지도: 앱에 포함 · 상세 지형: ${terrainStatus.ready}/${terrainStatus.total} 구역 · 도로 지도: 화면에서 확인한 영역만 저장", fontSize = 12.sp)
            Text(terrainStatus.message)
            Text(if (offline) "현재 여행의 지형 다운로드를 중지했습니다." else "Wi-Fi에서 지형을 준비합니다. 저장된 지형은 오프라인에서도 볼 수 있습니다.",fontSize=12.sp)
            plan?.let { p ->
                Text("Estimated initial download: ${(p.estimatedDownloadBytes/1_000_000.0).let { "%.1f".format(it) }} MB; actual size varies.",fontSize=11.sp)
                if(!offline && terrainStatus.ready<terrainStatus.total) {
                    TextButton(onClick={action { JourneyTerrain.resume(context,p.key,true) }}) { Text("Download / retry using mobile data too") }
                    TextButton(onClick={action { JourneyTerrain.resume(context,p.key,false) }}) { Text("Prepare on Wi-Fi") }
                    if(terrainStatus.busy) TextButton(onClick={action { JourneyTerrain.pause(context,p.key) }}) { Text("Pause download") }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Keep this journey offline",Modifier.weight(1f),fontSize=13.sp)
                    Switch(checked=pinned,onCheckedChange={ value -> action { JourneyTerrain.pin(context,p.key,value);pinned=value } })
                }
            }
            Text("Terrain storage: %.1f MB / %d MB".format(storedBytes/1_000_000.0,limitMb),fontSize=12.sp)
            Row { listOf(100,200,500).forEach { mb -> TextButton(onClick={action { JourneyTerrain.setBudget(context,mb);limitMb=mb }}) { Text("$mb MB") } } }
            TextButton(onClick={action { plan?.let { JourneyTerrain.pause(context,it.key) };JourneyTerrain.clearTemporary(context);plan?.let { packs=JourneyTerrain.load(context,it.key) } }}) { Text("Clear temporary terrain") }
            TextButton(onClick={use3D=!use3D}) { Text(if(use3D) "Switch to 2D map" else "Switch to 3D map") }
            Text("Camera: north up. The map follows your location without rotating or arrival zooms.",fontSize=12.sp)
            Text("다음 구간은 기기에 저장된 지도만 미리 읽습니다. 재생 지도 설정은 영상 내보내기와 별개입니다.",fontSize=12.sp)

            com.traveler.feature.map.environment.DetailSwitch(internetMaps,offline) {
                internetMaps=true; preferences.edit().putBoolean("internetMaps",true).apply()
            }
            Text("일시 정지 중에 보이는 지역을 준비합니다. 이동 중과 영상 제작 중에는 저장된 지도만 사용합니다.",fontSize=11.sp)
            TextButton(onClick={picker.launch(arrayOf("application/json","application/octet-stream"))}) { Text("Advanced: import terrain file") }
            TextButton(onClick={action { TerrainRepository.clearImported(context);packs=plan?.let { JourneyTerrain.load(context,it.key) } ?: TerrainRepository.load(context) }}) { Text("Remove imported terrain packs") }
            Text("Terrain: Mapzen / USGS and regional contributors. Tile requests reveal the requested area and IP to the provider; photos and Timeline files are never uploaded.",fontSize=11.sp)
            TextButton(onClick={credits=true}) { Text("Terrain data sources & credits") }
            Text("Outside stored regions the globe has no detailed relief. Terrain height is estimated, not measured vehicle altitude.",fontSize=11.sp)

            Text("© OpenStreetMap contributors · OpenFreeMap · Natural Earth · GSHHG",fontSize=11.sp)
            TextButton(onClick={uriHandler.openUri("https://www.openstreetmap.org/fixthemap")}) { Text("Report a map issue") }
            message?.let { Text(it,fontSize=11.sp) }
        }
    },confirmButton={TextButton(onClick=onDismissOptions) { Text("완료") }})
    if(credits) {
        val text by produceState("") { value=withContext(Dispatchers.IO) { context.assets.open("terrain_attribution.md").bufferedReader().use { it.readText() } } }
        AlertDialog(onDismissRequest={credits=false},title={Text("Terrain credits")},
            text={Text("Mapzen Terrain Tiles. Grids resampled to 65 × 65 and rounded to metres; tile edges averaged. No agency endorsement.\n\n"+text,
                modifier=Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),fontSize=11.sp)},
            confirmButton={TextButton(onClick={credits=false}) { Text("완료") }})
    }

}
