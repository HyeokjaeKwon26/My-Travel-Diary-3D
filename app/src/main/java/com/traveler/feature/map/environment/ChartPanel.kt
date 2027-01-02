package com.traveler.feature.map.environment

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.*
import java.util.Locale

private data class StreetCoverage(val keys:List<GeoDetail.Key>,val count:Int,val included:Set<String>)
private data class LocalCoverage(val ids:Set<Int>,val installed:Set<Int>,val bytes:Long,val disk:Long)
private fun readable(n:Long) = String.format(Locale.ROOT,"%.2f MB",n/1_000_000.0)
internal fun unmetered(c:Context):Boolean {
    val net=c.getSystemService(ConnectivityManager::class.java)
    val caps=net.getNetworkCapabilities(net.activeNetwork) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

/** Read the saved map before playback. No mid-scene swaps, including partial downloads. */
@Composable internal fun rememberCharts(model:TravelMapRenderModel, playing:Boolean, offline:Boolean):ChartLayer? {
    val app=LocalContext.current.applicationContext
    val revision by ChartStore.revision.collectAsState()
    prepareAreas(app,model,!playing && !offline)
    var layer by remember(model) { mutableStateOf<ChartLayer?>(null) }
    var mounted by remember(model) { mutableIntStateOf(-1) }
    LaunchedEffect(model,playing,offline,revision) {
        if (playing && layer!=null) return@LaunchedEffect
        val prefs=app.getSharedPreferences("offline_charts",0)
        val ids=withContext(Dispatchers.Default) { ChartRoute.plan(model) }
        if (mounted!=revision.toInt()) {
            layer=withContext(Dispatchers.IO) { ChartStore.layer(app) }
            mounted=revision.toInt()
        }
        if (!playing && !offline && prefs.getBoolean("wifi",false) && unmetered(app)) {
            try {
                ChartStore.prepare(app,ids,{ _,_-> },{ unmetered(app) })
            } catch (ex:CancellationException) { throw ex } catch (_:Exception) {
                // Existing maps stay usable. Manual retry and coverage live in ChartPanel.
            }
        }
    }
    return layer
}

@Composable internal fun ChartPanel(model:TravelMapRenderModel,offline:Boolean=false) {
    val app=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    val revision by ChartStore.revision.collectAsState()
    var open by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf("") }
    val prefs=remember { app.getSharedPreferences("offline_charts",0) }
    var wifi by remember { mutableStateOf(prefs.getBoolean("wifi",false)) }
    val plan by produceState<LocalCoverage?>(null,model,revision) {
        value=withContext(Dispatchers.IO) {
            val ids=ChartRoute.plan(model)
            val specs=ChartStore.catalog(app)
            val saved=ChartStore.snapshot(app,ids).keys
            LocalCoverage(ids,saved,(ids-saved).sumOf { specs.getValue(it).size.toLong() },
                saved.sumOf { specs.getValue(it).expanded.toLong() })
        }
    }
    val routes by produceState<StreetCoverage?>(null,model,revision) {
        value=withContext(Dispatchers.IO) {
            val keys=com.traveler.feature.map.environment.CameraTiles.plan(model)
            StreetCoverage(keys,RoutePack.saved(app,keys),StreetLibrary(app.assets).names)
        }
    }
    var confirmStreets by remember(model,offline,revision) { mutableStateOf(false) }
    var deleteStreets by remember(model) { mutableStateOf(false) }
    val info=plan ?: return
    if(info.ids.isEmpty() && routes?.keys.isNullOrEmpty()) return
    val complete=info.installed.size==info.ids.size
    OutlinedButton({open=true},Modifier.fillMaxWidth()) {
        val detail=routes?.let { (keys,count) ->
            when {
                keys.isEmpty() -> ""
                count==keys.size -> "거리 지도 준비 완료"
                count==0 -> "거리 지도 받기"
                else -> "거리 지도 $count/${keys.size}"
            }
        }
        Text(listOfNotNull("오프라인 지도",detail?.takeIf { it.isNotEmpty() }).joinToString("  ·  "))
    }
    if(!open) return
    fun close(){ running?.cancel(); open=false;remove=false;confirmStreets=false;deleteStreets=false }
    AlertDialog(onDismissRequest={close()},title={Text("여행 지도 준비")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(info.ids.isNotEmpty()) {
                Text("상세 하천 · ${info.installed.size} / ${info.ids.size}구역 저장됨  ·  ${readable(info.disk)}")
                LinearProgressIndicator(progress={ info.installed.size.toFloat()/info.ids.size },modifier=Modifier.fillMaxWidth())
                Text("해안선과 호수는 기본으로 표시합니다. 골목과 건물을 보려면 아래 여행 경로 상세 지도를 준비하세요.")
                Text("GitHub에 구역 번호와 IP 주소가 전달됩니다. 사진이나 여행 기록은 보내지 않습니다.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text("여행을 열 때 데이터 요금이 없는 Wi-Fi에서 자동 준비",Modifier.weight(1f))
                    Switch(checked=wifi,enabled=!offline,onCheckedChange={
                        wifi=it; prefs.edit().putBoolean("wifi",it).apply()
                    })
                }
            }
            if(offline) Text("오프라인 모드를 해제하면 새 구역을 받을 수 있습니다.")
            if(note.isNotEmpty()) Text(note,style=MaterialTheme.typography.bodySmall)
            if(running!=null) {
                TextButton({running?.cancel()}) { Text("다운로드 취소") }
            } else if(!complete && !offline) {
                Button(onClick={
                    note="파일 확인 중"
                    running=scope.launch {
                        try {
                            ChartStore.prepare(app,info.ids,{ n,total->note="$n/${total}구역 검증 완료" })
                            note="준비 완료 · 다음 재생부터 적용됩니다."
                        } catch(ex:CancellationException) {
                            note="중지했습니다. 저장한 구역은 유지됩니다."
                            throw ex
                        } catch(_:Exception) {
                            note="받지 못한 구역이 있습니다. 연결과 저장 공간을 확인한 뒤 다시 시도하세요."
                        } finally { running=null }
                    }
                },Modifier.fillMaxWidth()) { Text("지도 받기  ·  "+readable(info.bytes)) }
            }
            routes?.let { (keys,count,included) ->
                if (keys.isNotEmpty()) {
                    HorizontalDivider()
                    Text("여행 경로 상세 지도",style=MaterialTheme.typography.titleMedium)
                    val auto=autoEnabled(app)
                    val status by model.preparationNote.collectAsState()
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Wi-Fi에서 정밀 지도 자동 저장",Modifier.weight(1f))
                        Switch(checked=auto, enabled=!offline || auto, onCheckedChange={
                            model.preparationNote.value = ""
                            prefs.setRouteWifi(it)
                        })
                    }
                    Text("일기를 열면 재생을 멈춘 동안 요금 제한이 없는 Wi-Fi에서 경로에 필요한 구역만 받습니다. OpenFreeMap이 구역 번호와 IP 주소로 이동 경로를 추정할 수 있습니다.",style=MaterialTheme.typography.bodySmall)
                    if(auto) {
                        var extended by remember(prefs) { mutableStateOf(prefs.continueRouteWifi()) }
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            Text("긴 여행 지도 이어받기",Modifier.weight(1f))
                            Switch(checked=extended, enabled=!offline || extended,onCheckedChange={
                                extended=it
                                prefs.edit().putBoolean(LONG_WIFI,it).apply()
                            })
                        }
                        Text("켜면 한 번에 최대 6회까지 자동으로 이어받습니다. Wi-Fi가 끊기거나 자동 저장을 끄면 중지합니다.",style=MaterialTheme.typography.bodySmall)
                    }
                    if (auto && status.isNotBlank()) Text(status,style=MaterialTheme.typography.bodySmall)
                    Text("$count / ${keys.size}개 저장됨 · 내장 구역을 포함합니다. 도보 구간과 방문지 주변을 우선 저장합니다. 지역에 따라 건물 자료가 없을 수 있습니다.",style=MaterialTheme.typography.bodySmall)
                    Text("여행당 최대 1,024개 구역을 계획합니다. 한 회에 최대 192개, 지도 데이터 24 MiB까지 받습니다. 지도 저장 한도는 128 MiB, 빠른 재생용 캐시는 24 MiB입니다.",style=MaterialTheme.typography.bodySmall)
                    if (!offline && running==null && count<keys.size) {
                        if (confirmStreets) Text("남은 ${keys.size-count}개 중 기기에 없는 구역만 요청합니다. OpenFreeMap에 경로의 지도 구역 번호와 IP 주소를 전송합니다. 구역 조합으로 이동 경로를 추정할 수 있습니다. 모바일 데이터가 사용될 수 있습니다.",style=MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick={
                            if(!confirmStreets) confirmStreets=true else {
                                confirmStreets=false
                                note="상세 지도를 확인하고 있습니다."
                                running=scope.launch {
                                    try {
                                        val n=RoutePack.prepare(app,keys) { done,total->note="상세 지도 $done / $total" }
                                        note=if(n==keys.size) "상세 지도를 저장했습니다." else "일부 구역에 제공되는 지도가 없습니다."
                                    } catch(ex:RoutePack.LimitReached) {
                                        note=if(ex.global) "전체 보관 한도에 도달했습니다. 사용하지 않는 상세 지도를 정리하세요."
                                            else "이번에 받은 지도는 저장했습니다. 남은 구역은 이어서 받을 수 있습니다."
                                    } catch(ex:CancellationException) {
                                        note="중단했습니다. 저장한 지도는 유지됩니다."
                                        throw ex
                                    } catch(_:Exception) {
                                        note="저장한 지도는 유지됩니다. 연결과 저장 공간을 확인한 뒤 다시 시도하세요."
                                    } finally { running=null }
                                }
                            }
                        }) { Text(if(confirmStreets) "동의하고 상세 지도 받기" else if(count>0) "상세 지도 이어받기 · ${keys.size-count}개" else "경로 상세 지도 저장 · ${keys.size}개") }
                    }
                    if(count>keys.count { it.name in included } && running==null) {
                        if(deleteStreets) Text("다른 여행과 함께 쓰는 구역도 삭제됩니다. 모든 여행의 Wi-Fi 정밀 지도 자동 저장과 긴 여행 이어받기가 꺼집니다. 여행과 사진은 유지됩니다.")
                        TextButton(onClick={
                            if(!deleteStreets) deleteStreets=true else {
                                deleteStreets=false
                                prefs.edit().putBoolean(CAMERA_WIFI,false).remove(LONG_WIFI).apply()
                                model.preparationNote.value = ""
                                scope.launch {
                                    try { RoutePack.remove(app,keys); note="다운로드한 지도를 삭제하고 자동 저장을 껐습니다. 내장 지도는 유지됩니다." }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { note="자동 저장을 껐지만 일부 지도를 지우지 못했습니다." }
                                }
                            }
                        }) { Text(if(deleteStreets) "상세 지도 삭제 확인" else "상세 지도 관리") }
                    }
                }
            }
            if(info.installed.isNotEmpty() && running==null) {
                if(remove) Text("다른 여행도 이 구역을 사용합니다. 지도 파일만 지우고 자동 준비를 끕니다.")
                TextButton(onClick={
                    if(!remove) remove=true else {
                        wifi=false; prefs.edit().putBoolean("wifi",false).apply()
                        scope.launch { ChartStore.remove(app,info.installed);remove=false;note="" }
                    }
                }) { Text(if(remove) "선택한 지도 삭제 확인" else "저장한 구역 관리") }
            }
        }
    },confirmButton={TextButton({close()}){Text("닫기")}})
}
