package com.traveler.feature.map

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.story.TravelStoryTimeline
import com.traveler.core.model.*
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.video.*
import org.junit.Test
import org.junit.Assert.assertTrue
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.*
import com.traveler.feature.map.threed.*
import android.opengl.EGL14
import android.opengl.GLES20

class ChartAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val dest get()=File(context.getExternalFilesDir(null),"chart-results").apply { mkdirs() }

    @Test fun checkCatalog() {
        val catalog=ChartStore.catalog(context)
        check(catalog.size==256 && catalog.keys== (0..255).toSet())
        check(catalog.values.sumOf { it.size }==41727374)
        check(catalog.all { permittedReleaseUri(java.net.URI(it.value.url)) })
    }

    @Test fun shorelineMasks() {
        val cases=listOf("bay" to GeoPoint(37.8,-122.42),"island" to GeoPoint(33.38,126.55),
            "alps" to GeoPoint(46.42,6.42),"canyon" to GeoPoint(36.1,-112.1),
            "amazon" to GeoPoint(-3.14,-60.0),"delta" to GeoPoint(22.4,89.7),
            "dateline" to GeoPoint(-16.67,179.98),"polar" to GeoPoint(69.66,18.95))
        val folder=File(context.getExternalFilesDir(null),"chart-input")
        // The independent regional release is supplied only by the offline QA harness.
        val expected=InstrumentationRegistry.getArguments().getString("chartFixtures")=="yes"
        if (!expected) {
            org.junit.Assume.assumeTrue(folder.isDirectory)
        }
        val regions=folder.listFiles().orEmpty().filter { it.extension=="mtc" }.associate {
            val id=it.nameWithoutExtension.substringAfter('-').toInt()
            val spec=ChartStore.catalog(context).getValue(id)
            val bytes=ChartStore.validate(spec,it.readBytes())
            id to ChartRegion(ByteBuffer.wrap(bytes),id)
        }
        check(regions.isNotEmpty())
        val layer=ChartLayer(regions)
        val w=480
        val h=320
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap)
        val pixels=IntArray(w*h)
        val summary=File(dest,"boundaries.csv")
        summary.printWriter().use { out ->
            out.println("fixture,theme,waterPixels,landPixels,interiorDifferences")
            for((name,p) in cases) {
                val (cx,cy)=ChartRoute.xy(p)
                val scale=144000.0
                var reference:IntArray?=null
                for (theme in JourneyTheme.entries) {
                    bitmap.eraseColor(Color.TRANSPARENT)
                    val cover=layer.draw(c,cx/16-w/2/scale,cy/16-h/2/scale,scale,scale,theme.land,theme.water,null)
                    check(cover==1f) { "Missing cell in $name" }
                    bitmap.getPixels(pixels,0,w,0,0,w,h)
                    val mask=IntArray(pixels.size) { j->
                        check(Color.alpha(pixels[j])==255)
                        when(pixels[j]) { theme.land->1;theme.water->2;else->0 }
                    }
                    if (name=="bay") {
                        // Dry land spans two synthetic tile cuts east of the bay.
                        check((365..452).all { x -> (198..205).all { y -> mask[y*w+x]==1 } })
                        check((267..273).all { x -> (66..90).all { y -> mask[y*w+x]==1 } })
                    }
                    val ref=reference ?: mask.also { reference=it }
                    val diff=mask.indices.count { mask[it]*ref[it]==2 }
                    check(diff==0)
                    if(name=="island" || name=="bay") check(1 in mask && 2 in mask)
                    out.println("$name,${theme.id},${mask.count{it==2}},${mask.count{it==1}},$diff")
                    File(dest,"$name-${theme.id}.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                }
            }
        }
        bitmap.recycle()
    }

    @Test fun liveScaleChanges() {
        val trip=CanyonDemo.trip()
        val items=trip.days.single().items
        val model=TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val timeline=TravelStoryTimeline.build(model)
        val start=(timeline.titleCard?.durationSeconds ?: 0f)+.1f
        val w=480
        val h=320
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(w*h)
        val summary=File(dest,"motion.csv")
        val primed=InstrumentationRegistry.getArguments().getString("prime")=="1"
        val begin=System.nanoTime()
        if (primed) kotlinx.coroutines.runBlocking {
            com.traveler.feature.map.renderer.EarthSurface.prime(context,model,com.traveler.feature.map.JourneyTheme.ORIGINAL)
        }
        val prepareMs=(System.nanoTime()-begin)/1e6
        val heapStart=Runtime.getRuntime().let { it.totalMemory()-it.freeMemory() }
        val nativeStart=android.os.Debug.getNativeHeapAllocatedSize()
        val initStart=System.nanoTime()
        var startup=""
        var readyFrame = -1
        var readyMs = -1.0
        withPbuffer(w,h) {
            val eglReady=System.nanoTime()
            val scene=SceneGeometry(model,timeline,emptyList())
            val session=StreetMapSession(context,network=true,vectorOnly=true)
            session.setActive(false)
            val capture=InstrumentationRegistry.getArguments().getString("capture")=="1"
            val renderer=TravelGlRenderer(context,scene,session,asyncMaps=!capture)
            val profile=InstrumentationRegistry.getArguments().getString("profile")=="1"
            val trace=StringBuilder()
            var frame="init"
            var last=System.nanoTime()
            if (profile) renderer.probe={ label ->
                GLES20.glFinish()
                val now=System.nanoTime()
                trace.appendLine("$frame,$label,${(now-last)/1e6}")
                last=now
            }
            val sceneReady=System.nanoTime()
            renderer.initialize()
            renderer.probe?.invoke("init")
            val target=PlaybackTarget()
            val rgba=ByteBuffer.allocateDirect(w*h*4)
            val initReady=System.nanoTime()
            try {
                summary.printWriter().use { out ->
                    out.println("rate,frame,scale,distinctSamples,ms")
                    for(rate in listOf(1,4,8)) for(i in 0 until 36) {
                        val time=(start+i*rate/30f).coerceAtMost(timeline.totalStoryDurationSeconds-.05f)
                        val state=timeline.evaluate(time/timeline.totalStoryDurationSeconds)
                        val scale=listOf(1f,.85f,.65f,.5f,.75f,1f)[i/6]
                        val then=System.nanoTime()
                        if (profile) { frame="$rate-$i";last=then }
                        renderer.playbackRate=rate.toFloat()
                        target.draw(w,h,scale) { width0,height0 ->
                            renderer.render(width0,height0,state,true,1.0,w,h)
                        }
                        // Submission may return before the GPU is done. Do not add a fence here.
                        val drawn=if (i==0 && rate==1) System.nanoTime() else 0L
                        renderer.probe?.invoke("draw")
                        rgba.rewind()
                        GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,rgba)
                        renderer.probe?.invoke("read")
                        check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                        rgba.rewind()
                        bitmap.copyPixelsFromBuffer(rgba)
                        bitmap.getPixels(pixels,0,w,0,0,w,h)
                        val unique=(pixels.indices step 317).map { pixels[it] }.distinct().size
                        val sampled=System.nanoTime()
                        if (readyFrame<0 && renderer.mapFrameReady) {
                            readyFrame = listOf(1,4,8).indexOf(rate)*36+i
                            readyMs = (sampled-initStart)/1e6
                        }
                        out.println("$rate,$i,$scale,$unique,${(sampled-then)/1e6}")
                        if (i==0 && rate==1) {
                            startup="primeMs,eglMs,sceneMs,rendererMs,setupMs,drawMs,sampleMs,firstMs,setupPlusFirstMs,detailFrame,detailElapsedMs\n" +
                                listOf(prepareMs,(eglReady-initStart)/1e6,(sceneReady-eglReady)/1e6,
                                    (initReady-sceneReady)/1e6,(initReady-initStart)/1e6,(drawn-then)/1e6,
                                    (sampled-drawn)/1e6,(sampled-then)/1e6,((initReady-initStart)+(sampled-then))/1e6)
                                    .joinToString(",")
                            val delta=Runtime.getRuntime().let { it.totalMemory()-it.freeMemory() }-heapStart
                            val nativeDelta=android.os.Debug.getNativeHeapAllocatedSize()-nativeStart
                            File(dest,"heap.txt").writeText("primed=$primed prepareMs=$prepareMs heapDelta=$delta nativeDelta=$nativeDelta")
                        }
                        if (capture && i in listOf(0,7,15,21,25,35)) File(dest,"frame-$rate-$i.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                        check(unique>3) { "Empty frame $i at $rate" }
                    }
                }
            } finally {
                bitmap.recycle()
                if (profile) File(dest,"profile.csv").writeText(trace.toString())
                target.release()
                renderer.release()
                check(GLES20.glGetError() == GLES20.GL_NO_ERROR)
            }
        }
        File(dest,"startup.csv").writeText("$startup,$readyFrame,$readyMs")
        // A fast context-only globe is not a completed map. Require detailed coverage
        // during the first, normal-speed segment before accepting faster frame times.
        check(readyFrame in 0..35) { "Full detail missed the normal-speed segment: $readyFrame" }
    }

    @Test fun closeRecreateSeekAndRecoverFullDetail() {
        val trip=CanyonDemo.trip()
        val items=trip.days.single().items
        val model=TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val timeline=TravelStoryTimeline.build(model)
        val start=(timeline.titleCard?.durationSeconds ?: 0f)+.1f
        val w=480
        val h=320
        val initial=timeline.evaluate(start/timeline.totalStoryDurationSeconds)
        fun pass(prime: Boolean, cancel: Boolean): ByteArray {
            val pixels = ByteBuffer.allocateDirect(w*h*4)
            withPbuffer(w,h) {
                val scene=SceneGeometry(model,timeline,emptyList())
                val session=StreetMapSession(context,network=true,vectorOnly=true)
                session.setActive(false)
                val renderer=TravelGlRenderer(context,scene,session,asyncMaps=true)
                renderer.primeAtlas=prime
                try {
                    renderer.initialize()
                    fun frame() {
                        renderer.render(w,h,initial,true,1.0,w,h)
                        pixels.rewind()
                        GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,pixels)
                        check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                        check((0 until w*h step 317).map { pixels.getInt(4*it) }.distinct().size>3)
                    }
                    frame()
                    if (cancel) {
                        renderer.stopAtlas()
                    } else {
                        val until=System.nanoTime()+15_000_000_000L
                        while (!renderer.mapFrameReady && System.nanoTime()<until) {
                            Thread.sleep(16)
                            frame()
                        }
                        check(renderer.mapAvailable && renderer.mapFrameReady)
                        if (!prime) for (speed in listOf(8,4,1)) {
                            renderer.playbackRate=speed.toFloat()
                            renderer.render(w,h,timeline.evaluate(speed/10f),true,1.0,w,h)
                            check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                        }
                    }
                } finally { renderer.release() }
                check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
            }
            pixels.rewind()
            return ByteArray(pixels.capacity()).also { pixels.get(it) }
        }
        pass(prime=false,cancel=true)
        val async=pass(prime=false,cancel=false)
        val sync=pass(prime=true,cancel=false)
        org.junit.Assert.assertArrayEquals(sync,async)
    }

    /** The ordinary scale test uses an empty scene. Exercise the real 3D height grids too.
     * -e grids cached requires the complete, locally prepared demo corridor. Never downloads. */
    @Test fun terrainCorridor() {
        val args=InstrumentationRegistry.getArguments()
        val cached=args.getString("grids")=="cached"
        val capture=args.getString("capture")=="1"
        val w=if(capture) 1600 else 640
        val h=if(capture) 720 else 288
        val items=CanyonDemo.trip().days.single().items
        val model=TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val timeline=TravelStoryTimeline.build(model)
        val packs=kotlinx.coroutines.runBlocking {
            if(cached) com.traveler.core.terrain.JourneyTerrain.load(context,model)
            else listOf(context.assets.open("terrain/grand_canyon.terrain.json").use {
                com.traveler.core.terrain.TerrainPack.read(it)
            })
        }
        if(cached) check(packs.size==com.traveler.core.terrain.TerrainTilePlanner.plan(model).tiles.size && packs.size>12)
        val scene=SceneGeometry(model,timeline,packs)
        val dir=FilmDirection(timeline,null)
        val duration=timeline.totalStoryDurationSeconds
        val rgba=ByteBuffer.allocateDirect(w*h*4)
        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(w*h)
        File(dest,"corridor.csv").printWriter().use { log ->
            log.println("mode,frame,t,grids,ms")
            for (film in listOf(false,true)) withPbuffer(w,h) {
                val mode=if(film) "film" else "play"
                val session=StreetMapSession(context,network=false,vectorOnly=true)
                val renderer=TravelGlRenderer(context,scene,session,asyncMaps=!film)
                renderer.filmExport=film
                val flight=if(!film) null else FilmFlight(scene,w,h,30,ceil(duration*30).toInt(),
                    { timeline.evaluateAtStoryTime(it.coerceIn(0f,duration)) },dir::shot,{})
                renderer.flight=flight
                try {
                    renderer.initialize()
                    fun draw(t:Float):Double {
                        val state=timeline.evaluate(t)
                        if(film) {
                            renderer.flightIndex=flight!!.index(t*duration)
                            renderer.filmShot=dir.shot(state,t*duration)
                        }
                        val start=System.nanoTime()
                        renderer.render(w,h,state,true,1.0,w,h)
                        rgba.rewind()
                        GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,rgba)
                        val ms=(System.nanoTime()-start)/1e6
                        check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                        check((0 until w*h step 7919).map { rgba.getInt(it*4) }.distinct().size>3)
                        return ms
                    }
                    fun ready(t:Float) {
                        val end=System.nanoTime()+15_000_000_000L
                        while(!renderer.mapFrameReady && System.nanoTime()<end) { Thread.sleep(16);draw(t) }
                        check(renderer.mapFrameReady)
                    }
                    val count=if(capture) 5 else if(args.getString("sweep")=="1") 72 else 8
                    draw(.30f)
                    ready(.30f)
                    repeat(count) { i ->
                        val t=if(capture) listOf(.30f,.40f,.48f,.6f,.7f)[i] else .30f+.4f*i/(count-1)
                        val elapsed=draw(t)
                        log.println("$mode,$i,$t,${packs.size},$elapsed")
                        if (capture) {
                            ready(t)
                            Thread.sleep(350)
                            draw(t)
                            val matrix=renderer.javaClass.getDeclaredField("matrix").apply { isAccessible=true }.get(renderer) as FloatArray
                            File(dest,"$mode$i.txt").writeText(matrix.joinToString(","))
                            rgba.rewind()
                            image.copyPixelsFromBuffer(rgba)
                            image.getPixels(pixels,0,w,0,0,w,h)
                            image.setPixels(pixels,(h-1)*w,-w,0,0,w,h)
                            File(dest,"$mode$i.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                        }
                    }
                } finally { renderer.release() }
            }
        }
        image.recycle()
    }

    /** Offline regional drive with no saved visits to prop up the label count. */
    @Test fun streetAndTerrain() = renderRoutes(streets=true)
    @Test fun regionalDrive() = renderRoutes(streets=false)

    private fun renderRoutes(streets:Boolean) {
        val w=540
        val h=1158
        val harbor=streets && InstrumentationRegistry.getArguments().getString("harbor")=="true"
        val paths=if(harbor) listOf(.04,.05) else if(streets) listOf(.02,.03,3.0) else listOf(1.5,3.0,4.7)
        val rgba=ByteBuffer.allocateDirect(w*h*4)
        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(w*h)
        val out=File(context.getExternalFilesDir(null),if(streets)"street-scale" else "regional").apply { mkdirs() }
        val args=InstrumentationRegistry.getArguments()
        val audit=streets || InstrumentationRegistry.getArguments().getString("auditLabels")=="true"
        val fixed=if(streets) args.getString("liveStreets")!="true" else args.getString("fixedMaps")=="true"
        // Optional uncompressed captures for the independent channel-error check.
        val raw = if (fixed && audit && args.getString("rawFrames")=="true")
            File(context.getExternalFilesDir(null),"fixed-rgba").apply { mkdirs() } else null
        val profile=args.getString("profileLabels")=="true"
        val legacy=context.packageManager.getPackageInfo(context.packageName,0).versionName=="20.0.0"
        if (audit) File(out,"names.tsv").writeText("")
        File(out,"regional.csv").printWriter().use { log ->
            log.println("extent,frame,count,ms,rgba,labels,rasters,labelUs,cpuUs,mapUs,uploadUs,mipUs,drawUs,readUs")
            for (extent in paths) withPbuffer(w,h) {
                val points=List(101) {
                    val u=it/100.0-.5
                    when (extent) {
                        .04 -> GeoPoint(40.6892+.018*u,-74.0445+.014*u)
                        .05 -> GeoPoint(40.6892+.07*u,-74.0445+.06*u)
                        .02 -> GeoPoint(40.759+.012*u,-73.984+.0088*u)
                        .03 -> GeoPoint(37.5665+.0007*u,126.978+.013*u)
                        else -> GeoPoint(42.99+.04*cos(it*.09),-76.83+extent*u)
                    }
                }
                // Compare the two street fixtures in local daylight. Keep the
                // regional benchmark at its original timestamp for continuity.
                val startMs=when(extent) { .02,.04,.05 -> 54_000_000L; .03 -> 7_200_000L; else -> 1_000_000L }
                val seg=MovementSegment("regional",startMs,startMs+9_000_000L,points.first(),points.last(),
                    simplifiedPoints=points,distanceMeters=com.traveler.core.common.geo.GeodesicUtils.pathDistanceMeters(points),
                    durationMillis=9000000L,transport=TransportPrediction(if(extent==.05) TransportMode.CAR else if(extent<1)TransportMode.WALK else TransportMode.CAR,1f,"test"),
                    geometryProvenance=GeometryProvenance.OBSERVED)
                val model=TravelMapRenderModel(emptyList(), listOf(seg))
                model.regionalNames=RegionalNames(PlaceAtlas.load(context),emptyList())
                val timeline=TravelStoryTimeline.build(model)
                val scene=SceneGeometry(model,timeline,emptyList())
                val renderer=TravelGlRenderer(context,scene,StreetMapSession(context,network=streets && !fixed,vectorOnly=true).apply { setActive(false) },asyncMaps=!fixed)
                try {
                    renderer.initialize()
                    var startLabels=0L
                    var startCpu=0L
                    var labelUs=0L
                    var cpuUs=0L
                    // Sample separately from normal timings. GL work can complete on readback.
                    var frameStart=0L
                    var uploadEnd=0L
                    var mipStart=0L
                    var mipUs=0L
                    var cameraEnd=0L
                    if (profile) renderer.probe={ phase ->
                        when (phase) {
                            "upload" -> uploadEnd=System.nanoTime()
                            "beforeMip" -> mipStart=System.nanoTime()
                            "afterMip" -> if (mipStart!=0L) mipUs=(System.nanoTime()-mipStart)/1000
                            "cameraMap" -> cameraEnd=System.nanoTime()
                        }
                        if (phase=="ribbons") {
                            startLabels=System.nanoTime()
                            startCpu=android.os.Debug.threadCpuTimeNanos()
                        } else if (phase=="labels") {
                            cpuUs=(android.os.Debug.threadCpuTimeNanos()-startCpu)/1000
                            labelUs=(System.nanoTime()-startLabels)/1000
                        }
                    }
                    val frames=(0..300).map { timeline.evaluate(it/300f) }.filter { it.currentSegment!=null }
                    check(frames.size>30)
                    repeat(36) { i ->
                        if(streets && !fixed) Thread.sleep(75)
                        val state=frames[(frames.size*(.28+i*.012)).toInt()]
                        uploadEnd=0L
                        mipStart=0L
                        mipUs=0L
                        val start=System.nanoTime()
                        frameStart=start
                        renderer.render(w,h,state,true)
                        if(harbor && fixed && extent==.04 && i in listOf(9,18,27)) {
                            check(renderer.hasCompleteDetail) { "Harbor lost full-frame street coverage at $i" }
                        }
                        val drawEnd=if (profile) System.nanoTime() else start
                        rgba.rewind()
                        GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,rgba)
                        val ms=(System.nanoTime()-start)/1e6
                        check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                        val layer=renderer.javaClass.getDeclaredField("placeLayer").apply { isAccessible=true }.get(renderer)
                        val labels=layer.javaClass.getDeclaredField("type").apply { isAccessible=true }.get(layer) as MapLettering
                        val n=labels.visibleNames.size
                        if (audit) File(out,"names.tsv").appendText(
                            "$extent\t$i\t" + labels.visibleNames.sorted().joinToString("|") + "\n")
                        check(n>0 || legacy || extent<1.0) { "No place labels on drive $extent at frame $i" }
                        val hash=if (audit) java.util.zip.CRC32().apply { rgba.rewind(); update(rgba) }.value else 0L
                        if (raw != null) File(raw,"$extent-$i.rgba").outputStream().use { file ->
                            rgba.rewind()
                            while (rgba.hasRemaining()) check(file.channel.write(rgba)>0)
                        }
                        val signature=if (audit) java.util.zip.CRC32().apply {
                            update(labels.visibleNames.joinToString("|").toByteArray())
                        }.value else 0L
                        log.println("$extent,$i,$n,$ms,$hash,$signature,${labels.rasterizedCount},$labelUs,$cpuUs," +
                            "${(cameraEnd-frameStart).coerceAtLeast(0L)/1000},${(uploadEnd-frameStart).coerceAtLeast(0L)/1000},$mipUs," +
                            "${(drawEnd-start)/1000},${if (profile) (ms*1000).toLong()-(drawEnd-start)/1000 else 0}")
                        if (i in listOf(9,18,27)) {
                            rgba.rewind()
                            image.copyPixelsFromBuffer(rgba)
                            image.getPixels(pixels,0,w,0,0,w,h)
                            image.setPixels(pixels,(h-1)*w,-w,0,0,w,h)
                            File(out,"region-$extent-$i.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                        }
                    }
                } finally { renderer.release() }
            }
        }
        image.recycle()
    }

    private fun withPbuffer(w: Int, h: Int, draw: () -> Unit) {
        val display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        assertTrue(EGL14.eglInitialize(display,IntArray(2),0,IntArray(2),1))
        val configs=arrayOfNulls<android.opengl.EGLConfig>(1)
        val attrs=intArrayOf(EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,
            EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_DEPTH_SIZE,16,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_NONE)
        assertTrue(EGL14.eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val egl=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
        val width=w;val height=h
        val surface=EGL14.eglCreatePbufferSurface(display,configs[0],
            intArrayOf(EGL14.EGL_WIDTH,width,EGL14.EGL_HEIGHT,height,EGL14.EGL_NONE),0)
        assertTrue(EGL14.eglMakeCurrent(display,surface,surface,egl))
        try { draw() } finally {
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display,surface); EGL14.eglDestroyContext(display,egl); EGL14.eglTerminate(display)
        }
    }
}
