package com.traveler.feature.map.environment

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.*
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

internal const val CAMERA_WIFI = "camera_wifi_v1"
internal const val LONG_WIFI="camera_wifi_long_v1"
// The absence of a stored choice is different from a previous explicit opt-out.
internal fun SharedPreferences.routeWifiEnabled() = getBoolean(CAMERA_WIFI,true)
internal fun SharedPreferences.continueRouteWifi() = getBoolean(LONG_WIFI,!contains(CAMERA_WIFI))
internal fun SharedPreferences.setRouteWifi(enabled:Boolean) {
    val extend=continueRouteWifi()
    edit().putBoolean(CAMERA_WIFI,enabled).putBoolean(LONG_WIFI,extend).apply()
}

internal fun routeWifiEligible(wifi:Boolean,metered:Boolean,cellular:Boolean,internet:Boolean) =
    wifi && !metered && !cellular && internet

internal fun routeWifiNetwork(app:Context):Network? {
    val manager=app.getSystemService(ConnectivityManager::class.java)
    val network=manager.activeNetwork ?: return null
    val caps=manager.getNetworkCapabilities(network) ?: return null
    return network.takeIf { routeWifiEligible(
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) }
}

// Track the network identity as well as connectivity. A switch from one Wi-Fi
// network to another must cancel the old job and bind new requests to the new one.
private fun wifiAvailability(app: Context) = callbackFlow<Network?> {
    val manager = app.getSystemService(ConnectivityManager::class.java)
    fun refresh() { trySend(runCatching { routeWifiNetwork(app) }.getOrNull()) }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities) = refresh()
        override fun onLost(network:Network) = refresh()
    }
    val registered = runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
    refresh()
    awaitClose { if (registered) runCatching { manager.unregisterNetworkCallback(callback) } }
}.distinctUntilChanged()

@Composable internal fun autoEnabled(app:Context):Boolean {
    val prefs=remember(app) { app.getSharedPreferences("offline_charts",0) }
    var opted by remember(prefs) { mutableStateOf(prefs.routeWifiEnabled()) }
    DisposableEffect(prefs) {
        val watcher=SharedPreferences.OnSharedPreferenceChangeListener { p,_ ->
            opted=p.routeWifiEnabled()
        }
        prefs.registerOnSharedPreferenceChangeListener(watcher)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(watcher) }
    }
    return opted
}

/** Route preparation is scoped to an open, idle diary, including existing trips.
 * Never infer consent from the independent visible-map or terrain switches. */
@Composable internal fun prepareAreas(app:Context, model:TravelMapRenderModel, idle:Boolean) {
    val enabled=autoEnabled(app)
    val lifecycle=androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model,idle,enabled,lifecycle) {
        if (!idle || !enabled || (model.segments.isEmpty() && model.visits.isEmpty())) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            wifiAvailability(app).collectLatest { network ->
                val preparationNote = model.preparationNote
                preparationNote.value = ""
                if (network==null) return@collectLatest
                val pref=app.getSharedPreferences("offline_charts",0)
                fun allowed()=pref.routeWifiEnabled() && network==routeWifiNetwork(app)
                delay(650)
                if (!allowed()) return@collectLatest
                try {
                    val keys=withContext(Dispatchers.Default) { CameraTiles.plan(model) }
                    if (withContext(Dispatchers.IO) { RoutePack.saved(app,keys) } == keys.size) return@collectLatest
                    preparationNote.value="정밀 지도를 준비하는 중입니다."
                    val extended=pref.continueRouteWifi()
                    val limit=if(extended) 6 else 1
                    for(pass in 1..limit) {
                        fun permitted()=allowed() && (!extended || pref.continueRouteWifi())
                        val prior=withContext(Dispatchers.IO) { RoutePack.saved(app,keys) }
                        try {
                            val n=RoutePack.prepare(app,keys,::permitted,network) { done,total ->
                                preparationNote.value="정밀 지도 $done / $total"
                            }
                            preparationNote.value=if(n==keys.size) "" else "일부 지역은 기본 지도로 표시합니다."
                            break
                        } catch(e:RoutePack.LimitReached) {
                            if(e.global || pass>=limit || !permitted() ||
                                withContext(Dispatchers.IO) { RoutePack.saved(app,keys) }<=prior)throw e
                            delay(1000)
                        }
                    }
                } catch (e:CancellationException) {
                    preparationNote.value=""
                    throw e
                } catch (e:RoutePack.LimitReached) {
                    preparationNote.value=if(e.global) "저장 공간을 정리해 주세요." else "나머지 구역은 이어서 받을 수 있습니다."
                } catch (_:Exception) {
                    preparationNote.value="저장한 지도는 유지됩니다. 연결을 확인한 뒤 이어서 받으세요."
                }
            }
        }
    }
}
