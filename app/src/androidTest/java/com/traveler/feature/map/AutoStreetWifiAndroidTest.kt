package com.traveler.feature.map

import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Rule
import org.junit.Test
import java.io.File

class AutoStreetWifiAndroidTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()

    // Only run explicitly on a disposable emulator, with a public Paris fixture.
    @Test fun fetchPauseAndResume() {
        if(InstrumentationRegistry.getArguments().getString("routeWifiTest")!="emulator") return
        check(android.os.Build.MODEL.contains("sdk",true))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val device=UiDevice.getInstance(instrumentation)
        val context=instrumentation.targetContext
        val prefs=context.getSharedPreferences("offline_charts",0)
        val a=GeoPoint(48.8583,2.2945)
        val b=GeoPoint(48.8601,2.31)
        val leg=MovementSegment("test",0,1000000L,a,b,simplifiedPoints=listOf(a,b),distanceMeters=1200.0,
            durationMillis=1000000L,transport=TransportPrediction(TransportMode.WALK,.99f,"synthetic"))
        val model=TravelMapRenderModel(emptyList(),listOf(leg))
        val idle=mutableStateOf(false)
        val keys=CameraTiles.plan(model)
        val folder=RoutePack.folder(context)
        fun saved()=RoutePack.saved(context,keys)
        fun waitFor(message:String, ok:()->Boolean) {
            repeat(300) {
                if(ok()) return
                // LaunchedEffect delay and recomposition use the Compose test clock.
                compose.mainClock.advanceTimeBy(100)
                Thread.sleep(100)
            }
            error("$message, saved=${saved()} ${model.preparationNote.value}")
        }
        check(!prefs.contains(CAMERA_WIFI) && !prefs.contains(LONG_WIFI) && prefs.routeWifiEnabled())
        check(saved()==0)
        try {
            waitFor("need validated Wi-Fi") { routeWifiNetwork(context)!=null }
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent { prepareAreas(context,model,idle.value) }
            }
            compose.mainClock.advanceTimeBy(1500)
            Thread.sleep(500)
            check(saved()==0)
            compose.runOnIdle { idle.value=true }
            compose.mainClock.advanceTimeBy(1000)
            waitFor("no automatic download") { saved()>=2 }
            check(File(folder,RoutePack.key(a,13).name).isFile)
            check(File(folder,RoutePack.key(a,14).name).isFile)
            device.executeShellCommand("svc data enable")
            device.executeShellCommand("svc wifi disable")
            waitFor("Wi-Fi still active") { routeWifiNetwork(context)==null }
            Thread.sleep(1700)
            val paused=saved()
            Thread.sleep(3000)
            check(saved()==paused && paused in 1 until keys.size)
            device.executeShellCommand("svc wifi enable")
            waitFor("no resumption") { saved()>paused }
            waitFor("no walking geometry") { File(folder,RoutePack.key(a,14).name).isFile }
            prefs.setRouteWifi(false)
            compose.mainClock.advanceTimeBy(1000)
            Thread.sleep(800)
            val stopped=saved()
            Thread.sleep(2000)
            check(!prefs.routeWifiEnabled() && stopped==saved())
            check(folder.listFiles().orEmpty().none { it.extension=="part" })
            println("Wi-Fi download paused=$paused stopped=$stopped total=${keys.size}")
        } finally {
            idle.value=false
            device.executeShellCommand("svc wifi enable")
            device.executeShellCommand("svc data disable")
            compose.waitForIdle()
            prefs.edit().remove(CAMERA_WIFI).remove(LONG_WIFI).commit()
        }
    }
}
