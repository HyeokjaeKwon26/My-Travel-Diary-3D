package com.traveler.feature.map.threed

import android.opengl.GLSurfaceView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.traveler.feature.map.renderer.TravelPlaybackState
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

@Composable
fun Travel3DSurface(scene: SceneGeometry, frames: State<TravelPlaybackState>?, calm: Boolean, modifier: Modifier,
                    mapScale:Double=1.0, internetMaps:Boolean=true,onMapStatus:(String)->Unit={},onReady:(Boolean)->Unit={},
                    qualityMode: QualityMode = QualityMode.AUTO, onQualityStatus: (String) -> Unit = {},
                    motion:MapMotion=MapMotion.BALANCED, speed:Float=0f, onError: (String) -> Unit) {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val errorCallback by rememberUpdatedState(onError)
    val readyCallback by rememberUpdatedState(onReady)
    val mapStatusCallback by rememberUpdatedState(onMapStatus)
    val qualityStatusCallback by rememberUpdatedState(onQualityStatus)
    val theme = com.traveler.feature.map.LocalMapTheme.current
    val ecology = LocalEcology.current
    val diary = com.traveler.feature.map.LocalDiaryJourney.current
    val sources = com.traveler.feature.map.LocalMapSources.current
    val bridge=remember(scene) { SceneBridge(context,scene,theme) { message -> errorCallback(message) } }
    val surface=remember(scene) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8,8,8,8,16,0)
            preserveEGLContextOnPause=true
            setRenderer(bridge)
            renderMode=GLSurfaceView.RENDERMODE_WHEN_DIRTY
            addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
                bridge.detailWidth=width;bridge.detailHeight=height
            }
        }
    }
    SideEffect {
        bridge.onReady={readyCallback(it)}
        bridge.quality.mode=qualityMode
        bridge.qualityStatus={qualityStatusCallback(it)}
        bridge.mapChanged={
            mapStatusCallback(bridge.streetStatus())
            surface.requestRender()
            surface.removeCallbacks(bridge.refresh)
            surface.postDelayed(bridge.refresh,400)
        }
        bridge.refreshAction={surface.requestRender()}
    }
    DisposableEffect(surface,lifecycle) {
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_RESUME) { bridge.resumed=true;bridge.updateNetwork();surface.onResume();surface.requestRender() }
            if(event==Lifecycle.Event.ON_PAUSE) { bridge.resumed=false;bridge.updateNetwork();surface.onPause() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer);bridge.retire();surface.removeCallbacks(bridge.refresh);surface.queueEvent { bridge.release() };surface.onPause() }
    }
    val frameRequest=remember(surface) { FrameRequest(surface) { bridge.quality.frameIntervalMs } }
    DisposableEffect(frameRequest) { onDispose { frameRequest.cancel() } }
    // The GL layer is drawn on demand. Redraw on selection or a change in Compose size.
    androidx.compose.runtime.LaunchedEffect(frameRequest, diary?.viewport) { frameRequest.request() }
    key(surface) {
        AndroidView(factory={surface},modifier=modifier,update={
            bridge.ecology=ecology
            bridge.diary=diary
            bridge.sources=sources
            // Observe layout changes even when GL is paused and renders on demand.
            bridge.sourceFootprint = sources?.footprint
            bridge.theme=theme
            bridge.motion=motion;bridge.speed=speed
            bridge.calm=calm;bridge.mapScale=mapScale
            if (bridge.internetMaps != internetMaps) {
                bridge.internetMaps=internetMaps
                bridge.updateNetwork()
            }
            // AndroidView observes this read without recomposing the settings panel.
            bridge.state=frames?.value
            frameRequest.request()
        })
    }
}

private class SceneBridge(val context: android.content.Context,val scene: SceneGeometry,@Volatile var theme: com.traveler.feature.map.JourneyTheme,val onError:(String)->Unit): GLSurfaceView.Renderer {
    @Volatile var sources: com.traveler.feature.map.MapSources? = null
    @Volatile var sourceFootprint: com.traveler.feature.map.SourceFootprint? = null
    @Volatile var diary: com.traveler.feature.map.DiaryJourney? = null
    @Volatile var ecology: com.traveler.feature.map.environment.Ecology? = null
    @Volatile var detailWidth=1
    @Volatile var detailHeight=1
    var onReady:(Boolean)->Unit={}
    private var firstFrame=true
    @Volatile var motion=MapMotion.BALANCED
    @Volatile var speed=0f
    @Volatile var state:TravelPlaybackState?=null
    @Volatile var calm=true
    @Volatile var mapScale=1.0
    @Volatile var internetMaps=true
    @Volatile var resumed=true
    @Volatile private var streets:StreetMapSession?=null
    var mapChanged:()->Unit={}
    var refreshAction:()->Unit={}
    val refresh=Runnable { refreshAction() }
    private val blendFrame=Runnable { if (resumed) refreshAction() }
    fun streetStatus()=streets?.status ?: "Reference map · loading street detail"
    fun updateNetwork() { streets?.setActive(internetMaps && resumed) }
    @Volatile private var retired=false
    private var released=false
    fun retire() {
        retired=true
        resumed=false
        main.removeCallbacks(blendFrame)
        mapChanged={}
        refreshAction={}
        streets?.setActive(false)
        renderer?.stopAtlas()
        streets?.close()
    }
    val quality=RenderQuality((context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice)
    private var output=PlaybackTarget()
    var qualityStatus:(String)->Unit={}
    private var qualityFrames=0
    private val power=context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
    private var width=1;private var height=1
    @Volatile private var renderer:TravelGlRenderer?=null
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
        if (retired) return
        output=PlaybackTarget()
        initializeScene(false)
    }

    private fun initializeScene(switching: Boolean) {
        if (retired) return
        try {
            firstFrame=true
            main.post { if (!retired) onReady(false) }
            renderer?.release()
            streets?.close()
            val session=StreetMapSession(context,network=true,theme=theme,vectorOnly=true) { main.post { mapChanged() } }
            streets=session
            if (retired) { session.close(); return }
            updateNetwork()
            renderer=TravelGlRenderer(context,scene,session,asyncMaps=true,onMapReady={ main.post { if(resumed) refreshAction() } }).also { it.theme = theme; it.primeAtlas = switching || theme.styled }
            renderer?.initialize()
            if (retired) release()
        }
        catch(e:Exception) { renderer?.release(); renderer=null; streets?.close(); main.post { if (!retired) onError(e.message ?: "3D unavailable on this device") } }
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) { width=w;height=h }
    override fun onDrawFrame(gl:GL10?) {
        if (retired) return
        try {
            // Keep the last complete buffer on screen while preparing the new palette.
            if (renderer?.theme != theme) initializeScene(true)
            if (retired) return
            val started=System.nanoTime()
            renderer?.ecology=ecology
            renderer?.diary=diary
            renderer?.sources=sources
            renderer?.sourceFootprint=sourceFootprint
            renderer?.motionMode=motion
            renderer?.playbackRate=speed
            output.draw(width,height,quality.scale) { w,h ->
                renderer?.render(w,h,state,calm,mapScale,maxOf(width,detailWidth),maxOf(height,detailHeight))
            }
            main.removeCallbacks(blendFrame)
            if (renderer?.blending==true) main.postDelayed(blendFrame,quality.frameIntervalMs)
            if(renderer?.mapAvailable==true && firstFrame) { firstFrame=false;main.post { if (!retired) onReady(true) } }
            val thermal=android.os.Build.VERSION.SDK_INT>=29 && power.currentThermalStatus>=android.os.PowerManager.THERMAL_STATUS_MODERATE
            quality.observe((System.nanoTime()-started)/1_000_000.0,thermal,power.isPowerSaveMode)
            if (++qualityFrames % 60 == 0) main.post { qualityStatus("${quality.mode.label} · 해상도 ${(quality.scale*100).toInt()}%${if (thermal) " · 발열로 품질 조절 중" else ""}") }
        }
        catch(e:Exception) { renderer?.release();renderer=null; main.post { if (!retired) onError(e.message ?: "3D rendering failed") } }
    }
    fun release() {
        if (released) return
        released=true
        main.removeCallbacks(blendFrame)
        output.release()
        renderer?.release()
        renderer=null
        streets?.close()
        streets=null
    }
}

/** Coalesce updates to 30 fps, retaining the final seek even when playback stops. */
private class FrameRequest(private val surface: GLSurfaceView, private val interval: () -> Long) :
    android.view.Choreographer.FrameCallback {
    private val clock = android.view.Choreographer.getInstance()
    private val cadence = com.traveler.feature.video.FrameCadence()
    private var pending = false
    fun request() {
        if (!pending) {
            pending = true
            clock.postFrameCallback(this)
        }
    }
    override fun doFrame(frameTimeNanos: Long) {
        if (!pending) return
        if (!cadence.due(frameTimeNanos, if (interval() >= 50L) 20 else 30)) {
            clock.postFrameCallback(this)
            return
        }
        pending = false
        surface.requestRender()
    }
    fun cancel() {
        clock.removeFrameCallback(this)
        pending = false
    }
}
