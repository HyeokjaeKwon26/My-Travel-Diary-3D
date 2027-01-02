package com.traveler.feature.map.threed

import android.content.Context
import com.traveler.feature.map.environment.DetailZoom
import com.traveler.feature.map.environment.PrecisionAtlas
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.MapSymbols
import android.graphics.BitmapFactory
import android.opengl.GLES20 as GL
import android.opengl.GLUtils
import android.opengl.Matrix
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.common.geo.WorldPoint
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.renderer.BundledBasemapCache
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.*

/** The same renderer runs on GLSurfaceView and the video encoder EGL surface. */
class TravelGlRenderer(private val context: Context, val scene: SceneGeometry,
                       val streets:StreetMapSession=StreetMapSession(context),
                       private val asyncMaps:Boolean=false,private val onMapReady:()->Unit={}) {
    // Set only by the offline encoder. Interactive map rendering keeps its own style.
    internal var sources: com.traveler.feature.map.MapSources? = null
    internal var sourceFootprint: com.traveler.feature.map.SourceFootprint? = null
    private var previousStreets = false
    private val lighting=com.traveler.feature.video.LightTrack(scene.timeline)
    private var overviewStreets = false
    internal var diary: com.traveler.feature.map.DiaryJourney? = null
    internal var ecology: com.traveler.feature.map.environment.Ecology? = null
    private var paintedEcology: com.traveler.feature.map.environment.Ecology? = null
    internal var probe: ((String)->Unit)? = null
    internal var primeAtlas = false
    internal var theme = JourneyTheme.ORIGINAL
    private var symbolTexture = 0
    private var placeLayer: GlLettering? = null
    private var grove: UprightGrove? = null
    private val landmarks by lazy {
        scene.model.visits.map { EarthGeometry.position(it.location,scene.ground(it.location) ?: 0.0) }
    }
    internal var filmExport = false
    internal var aerial = false
    internal var smallPreview = false
    internal var flight: FilmFlight? = null
    internal var flightIndex = 0
    private var plannedRun: FilmFlight.Run? = null
    // The encoder knows the exact next window. Only one CPU atlas can be in flight.
    // GL uploads remain on the render thread and always wait for the matching request.
    private var aheadPainter: java.util.concurrent.ExecutorService? = null
    private var upcoming: java.util.concurrent.Future<MapAtlas>? = null
    private inline fun <T> traceMap(name:String, block:()->T):T {
        if (android.os.Build.VERSION.SDK_INT >= 29 && !android.os.Trace.isEnabled()) return block()
        android.os.Trace.beginSection(name)
        return try { block() } finally { android.os.Trace.endSection() }
    }
    private fun prepared(request: AtlasRequest): MapAtlas {
        val future = upcoming
        if (future != null) {
            upcoming = null
            val ready = traceMap("Diary.awaitAtlas") { future.get() }
            if (ready.request == request) return ready
            atlasPainter.recycle(ready.bitmap)
        }
        return traceMap("Diary.rasterize") { atlasPainter.prepare(request) }
    }
    private fun forecastFilm(run: FilmFlight.Run) {
        if (asyncMaps || !filmExport || upcoming != null || Runtime.getRuntime().maxMemory() < 192L*1024*1024) return
        val next = flight?.next(run) ?: return
        val tiles = if (next.level < 0) emptySet() else streets.cached(next.plan()).tiles.toSet()
        val request = AtlasRequest(next.window,tiles,0L,ecology)
        val worker = aheadPainter ?: java.util.concurrent.Executors.newSingleThreadExecutor { job ->
            Thread(job, "film-next-map").apply { isDaemon=true }
        }.also { aheadPainter=it }
        upcoming=worker.submit<MapAtlas> { traceMap("Diary.nextMap") { atlasPainter.prepare(request) } }
    }
    private var plannedTiles = StreetTilePlan(emptyList(),0)
    internal var filmShot: com.traveler.feature.video.FilmShot? = null
    private var filmUniform = 0
    private var landUniform = 0
    private var waterUniform = 0
    private var program = 0
    private var texture = 0
    internal var motionMode = MapMotion.BALANCED
    internal var playbackRate = 0f
    internal var blending = false
        private set
    private var transitionStart=0L
    private var nextPrediction=0L
    private var forecast: OfflineMapDrape.Window?=null
    private var previousWindow: OfflineMapDrape.Window?=null
    private var lastWindow: OfflineMapDrape.Window?=null
    // The spare texture is two updates old. Track the contents by actual GL name.
    private val resident = HashMap<Int,AtlasRequest>()
    private val pixelsByTexture=HashMap<Int,List<com.traveler.feature.map.environment.GeoDetail.Stroke>>()
    private var geoRevision = 0L
    private var lastContent=emptySet<StreetTile>()
    private var lastRequest: AtlasRequest?=null
    private val stableZoom=StableZoom()
    // A whole-region overview stays resident through a local-to-airborne zoom.
    private var overviewTexture=0
    private var overviewUniform=0
    private var overviewBounds=0
    private var coverageUniform=0
    private var overviewWindow:OfflineMapDrape.Window?=null
    private var previousUniform=0
    private var blendUniform=0
    private var spareTexture=0
    private var spareAllocated=false
    // One reusable, GL-thread-owned staging surface for small atlas updates.
    // texSubImage2D consumes the pixels before returning. No atlas ownership escapes.
    private var patchBuffer: android.graphics.Bitmap? = null
    private val patchCanvas=android.graphics.Canvas()
    private val patchPaint=android.graphics.Paint().apply {
        xfermode=android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC)
    }
    private fun uploadPatch(source:android.graphics.Bitmap, bounds:android.graphics.Rect) {
        val w=bounds.width()
        val h=bounds.height()
        val bytes=w*h*4
        if(bytes>4*1024*1024) {
            val image=android.graphics.Bitmap.createBitmap(source,bounds.left,bounds.top,w,h)
            try { GLUtils.texSubImage2D(GL.GL_TEXTURE_2D,0,bounds.left,bounds.top,image) }
            finally { if(image!==source) image.recycle() }
            return
        }
        val staging=patchBuffer?.takeIf { it.allocationByteCount>=bytes }?.apply {
            if(width!=w || height!=h) reconfigure(w,h,android.graphics.Bitmap.Config.ARGB_8888)
        } ?: run {
            patchBuffer?.recycle()
            android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888).also { patchBuffer=it }
        }
        patchCanvas.setBitmap(staging)
        try { patchCanvas.drawBitmap(source,bounds,android.graphics.Rect(0,0,w,h),patchPaint) }
        finally { patchCanvas.setBitmap(null) }
        GLUtils.texSubImage2D(GL.GL_TEXTURE_2D,0,bounds.left,bounds.top,staging)
    }

    private var detailTexture=0
    private var detailTransform=0
    private var detailId=0L
    internal var hasCompleteDetail=false
        private set
    private var detailLayers:List<PrecisionAtlas.Surface> = emptyList()
    private var mapTexture = 0
    private var mapWindow: OfflineMapDrape.Window? = null
    private lateinit var atlasPainter:MapAtlasPainter
    @Volatile private var atlasWorker:MapAtlasWorker?=null
    // Worker.close coalesces repeated calls and cleans up behind any outstanding canvas work.
    fun stopAtlas() { atlasWorker?.close() }
    private var requestedWindow:OfflineMapDrape.Window?=null
    private var textureAllocated=false
    private var mapRevision=-1L
    private var paintedTiles=emptySet<StreetTile>()
    @Volatile var mapAvailable=false;private set
    @Volatile var mapFrameReady=false;private set
    private var localBase: FloatBuffer? = null
    private var mapBoundsUniform = 0
    private var mapTextureUniform = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val matrix = FloatArray(16)
    private data class Mesh(val data: FloatBuffer, val count: Int)
    private val globeGrid = SurfaceGrid(64, 128)
    private val mapGrid = SurfaceGrid(64, 64)
    private var world: FloatBuffer? = null
    private val terrain = TerrainSurface(scene)
    private var routes = emptyList<Mesh>()
    private val ribbonVisibility = scene.routes.map { RibbonVisibility(it.xyz) }
    private val roadMesh = ToyVehicle.RoadMesh()
    private val vehicleBuffer = ByteBuffer.allocateDirect(16384 * 36).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var positionAttribute=0; private var colorAttribute=0; private var uvAttribute=0
    private var matrixUniform=0; private var textureUniform=0; private var useTextureUniform=0; private var alphaUniform=0

    // Keep text and small colored meshes independent of the terrain program. Otherwise
    // some drivers compile the entire atlas shader for a new blend/depth combination
    // on the first label, contact shadow, or vehicle, well after playback starts.
    private inner class SimplePass(private val sprite: Boolean) {
        private val id: Int
        private val pos: Int
        private val attr: Int
        private val transform: Int
        init {
            val vertex = if (sprite) """
                attribute vec3 p; attribute vec2 uv; varying mediump vec2 st; varying mediump float alpha;
                void main(){ gl_Position=vec4(p.xy,0.,1.0); st=uv; alpha=p.z; }
            """ else """
                attribute vec3 p; attribute vec4 color; uniform mat4 view; varying mediump vec4 tint;
                void main(){ gl_Position=view*vec4(p,1.0); tint=color; }
            """
            val fragment = if (sprite) """
                precision mediump float; varying mediump vec2 st; uniform sampler2D label; varying mediump float alpha;
                void main(){ gl_FragColor=texture2D(label,st)*alpha; }
            """ else """
                precision mediump float; varying mediump vec4 tint;
                void main(){ gl_FragColor=tint; }
            """
            val vs = shader(GL.GL_VERTEX_SHADER,vertex)
            val fs = shader(GL.GL_FRAGMENT_SHADER,fragment)
            id = GL.glCreateProgram()
            GL.glAttachShader(id,vs)
            GL.glAttachShader(id,fs)
            GL.glLinkProgram(id)
            GL.glDeleteShader(vs)
            GL.glDeleteShader(fs)
            val ok = IntArray(1)
            GL.glGetProgramiv(id,GL.GL_LINK_STATUS,ok,0)
            check(ok[0]!=0) { GL.glGetProgramInfoLog(id) }
            pos = GL.glGetAttribLocation(id,"p")
            attr = GL.glGetAttribLocation(id,if(sprite) "uv" else "color")
            transform = GL.glGetUniformLocation(id,if(sprite) "label" else "view")
        }
        private val stream = IntArray(1)
        fun draw(data: FloatBuffer,count: Int,mode: Int, labels: IntArray? = null) {
            GL.glUseProgram(id)
            if (sprite) GL.glUniform1i(transform,0)
            else GL.glUniformMatrix4fv(transform,1,false,matrix,0)
            GL.glEnableVertexAttribArray(pos)
            GL.glEnableVertexAttribArray(attr)
            data.position(0)
            if (labels == null) {
                GL.glVertexAttribPointer(pos,3,GL.GL_FLOAT,false,36,data)
                data.position(if (sprite) 7 else 3)
                GL.glVertexAttribPointer(attr,if (sprite) 2 else 4,GL.GL_FLOAT,false,36,data)
                GL.glDrawArrays(mode,0,count)
            } else {
                // Submit all XY/Z/UV data once. No client-side attribute copies per label.
                // Quads use a fixed capacity for MAX_LABELS. Reuse the allocation
                // across frames and upload just the active prefix of the buffer.
                val fresh = stream[0] == 0
                if (fresh) GL.glGenBuffers(1,stream,0)
                GL.glBindBuffer(GL.GL_ARRAY_BUFFER,stream[0])
                if (fresh) GL.glBufferData(GL.GL_ARRAY_BUFFER,data.capacity()*4,null,GL.GL_STREAM_DRAW)
                GL.glBufferSubData(GL.GL_ARRAY_BUFFER,0,data.remaining()*4,data)
                GL.glVertexAttribPointer(pos,3,GL.GL_FLOAT,false,20,0)
                GL.glVertexAttribPointer(attr,2,GL.GL_FLOAT,false,20,12)
                for (i in 0 until count) {
                    GL.glBindTexture(GL.GL_TEXTURE_2D,labels[i])
                    GL.glDrawArrays(mode,i*4,4)
                }
                GL.glBindBuffer(GL.GL_ARRAY_BUFFER,0)
            }
            GL.glDisableVertexAttribArray(pos)
            GL.glDisableVertexAttribArray(attr)
        }
        fun release() {
            if (stream[0] != 0) GL.glDeleteBuffers(1,stream,0)
            GL.glDeleteProgram(id)
        }
    }
    private var stampPass: SimplePass? = null
    private var solidPass: SimplePass? = null

    // The route needs neither a map sampler nor a Mercator transform. Using a
    // separate program also avoids recompiling the entire terrain pipeline
    // when polygon offset is first enabled halfway through a journey.
    private var ribbonReady = false
    private var ribbonPass: RibbonPass? = null
    private inner class RibbonPass {
        private val id = GL.glCreateProgram()
        init {
            val vs = shader(GL.GL_VERTEX_SHADER, """
                uniform mat4 uMatrix;
                uniform float uRouteScale;
                attribute vec3 aPosition;
                attribute vec4 aColor;
                attribute vec2 aUv;
                varying mediump vec4 vColor;
                void main() {
                    vec3 p=aPosition+vec3(aUv,aColor.a)*uRouteScale;
                    gl_Position=uMatrix*vec4(p,1.0);
                    vColor=vec4(aColor.rgb,1.0);
                }
            """)
            val fs = shader(GL.GL_FRAGMENT_SHADER, """
                precision mediump float;
                varying mediump vec4 vColor;
                uniform vec4 uFilm, uTrail;
                uniform vec3 uEdge, uAhead;
                uniform float uAlpha;
                const bool styled = ${theme.styled};
                void main() {
                    vec4 c=vColor;
                    // Mesh carries distance fraction and provenance, not a second animation clock.
                    float ahead=step(uTrail.x+.00001,vColor.r);
                    float dash=fract(vColor.b);
                    if((ahead>.5 && dash>(styled ? .32 : .22)) || (vColor.g>.5 && dash>(styled ? .86 : .68))) discard;
                    vec3 edge=mix(vec3(1.0,.96,.87),vec3(.08,.11,.18),uFilm.y);
                    c.rgb=(uFilm.w>.5) ? edge : mix(uTrail.yzw,mix(vec3(.25,.21,.29),vec3(.85,.86,.90),uFilm.y),ahead);
                    if (styled) c.rgb=uFilm.w>.5 ? uEdge : mix(uTrail.yzw,uAhead,ahead);
                    else c.a*=mix(1.0,.58,ahead);
                    gl_FragColor=vec4(c.rgb,c.a*uAlpha);
                }
            """)
            GL.glAttachShader(id, vs)
            GL.glAttachShader(id, fs)
            GL.glLinkProgram(id)
            GL.glDeleteShader(vs)
            GL.glDeleteShader(fs)
            val status = IntArray(1)
            GL.glGetProgramiv(id, GL.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { GL.glGetProgramInfoLog(id) }
        }
        private val position = GL.glGetAttribLocation(id, "aPosition")
        private val color = GL.glGetAttribLocation(id, "aColor")
        private val uv = GL.glGetAttribLocation(id, "aUv")
        private val transform = GL.glGetUniformLocation(id, "uMatrix")
        private val scale = GL.glGetUniformLocation(id, "uRouteScale")
        private val alpha = GL.glGetUniformLocation(id, "uAlpha")
        private val trail = GL.glGetUniformLocation(id, "uTrail")
        private val film = GL.glGetUniformLocation(id, "uFilm")
        private val edge = GL.glGetUniformLocation(id, "uEdge")
        private val ahead = GL.glGetUniformLocation(id, "uAhead")

        fun begin() {
            GL.glUseProgram(id)
            GL.glUniformMatrix4fv(transform, 1, false, matrix, 0)
            if (theme.styled) {
                fun rgb(slot: Int, value: Int) = GL.glUniform3f(slot, ((value shr 16) and 255)/255f,
                    ((value shr 8) and 255)/255f, (value and 255)/255f)
                rgb(edge, theme.casing)
                rgb(ahead, theme.ahead)
            }
        }

        fun draw(data: FloatBuffer, first: Int, count: Int, fraction: Float, gold: Int, dark: Float,
                 opacity: Float, outer: Float, inner: Float) {
            GL.glUniform4f(trail, fraction, ((gold shr 16) and 255)/255f, ((gold shr 8) and 255)/255f, (gold and 255)/255f)
            GL.glEnableVertexAttribArray(position)
            GL.glEnableVertexAttribArray(color)
            GL.glEnableVertexAttribArray(uv)
            data.position(0)
            GL.glVertexAttribPointer(position, 3, GL.GL_FLOAT, false, 36, data)
            data.position(3)
            GL.glVertexAttribPointer(color, 4, GL.GL_FLOAT, false, 36, data)
            data.position(7)
            GL.glVertexAttribPointer(uv, 2, GL.GL_FLOAT, false, 36, data)
            GL.glUniform4f(film, 1f, dark, 0f, 1f)
            GL.glUniform1f(scale, outer)
            GL.glUniform1f(alpha, opacity * .85f)
            GL.glDrawArrays(GL.GL_TRIANGLES, first, count)
            GL.glUniform4f(film, 1f, dark, 0f, 0f)
            GL.glUniform1f(scale, inner)
            GL.glUniform1f(alpha, opacity)
            GL.glDrawArrays(GL.GL_TRIANGLES, first, count)
            GL.glDisableVertexAttribArray(position)
            GL.glDisableVertexAttribArray(color)
            GL.glDisableVertexAttribArray(uv)
        }

        fun release() = GL.glDeleteProgram(id)
    }

    private fun linkPrograms() {
        ribbonReady = false
        ribbonPass = RibbonPass()
        stampPass = SimplePass(true)
        solidPass = SimplePass(false)
        val vs = shader(GL.GL_VERTEX_SHADER,"""
            uniform mat4 uMatrix; attribute vec3 aPosition; attribute vec4 aColor; attribute vec2 aUv;
            uniform mediump float uUseTexture; uniform vec4 uMapBounds;
            uniform vec4 uOverviewBounds;
            varying vec2 vOverview;
            varying vec4 vColor; varying vec2 vUv; varying vec2 vGlobeUv;
            void main(){
                vec3 p=aPosition;
                vColor=uUseTexture==2.0 ? vec4(aColor.rrr,1.0) : aColor; vUv=aUv; vGlobeUv=aUv;
                if(uUseTexture < -1.5) { gl_Position=vec4(aPosition,1.0); vOverview=vec2(-1.0); return; }
                gl_Position=uMatrix*vec4(p,1.0);
                vOverview=vec2(-1.0);
                if(uUseTexture>0.5 && uOverviewBounds.z>0.0) {
                    float dx=aUv.x-uOverviewBounds.x;
                    dx-=floor(dx+0.5);
                    float y=aUv.y;
                    if(uUseTexture>2.5 || uUseTexture<1.5) {
                        float lat=clamp((0.5-y)*3.14159265,-1.484422,1.484422);
                        y=0.5-log(tan(0.78539816+lat*0.5))/6.28318531;
                    }
                    vOverview=vec2(dx,y-uOverviewBounds.y)*uOverviewBounds.z+vec2(0.5);
                }
                if(uUseTexture>2.5){
                    // A continent uses the globe mesh itself. Reproject the local atlas
                    // here instead of stacking two surfaces at nearly identical depth.
                    float dx = aUv.x-uMapBounds.x;
                    dx -= floor(dx+0.5);
                    float lat = clamp((0.5-aUv.y)*3.14159265,-1.484422,1.484422);
                    float y = 0.5-log(tan(0.78539816+lat*0.5))/6.28318531;
                    vUv = vec2(dx,y-uMapBounds.y)*uMapBounds.z;
                } else if(uUseTexture>1.5){
                    float dx=aUv.x-uMapBounds.x;
                    dx-=floor(dx+0.5);
                    vUv=vec2(dx,aUv.y-uMapBounds.y)*uMapBounds.z;
                    float lat=2.0*atan(exp(3.14159265*(1.0-2.0*aUv.y)))-1.57079633;
                    vGlobeUv=vec2(aUv.x,0.5-lat/3.14159265);
                }
            }
        """.trimIndent())
        val fs = shader(GL.GL_FRAGMENT_SHADER,"""
            precision mediump float; varying vec4 vColor; varying vec2 vUv; varying vec2 vGlobeUv;
            uniform sampler2D uTexture; uniform sampler2D uMapTexture;
            varying vec2 vOverview;
            uniform sampler2D uOverview;
            uniform vec2 uCoverage;
            float feather(vec2 uv) {
                vec2 edge=min(uv,vec2(1.0)-uv);
                return smoothstep(0.0,0.13,min(edge.x,edge.y));
            }
            vec4 contextMap() {
                float amount=feather(vOverview);
                vec4 earth=texture2D(uTexture,vGlobeUv);
                if(amount<=0.0) return earth;
                return mix(earth,texture2D(uOverview,vOverview),amount);
            }
            uniform sampler2D uDetail;
            uniform vec4 uDetailTransform;
            uniform sampler2D uPrevious;
            uniform vec4 uBlend;
            uniform float uUseTexture; uniform float uAlpha;
            uniform vec4 uFilm; // active, dark, inverse viewport height, reserved
            uniform vec3 uLand, uWater;
            const bool styled = ${theme.styled};
            const bool pixel = ${theme == JourneyTheme.PIXEL};
            void main(){
                if(styled && uUseTexture < -2.5) {
                    vec4 sprite=texture2D(uTexture,vUv);
                    vec3 haze=mix(vec3(.94,.92,.78),vec3(.32,.42,.52),uFilm.y);
                    sprite.rgb=mix(sprite.rgb,haze*sprite.a,vColor.b*.58);
                    gl_FragColor=sprite*vColor.a;
                    return;
                }
                vec4 c=vColor;
                if(uUseTexture>1.5){
                    bool inside=vUv.x>=0.0 && vUv.x<=1.0 && vUv.y>=0.0 && vUv.y<=1.0;
                    float opacity=(uCoverage.y>0.5) ? feather(vUv)*uCoverage.x : (inside ? 1.0 : 0.0);
                    // Unconditional lookup keeps derivatives valid across the feathered seam.
                    vec4 surface=texture2D(uMapTexture,vUv);
                    if(opacity<1.0) surface=mix(contextMap(),surface,opacity);
                    if(uBlend.w < 1.0) {
                        vec2 prior=vUv*uBlend.z+uBlend.xy;
                        if(prior.x>=0.0 && prior.x<=1.0 && prior.y>=0.0 && prior.y<=1.0)
                            surface=mix(surface,texture2D(uPrevious,prior),(1.0-uBlend.w)*feather(prior)*uCoverage.x);
                    }
                    // One constant weight across the whole frame, including
                    // during a camera dissolve. A partial sheet has zero weight.
                    if(uDetailTransform.w>0.0) {
                        vec2 uv=vUv*uDetailTransform.z+uDetailTransform.xy;
                        vec4 local=texture2D(uDetail,uv);
                        surface=mix(surface,local+(1.0-local.a)*surface,uDetailTransform.w);
                    }
                    c*=surface;
                } else if(uUseTexture>0.5) c*=contextMap();
                if(styled && uUseTexture>1.5) {
                    vec3 raw=c.rgb/max(vec3(.16),vColor.rgb);
                    float shade=clamp((vColor.r-1.0)*1.48+1.0,.54,1.15);
                    if(pixel) shade=floor(shade*8.0+.5)/8.0;
                    float horizon=smoothstep(.42,1.0,gl_FragCoord.y*uFilm.z);
                    vec3 air=mix(vec3(.95,.95,.85),vec3(.52,.63,.70),uFilm.y);
                    c.rgb=mix(raw*shade,air,horizon*(pixel ? .09 : .24));
                } else if(uFilm.x>0.5 && uUseTexture>0.5){
                    // Preserve the earth texture and topographic contrast in the exported film.
                    vec3 raw=c.rgb/max(vec3(.16),vColor.rgb);
                    vec3 lit=raw*clamp(vColor.rgb,vec3(.62),vec3(1.18));
                    vec3 dusk=lit*vec3(.54,.62,.75)+vec3(.015,.029,.04);
                    float haze=smoothstep(.54,1.0,gl_FragCoord.y*uFilm.z);
                    c.rgb=mix(mix(lit,dusk,uFilm.y),mix(uLand,uWater,.47),.18*haze);
                }
                gl_FragColor=vec4(c.rgb,c.a*uAlpha);
            }
        """.trimIndent())
        program=GL.glCreateProgram(); GL.glAttachShader(program,vs); GL.glAttachShader(program,fs); GL.glLinkProgram(program)
        val status=IntArray(1); GL.glGetProgramiv(program,GL.GL_LINK_STATUS,status,0)
        check(status[0]!=0) { GL.glGetProgramInfoLog(program) }
        GL.glDeleteShader(vs); GL.glDeleteShader(fs)
        positionAttribute=GL.glGetAttribLocation(program,"aPosition"); colorAttribute=GL.glGetAttribLocation(program,"aColor")
        uvAttribute=GL.glGetAttribLocation(program,"aUv"); matrixUniform=GL.glGetUniformLocation(program,"uMatrix")
        textureUniform=GL.glGetUniformLocation(program,"uTexture"); useTextureUniform=GL.glGetUniformLocation(program,"uUseTexture")
        alphaUniform=GL.glGetUniformLocation(program,"uAlpha")
        mapBoundsUniform=GL.glGetUniformLocation(program,"uMapBounds")
        mapTextureUniform=GL.glGetUniformLocation(program,"uMapTexture")
        overviewUniform=GL.glGetUniformLocation(program,"uOverview")
        overviewBounds=GL.glGetUniformLocation(program,"uOverviewBounds")
        coverageUniform=GL.glGetUniformLocation(program,"uCoverage")
        previousUniform=GL.glGetUniformLocation(program,"uPrevious")
        blendUniform=GL.glGetUniformLocation(program,"uBlend")
        filmUniform=GL.glGetUniformLocation(program,"uFilm")
        landUniform=GL.glGetUniformLocation(program,"uLand")
        waterUniform=GL.glGetUniformLocation(program,"uWater")
    }

    fun initialize() {
        streets.geo?.prime(scene.model)
        // Overlap the cold decode with GL setup. A moving camera can supersede an
        // atlas request before it finishes if that request must also decode the world.
        val app = context.applicationContext
        val warmup = if (asyncMaps) java.util.concurrent.CompletableFuture.runAsync {
            BundledBasemapCache.load(app)
        } else null
        // Label GL submission separately from first use. Only the test probe waits on the GPU.
        traceMap("Diary3D.link") { linkPrograms() }
        probe?.invoke("link")
        if (theme.styled) {
            val id=IntArray(1)
            GL.glGenTextures(1,id,0)
            symbolTexture=id[0]
            GL.glBindTexture(GL.GL_TEXTURE_2D,symbolTexture)
            val filter = if (theme == JourneyTheme.PIXEL) GL.GL_NEAREST else GL.GL_LINEAR
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,filter)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,filter)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,MapSymbols.get(context,theme).bitmap,0)
        }
        val ids=IntArray(1); GL.glGenTextures(1,ids,0); texture=ids[0]
        GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        val globe = when {
            theme.imagery -> "environment/orbital.jpg"
            theme.styled -> "earth_3d.png"
            else -> "environment/physical.jpg"
        }
        traceMap("Diary3D.worldTexture") {
            context.assets.open(globe).use {
                val bmp=BitmapFactory.decodeStream(it) ?: error("World texture unavailable")
                try { GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,bmp,0) } finally { bmp.recycle() }
            }
        }
        probe?.invoke("worldTexture")
        val lowRam=(context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice
        // The 768px scrub preview needs neither a full production atlas nor a mip chain.
        // Keep 1.5 texture pixels per preview pixel. Production exports retain full detail.
        val size = when {
            asyncMaps && lowRam -> 1024
            smallPreview -> 1152
            else -> 2048
        }
        atlasPainter=MapAtlasPainter(context,streets,filmExport,size,theme)
        if(asyncMaps) atlasWorker=MapAtlasWorker(atlasPainter::prepare,
            { atlasPainter.recycle(it.bitmap) },atlasPainter::close,onMapReady)
        if (asyncMaps || filmExport) {
            GL.glGenTextures(1,ids,0);spareTexture=ids[0]
            GL.glBindTexture(GL.GL_TEXTURE_2D,spareTexture)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        }
        GL.glGenTextures(1,ids,0);mapTexture=ids[0]
        GL.glBindTexture(GL.GL_TEXTURE_2D,mapTexture)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        // Allocate both surfaces before the first scene transition. The second texture
        // is never sampled before it contains a complete, matching map.
        if (filmExport && !lowRam) traceMap("Diary.allocateMaps") {
            for (name in intArrayOf(spareTexture,mapTexture)) {
                GL.glBindTexture(GL.GL_TEXTURE_2D,name)
                GL.glTexImage2D(GL.GL_TEXTURE_2D,0,GL.GL_RGBA,size,size,0,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,null)
            }
            spareAllocated=true
            textureAllocated=true
        }
        // Keep sampler layouts stable from the first globe frame through dissolves.
        // Use a complete two-level chain. A one-level stand-in can trigger a
        // second pipeline compilation when real mip filtering first kicks in.
        if (!textureAllocated) {
            GL.glBindTexture(GL.GL_TEXTURE_2D, mapTexture)
            GL.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA, 2, 2, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, null)
            if (asyncMaps && theme != JourneyTheme.PIXEL) {
                GL.glTexImage2D(GL.GL_TEXTURE_2D, 1, GL.GL_RGBA, 1, 1, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, null)
                GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR_MIPMAP_LINEAR)
            }
        }
        GL.glUseProgram(program)
        GL.glUniform1i(textureUniform, 0)
        GL.glUniform1i(mapTextureUniform, 1)
        GL.glUniform1i(previousUniform, 2)
        GL.glUniform1i(overviewUniform, 3)
        GL.glUniform1i(GL.glGetUniformLocation(program,"uDetail"),4)
        detailTransform=GL.glGetUniformLocation(program,"uDetailTransform")
        GL.glActiveTexture(GL.GL_TEXTURE4)
        GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        GL.glActiveTexture(GL.GL_TEXTURE1)
        GL.glBindTexture(GL.GL_TEXTURE_2D, mapTexture)
        GL.glActiveTexture(GL.GL_TEXTURE2)
        GL.glBindTexture(GL.GL_TEXTURE_2D, mapTexture)
        GL.glActiveTexture(GL.GL_TEXTURE3)
        GL.glBindTexture(GL.GL_TEXTURE_2D, texture)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        probe?.invoke("atlasSetup")
        world=traceMap("Diary.terrain") { buildWorld() }
        probe?.invoke("worldMesh")
        routes=scene.routes.map { route ->
            // Route ribbons contain six stride-9 vertices per edge. Write to
            // the final native buffer directly instead of boxing every float.
            val values=ByteBuffer.allocateDirect(max(0,route.xyz.lastIndex)*6*9*4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
            val estimated=if (route.estimated) 1f else 0f
            val density=if (filmExport) 54f else 32f
            val length = max(1.0,route.distances.lastOrNull() ?: 0.0)
            for(i in 0 until route.xyz.lastIndex) {
                val a=route.xyz[i]; val b=route.xyz[i+1]
                val side=(b-a).cross((a+b).unit()).unit()
                fun edge(p:Vec3,sign:Double) {
                    val fraction = (route.distances[if (p === a) i else i+1] / length).toFloat()
                    values.put(p.x.toFloat()).put(p.y.toFloat()).put(p.z.toFloat())
                        .put(fraction).put(estimated).put(fraction*density).put((side.z*sign).toFloat())
                        .put((side.x*sign).toFloat()).put((side.y*sign).toFloat())
                }
                edge(a,-1.0);edge(a,1.0);edge(b,-1.0)
                edge(b,-1.0);edge(a,1.0);edge(b,1.0)
            }
            values.flip()
            Mesh(values,values.remaining()/9)
        }
        if (warmup!=null) traceMap("Diary3D.awaitBasemap") { warmup.get() }
    }

    fun render(width: Int,height: Int,state: TravelPlaybackState?, calm: Boolean=true,mapScale:Double=1.0, detailWidth:Int=width, detailHeight:Int=height) {
        check(program!=0)
        GL.glViewport(0,0,width,height); GL.glClearColor(.025f,.055f,.09f,1f)
        GL.glEnable(GL.GL_DEPTH_TEST); GL.glDepthFunc(GL.GL_LEQUAL)
        GL.glEnable(GL.GL_BLEND); GL.glBlendFunc(GL.GL_SRC_ALPHA,GL.GL_ONE_MINUS_SRC_ALPHA)
        // Linking alone does not prepare the driver variant for offset triangles.
        // Prime it once before the first live clear, within the first-frame budget.
        // Nothing is presented until the actual scene has been drawn.
        if (asyncMaps && !ribbonReady && routes.isNotEmpty()) traceMap("Diary3D.ribbonWarmup") {
            ribbonReady = true
            val pass = checkNotNull(ribbonPass)
            Matrix.setIdentityM(matrix, 0)
            GL.glEnable(GL.GL_POLYGON_OFFSET_FILL)
            GL.glPolygonOffset(-1.2f, -3f)
            pass.begin()
            vehicleBuffer.clear()
            vehicleBuffer.put(floatArrayOf(
                -.5f,-.5f,0f, 0f,0f,0f,0f, 0f,0f,
                 .5f,-.5f,0f, 0f,0f,0f,0f, 0f,0f,
                  0f, .5f,0f, 0f,0f,0f,0f, 0f,0f
            ))
            GL.glViewport(0, 0, 4, 4)
            pass.draw(vehicleBuffer, 0, 3, 1f, 0, 0f, 0f, 0f, 0f)
            GL.glDisable(GL.GL_POLYGON_OFFSET_FILL)
            GL.glViewport(0, 0, width, height)
            probe?.invoke("warm")
        }
        GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT)
        val routeIndex=scene.routeIndex(state)
        val motion=state?.let { scene.motion(it) }
        val camera = flight?.camera(flightIndex) ?: if (asyncMaps) scene.camera.live(state,width,height,motion?.position)
            else scene.camera.frameAt(state,width,height,motion?.position)
        val focus=camera.focus
        val up=focus.unit()
        val centerPoint=GeoPoint(Math.toDegrees(asin(up.y)),Math.toDegrees(atan2(-up.z,up.x)))
        // North-up changes only the camera, never the vehicle's route heading.
        val forward=if(calm || motion==null) EarthGeometry.north(centerPoint) else motion.cameraForward
        val shot = filmShot
        val distance=camera.distance
        val cameraRight=forward.cross(up).unit()
        var eye=if(calm) focus+up*(distance*.94)-forward*(distance*.34)
            else focus+up*(distance*.65)-forward*(distance*.75)+cameraRight*(if(state==null)0.0 else distance*.5)
        if (shot != null) {
            // Gentle orbit over a leg, returning to the same bearing at either end.
            val arc = sin(PI * shot.phase)
            val pitch = Math.toRadians(if(aerial) 12.0 else 35.0 + 9.0*arc*(1-shot.media))
            val azimuth = if(aerial) 0.0 else .115*arc*(1-shot.media)
            eye = focus + up*(distance*cos(pitch)) -
                (forward*cos(azimuth) + cameraRight*sin(azimuth))*(distance*sin(pitch))
        }
        if(distance<.1) {
            val radial=eye.unit()
            val eyePoint=GeoPoint(Math.toDegrees(asin(radial.y)),Math.toDegrees(atan2(-radial.z,radial.x)))
            val floor=scene.ground(eyePoint)
            if (floor != null) {
                val height = (eye.length()-1) * EarthGeometry.R
                val safe = cameraClearance(height, floor)
                if (safe > height) eye = radial * (1 + safe / EarthGeometry.R)
            }
        }
        val lead = flight?.lead(flightIndex)?.times(distance) ?: if (shot != null && motion != null && state?.currentSegment != null && !state.isRecordingGap)
            motion.cameraForward * (.075 * sin(PI*shot.phase) * distance) else Vec3(0.0,0.0,0.0)
        val target=focus+forward*(distance*if(shot == null) .10 else .045)+lead
        Matrix.setLookAtM(view,0,eye.x.toFloat(),eye.y.toFloat(),eye.z.toFloat(),target.x.toFloat(),target.y.toFloat(),target.z.toFloat(),up.x.toFloat(),up.y.toFloat(),up.z.toFloat())
        Matrix.perspectiveM(projection,0,OfflineMapDrape.FOV,width.toFloat()/max(1,height),max(.000001,distance/8).toFloat(),(if(distance<.1) max(.03,distance*8) else distance+3).toFloat())
        if (shot != null) {
            val framing = flight?.framing(flightIndex) ?: shot.media
            if (width > height) projection[8] += framing * .59f
            else projection[9] += framing * .47f
        }
        Matrix.multiplyMM(matrix,0,projection,0,view,0)
        if (state == null) diary?.project { point ->
            val p = EarthGeometry.position(point, scene.surface(point))
            fun row(i: Int) = matrix[i]*p.x + matrix[i+4]*p.y + matrix[i+8]*p.z + matrix[i+12]
            val w = row(3)
            if (w <= 0 || p.dot(eye - p) <= 0) null else androidx.compose.ui.geometry.Offset(
                (.5 + .5 * row(0) / w).toFloat(), (.5 - .5 * row(1) / w).toFloat())
        }
        GL.glUseProgram(program); GL.glUniformMatrix4fv(matrixUniform,1,false,matrix,0)
        val light = shot?.light ?: state?.takeUnless { it.isTitleCardActive || it.isEndCardActive }?.let {
            lighting.at(it.progress*scene.timeline.totalStoryDurationSeconds)
        } ?: com.traveler.feature.video.FilmLight.PAPER
        val dark = light.duskMix
        GL.glUniform4f(filmUniform, 1f, dark, 1f/height, 0f)
        run {
            fun rgb(id: Int, color: Int) = GL.glUniform3f(id, ((color shr 16) and 255)/255f,
                ((color shr 8) and 255)/255f, (color and 255)/255f)
            rgb(landUniform,if (theme.styled) theme.land else light.land)
            rgb(waterUniform,if (theme.styled) theme.water else light.water)
        }
        GL.glActiveTexture(GL.GL_TEXTURE0); GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        val center = centerPoint
        blending=false
        val regional = distance >= .1 && distance < .65 && abs(center.latitude) < 78
        if (distance>=.65) GL.glUniform4f(overviewBounds,0f,0f,0f,0f)
        if (regional) updateMap(center,distance,detailWidth,detailHeight,calm,offlineOnly = true)
        // Start raster work while the globe pipeline is still being prepared.
        if (distance < .1) updateMap(center,distance,detailWidth,detailHeight,calm)
        probe?.invoke("cameraMap")
        // Submit the opaque high surface first to avoid shading hidden base pixels.
        if(distance<.1 && mapWindow!=null && scene.packs.isNotEmpty()) {
            GL.glUniform1f(useTextureUniform,2f)
            GL.glUniform1f(alphaUniform,1f)
            terrain.draw(matrix,filmExport,positionAttribute,colorAttribute,uvAttribute)
        }
        // At close range the dense local mesh hides the entire distant globe.
        // Keep the ordinary pass whenever coverage, opacity, or the limb is uncertain.
        val covered = distance in .00001..0.0099 && mapWindow != null &&
            (mapWindow?.span ?: 1.0) < .03 && localBase?.let { OpaqueCoverage.covers(it,matrix) } == true
        // The opaque local map wins depth ties. Draw it first when there is
        // no separate DEM pass, so the GPU can reject hidden globe fragments
        // before sampling them. The globe still fills every exposed edge.
        val front = !covered && distance < .1 && localBase != null && scene.packs.isEmpty()
        if (front) {
            drawGrid(mapGrid,checkNotNull(localBase),2f)
            GL.glDepthFunc(GL.GL_LESS)
        }
        if (!covered) traceMap("Diary3D.globeDraw") {
            world?.let { drawGrid(globeGrid, it, if (regional && mapWindow != null) 3f else 1f) }
        }
        probe?.invoke("globe")
        if (front) {
            GL.glDepthFunc(GL.GL_LEQUAL)
        } else if(distance<.1) {
            localBase?.let { drawGrid(mapGrid, it, 2f) }
        } else if (!regional) {
            // The local mesh and globe are nearly coplanar at continental scale;
            // a 16-bit depth buffer cannot separate them and produces a checkerboard.
            // At this scale the globe texture supplies geographic context directly.
            streets.request(StreetTilePlan(emptyList(),0))
            mapFrameReady=true
        }
        probe?.invoke("terrain")
        sources?.streets?.value = (regional || distance < .1) && mapWindow != null &&
            (geoRevision != 0L || paintedTiles.isNotEmpty() || (blending && previousStreets) || (overviewWindow != null && overviewStreets))
        if (theme.styled && distance<.15 && mapWindow!=null) ecology?.let { layer ->
            val vegetation = grove ?: UprightGrove(scene,theme).also { grove=it }
            vegetation.render(layer,matrix,center,eye,distance,width,height) { data,n ->
                draw(Mesh(data,n),GL.GL_TRIANGLES,1f,-3)
            }
            GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        }
        probe?.invoke("anticipate")
        anticipate(state,detailWidth,detailHeight,calm)
        mapAvailable=distance>=.1 || mapWindow!=null || atlasWorker?.fallback == true
        // Offset the ribbons by a fraction of the depth buffer, never through the far side of Earth.
        // In the local view, draw the trail as an overlay so relief cannot cut holes in it.
        // Retain depth testing at planetary distances to hide the far hemisphere.
        if (theme.styled && distance<.1) GL.glDisable(GL.GL_DEPTH_TEST)
        GL.glEnable(GL.GL_POLYGON_OFFSET_FILL)
        GL.glPolygonOffset(-1.2f, -3f)
        // Do not show future / return paths over the current journey during playback.
        val routeUnit = (distance*2*tan(Math.toRadians(OfflineMapDrape.FOV / 2.0))*min(width,height)/(360.0*height)).toFloat()
        val outer = routeUnit * (if (theme.styled) 4.6f else if (filmExport) 2.45f else if (state == null) 3.6f else 2.7f)
        val inner = routeUnit * (if (theme.styled) 2.7f else if (filmExport) 1.45f else if (state == null) 2.4f else 1.8f)
        val ribbons = checkNotNull(ribbonPass)
        ribbons.begin()
        routes.forEachIndexed { i,mesh ->
            val r=scene.routes[i]
            // Camera paths never become route ribbons, including in overview and MP4.
            if (r.id.startsWith("bridge_")) return@forEachIndexed
            val alpha=if(state==null || state.isTitleCardActive || state.isEndCardActive) (if (filmExport) .85f else 1f) else if(i==routeIndex) 1f else if(r.endMs<=state.storyTimeMs) .22f else 0f
            if(alpha>0) {
                val visibility=ribbonVisibility[i]
                visibility.update(matrix,outer.toDouble())
                if (visibility.vertexCount == 0) return@forEachIndexed
                val fraction = if(i == routeIndex) state?.routeFraction?.toFloat() ?: 0f else 1f
                val gold = if (theme.styled) theme.route else if (!filmExport && (state == null || state.isTitleCardActive || state.isEndCardActive)) 0xff146457.toInt() else light.gold
                ribbons.draw(mesh.data, visibility.startVertex, visibility.vertexCount,
                    fraction, gold, dark, alpha, outer, inner)
            }
        }
        GL.glDisable(GL.GL_POLYGON_OFFSET_FILL)
        run {
            probe?.invoke("ribbons")
            val car = motion?.takeIf {
                theme.styled &&
                state.currentTransportMode == TransportMode.CAR &&
                    state.currentVisit == null && !state.isRecordingGap && !state.isTitleCardActive && !state.isEndCardActive
            }
            if (theme.styled) drawSymbols(width,height,eye,car)
            if ((shot?.media ?: 0f) < .15f) traceMap("Diary3D.labels") {
                // Let the driver start the terrain and route while the CPU projects
                // the current frame's names. Never wait for completion here.
                if (asyncMaps && !filmExport) GL.glFlush()
                val labels = placeLayer ?: GlLettering(context,theme,scene,streets.geo).also { placeLayer = it }
                labels.render(width,height,center,distance,state,motion?.position,eye,matrix,filmExport,diary,sourceFootprint) { data, textures, count ->
                    checkNotNull(stampPass).draw(data,count,GL.GL_TRIANGLE_STRIP,textures)
                }
                GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
            }
            probe?.invoke("labels")
            if (car != null) return
            GL.glEnable(GL.GL_DEPTH_TEST)
        }
        if(state!=null && motion!=null && !state.isRecordingGap && !state.isTitleCardActive && !state.isEndCardActive) {
            val mode=state.currentTransportMode
            val modelSize=VehicleAnimation.scale(distance,width,height,mode) * (if (filmExport) .59 else .72)
            val pose=VehicleAnimation.pose(mode,state.animationTimeSeconds ?: (state.progress.toDouble()*scene.timeline.totalStoryDurationSeconds),
                motion.slope,motion.turn,state.currentSegment!=null)
            val road = motion.wheelPhase != null && VehicleAnimation.roadMode(mode)
            val localUp = if (road) motion.position.unit() else up
            val front=motion.forward.unit();val right=front.cross(localUp).unit()
            val pitchedFront=front*cos(pose.pitch)+localUp*sin(pose.pitch)
            val pitchedUp=localUp*cos(pose.pitch)-front*sin(pose.pitch)
            val rolledRight=right*cos(pose.roll)+pitchedUp*sin(pose.roll)
            val rolledUp=pitchedUp*cos(pose.roll)-right*sin(pose.roll)
            val origin = if (road) motion.position else motion.position+motion.position.unit()*(modelSize*(.15+pose.bounce))
            val contactRight = if (road) rolledRight else right
            val contactFront = if (road) pitchedFront else front
            run {
                // A radial contact shadow follows the same world-space point as the mesh.
                vehicleBuffer.clear()
                fun shadow(p: Vec3, alpha: Float) {
                    vehicleBuffer.put(p.x.toFloat()).put(p.y.toFloat()).put(p.z.toFloat())
                    vehicleBuffer.put(.05f).put(.07f).put(.12f).put(alpha).put(0f).put(0f)
                }
                shadow(motion.position,.55f)
                for (k in 0..32) {
                    val a = k*PI/16
                    shadow(motion.position + contactRight*(cos(a)*modelSize*2) + contactFront*(sin(a)*modelSize*2.6),0f)
                }
                GL.glDisable(GL.GL_DEPTH_TEST)
                checkNotNull(solidPass).draw(vehicleBuffer,34,GL.GL_TRIANGLE_FAN)
                GL.glEnable(GL.GL_DEPTH_TEST)
            }
            val toy = if (road) roadMesh.sample(mode, checkNotNull(motion.wheelPhase))
                else ToyVehicle.mesh(mode,pose.phase,true,state.currentVisit != null)
            check(toy.size/7<=16384)
            vehicleBuffer.clear()
            for(i in toy.indices step 7) {
                // Do not allocate transient vector objects for every triangle in every frame.
                val x = toy[i] * modelSize
                val y = toy[i+1] * modelSize * pose.stretch
                val z = toy[i+2] * modelSize
                vehicleBuffer.put((origin.x + rolledRight.x*x + rolledUp.x*y + pitchedFront.x*z).toFloat())
                vehicleBuffer.put((origin.y + rolledRight.y*x + rolledUp.y*y + pitchedFront.y*z).toFloat())
                vehicleBuffer.put((origin.z + rolledRight.z*x + rolledUp.z*y + pitchedFront.z*z).toFloat())
                for(c in 3..6) vehicleBuffer.put(toy[i+c])
                vehicleBuffer.put(0f).put(0f)
            }
            vehicleBuffer.position(0)
            // Oversized story markers must remain legible even where their wheels
            // overlap relief. Keep depth within the solid toy for correct 3D faces.
            GL.glClear(GL.GL_DEPTH_BUFFER_BIT)
            checkNotNull(solidPass).draw(vehicleBuffer,toy.size/7,GL.GL_TRIANGLES)
        }
        GL.glDisable(GL.GL_DEPTH_TEST)
    }

    /** Use the ribbon's world-space sample. Sprites stay upright on steep slopes. */
    private fun drawSymbols(width: Int, height: Int, eye: Vec3, car: SceneMotion?) {
        val unit = min(width,height)/360f
        GL.glDisable(GL.GL_DEPTH_TEST)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glBindTexture(GL.GL_TEXTURE_2D,symbolTexture)
        GL.glBlendFunc(GL.GL_ONE,GL.GL_ONE_MINUS_SRC_ALPHA)
        fun project(p: Vec3): Pair<Float,Float>? {
            if (p.dot(eye-p)<=0) return null
            fun row(i: Int) = matrix[i]*p.x+matrix[i+4]*p.y+matrix[i+8]*p.z+matrix[i+12]
            val w=row(3)
            if (w<=0) return null
            val x=(row(0)/w).toFloat()
            val y=(row(1)/w).toFloat()
            if (abs(x)>1.15f || abs(y)>1.15f) return null
            return Pair(x,y)
        }
        fun stamp(point: Pair<Float,Float>, vehicle: Boolean, flip: Boolean) {
            val size = unit * (if (vehicle) 56 else 46)
            val y = point.second + size*(if (vehicle) .22f else .73f)/height
            val v = if (vehicle) .5f else 0f
            vehicleBuffer.clear()
            for (i in 0..3) {
                val right = i%2==1
                val top = i<2
                val x = point.first + (if (right) size else -size)/width
                vehicleBuffer.put(x).put(y+(if (top) size else -size)/height).put(1f)
                repeat(4) { vehicleBuffer.put(1f) }
                vehicleBuffer.put(if (right xor flip) .998f else .502f).put(v+if (top) .002f else .498f)
            }
            checkNotNull(stampPass).draw(vehicleBuffer,4,GL.GL_TRIANGLE_STRIP)
        }
        val occupied=ArrayList<Pair<Float,Float>>()
        val anchor=car?.let { project(it.position) }
        if (anchor!=null) occupied.add(anchor)
        for (p in landmarks) {
            val xy=project(p) ?: continue
            if (occupied.any { hypot((xy.first-it.first)*width,(xy.second-it.second)*height)<94*unit }) continue
            stamp(xy,false,false)
            occupied.add(xy)
            if (occupied.size>=14) break
        }
        if (anchor!=null) {
            val right=Vec3(matrix[0].toDouble(),matrix[4].toDouble(),matrix[8].toDouble())
            stamp(anchor,true,car.forward.dot(right)<0)
        }
        GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        GL.glBlendFunc(GL.GL_SRC_ALPHA,GL.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun bindDetail(window:OfflineMapDrape.Window?,view:MapFootprint?,span:Double) {
        hasCompleteDetail=false
        GL.glUniform4f(detailTransform,0f,0f,0f,0f)
        if(window==null || view==null || view.right<=view.left || view.bottom<=view.top)return
        val extent=span*OfflineMapDrape.screenFraction
        for(layer in detailLayers) {
            val grid=layer.grid
            val margin=grid.clearance(view.left,view.top,view.right-view.left,view.bottom-view.top)
            // Protect linear filtering, the oblique camera and subpixel movement.
            if(margin<=.04)continue
            // If the fine page is about to run out, keep an intact parent
            // rather than briefly fading the whole map to regional terrain.
            if(margin<.16 && detailLayers.any { lower ->
                lower.grid.level<grid.level && lower.grid.clearance(
                    view.left,view.top,view.right-view.left,view.bottom-view.top)>=.16
            })continue
            val zoom=if(grid.level==14)DetailZoom.streets(extent) else DetailZoom.city(extent)
            val weight=zoom*DetailZoom.smooth((margin-.04)/.12)
            if(weight<=0f)continue
            hasCompleteDetail=true
            GL.glActiveTexture(GL.GL_TEXTURE4)
            if(detailTexture==0) {
                val name=IntArray(1)
                GL.glGenTextures(1,name,0)
                detailTexture=name[0]
                GL.glBindTexture(GL.GL_TEXTURE_2D,detailTexture)
                val filter=if(theme==JourneyTheme.PIXEL)GL.GL_NEAREST else GL.GL_LINEAR
                GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,filter)
                GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,filter)
                GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
                GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
            } else GL.glBindTexture(GL.GL_TEXTURE_2D,detailTexture)
            if(detailId!=layer.id) {
                GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,layer.image,0)
                detailId=layer.id
            }
            val dx=grid.offset(window.x+window.span*.5)-window.span*.5*grid.scale
            val dy=window.y*grid.scale-grid.top
            GL.glUniform4f(detailTransform,(dx/grid.side).toFloat(),(dy/grid.side).toFloat(),
                (window.span*grid.scale/grid.side).toFloat(),weight)
            return
        }
    }

    private fun updateMap(center:GeoPoint,distance:Double,width:Int,height:Int,northUp:Boolean,offlineOnly:Boolean=false) {
        val now=android.os.SystemClock.uptimeMillis()
        val aspect=width.toDouble()/max(1,height)
        val padding=if(northUp && !filmExport) .5 else 1.0
        val speed=playbackRate
        val extra=if (!asyncMaps) 1.0 else 1.0 + (1.0-motionMode.scale(speed))*.55
        val wanted=OfflineMapDrape.frameWindow(center.latitude,center.longitude,distance*padding*extra,aspect)
        val p=WebMercator.project(center)
        val run = flight?.run(flightIndex)
        val requestWindow=run?.window ?: requestedWindow?.takeIf { it.containsCenter(p.x,p.y,wanted.span) }
            ?: forecast?.takeIf { it.containsCenter(p.x,p.y,wanted.span) }
            ?: wanted
        requestedWindow=requestWindow
        val footprint=if (run == null) visibleFootprint(requestWindow,1+scene.surface(center)/EarthGeometry.R) else null
        val plan=when {
            offlineOnly -> StreetTilePlan(emptyList(),0)
            run != null -> {
                if (plannedRun !== run) {
                    plannedTiles = streets.cached(run.plan())
                    plannedRun = run
                }
                plannedTiles
            }
            asyncMaps -> stableZoom.plan(requireNotNull(footprint),width,height,motionMode,speed,now)
            else -> StreetTilePlan.visible(requireNotNull(footprint),width,height)
        }
        if (run == null) streets.request(plan)
        // A changing visible tile list alone does not change the pixels. Avoid full uploads
        // as the viewport moves over uncached streets, or while the device is offline.
        val content=if (asyncMaps) streets.visibleContent(plan) else plan.tiles.toSet()
        val detail = streets.geo?.revision ?: 0L
        if (geoRevision != detail || lastContent != content || lastWindow != requestWindow || !asyncMaps || lastRequest?.ecology !== ecology) {
            geoRevision=detail
            lastContent=content
            lastWindow=requestWindow
            // A prepared reference atlas is already final until a visible cached tile arrives.
            val tiles=if (asyncMaps && content.isEmpty()) emptySet() else plan.tiles.toSet()
            // Reading a frozen PNG into the LRU cannot invalidate the already painted film atlas.
            lastRequest=AtlasRequest(requestWindow,tiles,if (run != null) 0L else streets.version,ecology)
        }
        val request=lastRequest!!
        val changed=paintedEcology !== ecology || mapWindow!=requestWindow || mapRevision!=request.revision || paintedTiles!=request.tiles
        val duration=motionMode.fadeMs(speed)
        var mix = when {
            previousWindow == null -> 1f
            run != null -> flight!!.blend(flightIndex)
            asyncMaps -> mixProgress(now-transitionStart,duration)
            else -> 1f
        }
        val atlas=if (primeAtlas && changed) {
            primeAtlas=false
            prepared(request)
        } else if(asyncMaps) {
            atlasWorker!!.request(request)
            // Coalesce rapid tile arrivals during a dissolve. A seek outside coverage wins immediately.
            if (mix>=1f || mapWindow?.containsCenter(p.x,p.y,wanted.span)!=true)
                atlasWorker!!.take(requestWindow,ecology) else null
        } else if(changed) prepared(request) else null
        GL.glActiveTexture(GL.GL_TEXTURE1)
        if (atlas!=null) {
            android.os.Trace.beginSection("Diary.upload")
            try {
                val old=mapWindow
                if ((asyncMaps || run != null) && old!=null) {
                    val id=mapTexture;mapTexture=spareTexture;spareTexture=id
                    val allocated=textureAllocated;textureAllocated=spareAllocated;spareAllocated=allocated
                    previousStreets = paintedTiles.isNotEmpty()
                    previousWindow=old.takeIf { it.overlaps(atlas.request.window) }
                    transitionStart=now
                    mix=if (previousWindow==null) 1f else flight?.blend(flightIndex) ?: 0f
                }
                GL.glBindTexture(GL.GL_TEXTURE_2D,mapTexture)
                var changedPixels=true
                if(!textureAllocated) {
                    GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,atlas.bitmap,0)
                    textureAllocated=true
                } else {
                    val oldRequest = resident[mapTexture]
                    val patch = when {
                        !asyncMaps || oldRequest==null -> null
                        streets.vectorOnly && oldRequest.matches(atlas.request) ->
                            pixelsByTexture[mapTexture]?.let { atlas.changedArea(it) }
                        !streets.vectorOnly && geoRevision==0L -> streetPatch(oldRequest,atlas.request,atlas.bitmap.width)
                        else -> null
                    }
                    if (patch?.isEmpty==true) changedPixels=false
                    else if (patch == null) GLUtils.texSubImage2D(GL.GL_TEXTURE_2D,0,0,0,atlas.bitmap)
                    else {
                        uploadPatch(atlas.bitmap,patch)
                    }
                }
                probe?.invoke("upload")
                resident[mapTexture]=atlas.request
                pixelsByTexture[mapTexture]=atlas.strokes
                // Film terrain looks obliquely over many texels. Filter distant edges at their own scale.
                if (changedPixels && (asyncMaps || filmExport && !smallPreview) && theme!=JourneyTheme.PIXEL) {
                    probe?.invoke("beforeMip")
                    GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR_MIPMAP_LINEAR)
                }
                probe?.invoke("afterMip")
                if (asyncMaps && offlineOnly && overviewTexture==0) {
                    // Reuse the regional raster already on the worker. No extra map request,
                    // disk read or re-rasterization during the rapid zoom out of a city.
                    val id=IntArray(1)
                    GL.glGenTextures(1,id,0)
                    overviewTexture=id[0]
                    GL.glActiveTexture(GL.GL_TEXTURE3)
                    GL.glBindTexture(GL.GL_TEXTURE_2D,overviewTexture)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
                    GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
                    GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,atlas.bitmap,0)
                    overviewStreets = atlas.request.tiles.isNotEmpty()
                    overviewWindow=atlas.request.window
                    GL.glActiveTexture(GL.GL_TEXTURE1)
                }
                detailLayers=atlas.surfaces
                mapWindow=atlas.request.window
                localBase=atlas.base
                paintedEcology=atlas.request.ecology
                mapRevision=atlas.request.revision;paintedTiles=atlas.request.tiles
            } finally { android.os.Trace.endSection(); atlasPainter.recycle(atlas.bitmap) }
            if (run != null) forecastFilm(run)
        } else GL.glBindTexture(GL.GL_TEXTURE_2D,mapTexture)
        mapFrameReady=paintedEcology === ecology && mapWindow==requestWindow && mapRevision==request.revision && paintedTiles==request.tiles
        val w=mapWindow
        if(w!=null) GL.glUniform4f(mapBoundsUniform,w.x.toFloat(),w.y.toFloat(),(1/w.span).toFloat(),0f)
        // The atlas is 3.5 camera distances wide; only the projected view
        // must be complete. Recheck it even when reusing the same texture.
        val screen=if(w!=null && detailLayers.isNotEmpty()) {
            if(w==requestWindow && footprint!=null)footprint
            else visibleFootprint(w,1+scene.surface(center)/EarthGeometry.R)
        } else null
        bindDetail(w,screen,wanted.span)
        val overview=overviewWindow
        if (overview!=null) {
            GL.glActiveTexture(GL.GL_TEXTURE3)
            GL.glBindTexture(GL.GL_TEXTURE_2D,overviewTexture)
            GL.glUniform4f(overviewBounds,(overview.x+overview.span*.5).toFloat(),
                (overview.y+overview.span*.5).toFloat(),(1/overview.span).toFloat(),0f)
        }
        // Dismiss an atlas before it can shrink to a floating rectangle in the new view.
        val edge = ((.65-distance)/.17).coerceIn(0.0,1.0)
        val coverage = (w?.visibilityAt(wanted.span) ?: 1f) * (edge*edge*(3-2*edge)).toFloat()
        GL.glUniform2f(coverageUniform,coverage,if (asyncMaps || filmExport) 1f else 0f)
        val previous=previousWindow
        blending=w!=null && previous!=null && mix<1f
        if (blending && w!=null && previous!=null) {
            val delta=w.x-previous.x
            GL.glUniform4f(blendUniform,((delta-round(delta))/previous.span).toFloat(),
                ((w.y-previous.y)/previous.span).toFloat(),(w.span/previous.span).toFloat(),mix)
        } else {
            GL.glUniform4f(blendUniform,0f,0f,1f,1f)
        }
        GL.glActiveTexture(GL.GL_TEXTURE2)
        GL.glBindTexture(GL.GL_TEXTURE_2D, if (blending) spareTexture else mapTexture)
        GL.glActiveTexture(GL.GL_TEXTURE0)
    }

    /** Warm the next atlas entirely from bundled data. Only the actual viewport may use HTTP. */
    private fun anticipate(state:TravelPlaybackState?,width:Int,height:Int,northUp:Boolean) {
        if (!asyncMaps || scene.timeline.episodes.isEmpty()) return
        val now=android.os.SystemClock.uptimeMillis()
        if (state!=null && playbackRate<=0f) {
            forecast=null;streets.prepareCached(null);atlasWorker?.anticipate(null)
            return
        }
        if (now<nextPrediction) return
        nextPrediction=now+if (playbackRate>=4f) 100 else 180
        val timeline=scene.timeline
        val t=if(state==null || state.isTitleCardActive) (timeline.titleCard?.durationSeconds ?: 0f)+.01f
            else state.progress*timeline.totalStoryDurationSeconds+motionMode.leadSeconds(playbackRate)
        val frame=scene.camera.frame(timeline.evaluateAtStoryTime(t.coerceIn(0f,timeline.totalStoryDurationSeconds)),width,height)
        val up=frame.focus.unit()
        val lat=Math.toDegrees(asin(up.y.coerceIn(-1.0,1.0)))
        val lon=Math.toDegrees(atan2(-up.z,up.x))
        val scale=motionMode.scale(playbackRate)
        val span=frame.distance*(if(northUp) .5 else 1.0)*(1.0+(1.0-scale)*.55)
        val w=OfflineMapDrape.frameWindow(lat,lon,span,width.toDouble()/max(1,height))
        val projected=WebMercator.project(lat,lon)
        if (frame.distance>=.65 || requestedWindow?.containsCenter(projected.x,projected.y,w.span)==true) {
            forecast=null;atlasWorker?.anticipate(null);streets.prepareCached(null)
            return
        }
        val candidate=forecast?.takeIf { it.containsCenter(projected.x,projected.y,w.span) } ?: w
        forecast=candidate
        val cx=candidate.x+candidate.span/2
        val cy=candidate.y+candidate.span/2
        val dx=candidate.span*.24*min(1.0,width.toDouble()/height)
        val dy=candidate.span*.24*min(1.0,height.toDouble()/width)
        if (frame.distance<.1) streets.prepareCached(StreetTilePlan.visible(MapFootprint(cx-dx,cy-dy,cx+dx,cy+dy),width,height,scale))
        else streets.prepareCached(null)
        if (mapFrameReady || state==null) atlasWorker?.anticipate(AtlasRequest(candidate,emptySet(),-2L,ecology))
    }


    /** Ray/sphere intersections bound only the geography currently on screen. */
    private fun visibleFootprint(w:OfflineMapDrape.Window,radius:Double):MapFootprint {
        val inverse=FloatArray(16)
        if(!Matrix.invertM(inverse,0,matrix,0)) return MapFootprint(w.x,w.y,w.x+w.span,w.y+w.span)
        val points=mutableListOf<WorldPoint>()
        for(x in listOf(-1f,0f,1f)) for(y in listOf(-1f,0f,1f)) {
            fun unproject(z:Float):Vec3 {
                val result=FloatArray(4);Matrix.multiplyMV(result,0,inverse,0,floatArrayOf(x,y,z,1f),0)
                return Vec3((result[0]/result[3]).toDouble(),(result[1]/result[3]).toDouble(),(result[2]/result[3]).toDouble())
            }
            val origin=unproject(-1f);val direction=(unproject(1f)-origin).unit()
            val b=origin.dot(direction);val c=origin.dot(origin)-radius*radius
            val discriminant=b*b-c
            if(discriminant<0) continue
            val t=-b-sqrt(discriminant)
            if(t<0) continue
            val hit=(origin+direction*t).unit()
            val geo=WebMercator.project(Math.toDegrees(asin(hit.y.coerceIn(-1.0,1.0))),Math.toDegrees(atan2(-hit.z,hit.x)))
            val wx=geo.x+round(w.x+w.span/2-geo.x)
            points.add(WorldPoint(wx,geo.y))
        }
        if(points.isEmpty()) return MapFootprint(w.x,w.y,w.x+w.span,w.y+w.span)
        val left=max(w.x,points.minOf { it.x });val right=min(w.x+w.span,points.maxOf { it.x })
        val top=max(w.y,points.minOf { it.y });val bottom=min(w.y+w.span,points.maxOf { it.y })
        return if(right>left && bottom>top) MapFootprint(left,top,right,bottom)
            else MapFootprint(w.x,w.y,w.x+w.span,w.y+w.span)
    }

    private fun draw(m:Mesh,mode:Int,alpha:Float=1f,textured:Int=0,first:Int=0,count:Int=m.count) {
        if(m.count==0) return
        GL.glUniform1f(useTextureUniform,textured.toFloat());GL.glUniform1f(alphaUniform,alpha)
        m.data.position(0);GL.glEnableVertexAttribArray(positionAttribute);GL.glVertexAttribPointer(positionAttribute,3,GL.GL_FLOAT,false,36,m.data)
        m.data.position(3);GL.glEnableVertexAttribArray(colorAttribute);GL.glVertexAttribPointer(colorAttribute,4,GL.GL_FLOAT,false,36,m.data)
        m.data.position(7);GL.glEnableVertexAttribArray(uvAttribute);GL.glVertexAttribPointer(uvAttribute,2,GL.GL_FLOAT,false,36,m.data)
        GL.glDrawArrays(mode,first,count)
        GL.glDisableVertexAttribArray(positionAttribute);GL.glDisableVertexAttribArray(colorAttribute);GL.glDisableVertexAttribArray(uvAttribute)
    }
    private fun drawGrid(grid: SurfaceGrid, vertices: FloatBuffer, surface: Float) {
        GL.glUniform1f(useTextureUniform, surface)
        GL.glUniform1f(alphaUniform, 1f)
        grid.draw(vertices, matrix, positionAttribute, colorAttribute, uvAttribute)
    }

    private fun buildWorld(): FloatBuffer {
        val rows=64;val cols=128
        val nodes=FloatArray((rows+1)*(cols+1)*9)
        val stream=ByteBuffer.allocateDirect(nodes.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for(r in 0..rows) for(c in 0..cols) {
            val p=EarthGeometry.position(GeoPoint(90.0-180.0*r/rows,-180.0+360.0*c/cols),-25.0)
            val i=(r*(cols+1)+c)*9
            nodes[i]=p.x.toFloat();nodes[i+1]=p.y.toFloat();nodes[i+2]=p.z.toFloat()
            for(j in 3..6) nodes[i+j]=1f
            nodes[i+7]=c.toFloat()/cols;nodes[i+8]=r.toFloat()/rows
        }
        stream.put(nodes)
        stream.flip()
        return stream
    }
    private fun shader(type:Int,source:String):Int {
        val id=GL.glCreateShader(type);GL.glShaderSource(id,source);GL.glCompileShader(id)
        val status=IntArray(1);GL.glGetShaderiv(id,GL.GL_COMPILE_STATUS,status,0)
        check(status[0]!=0) { GL.glGetShaderInfoLog(id) };return id
    }
    /** Only street pixels can change while the underlying geography stays fixed.
     * Include both coverage sets so evicted street detail is also erased. */
    private fun streetPatch(a: AtlasRequest,b: AtlasRequest,size: Int): android.graphics.Rect? {
        if (!a.matches(b)) return null
        val w=b.window
        val r=android.graphics.Rect()
        for (tile in a.tiles+b.tiles) {
            val n=(1 shl tile.z).toDouble()
            val x=tile.x/n
            val px=(x+round(w.x+.5*w.span-x-.5/n)-w.x)*size/w.span
            val py=(tile.y/n-w.y)*size/w.span
            val side=size/n/w.span
            r.union(floor(px).toInt()-2,floor(py).toInt()-2,ceil(px+side).toInt()+2,ceil(py+side).toInt()+2)
        }
        if (!r.intersect(0,0,size,size) || r.width()*r.height()>size*size*.6) return null
        return r
    }

    fun release() {
        patchBuffer?.recycle(); patchBuffer=null
        aheadPainter?.let { executor ->
            executor.shutdown()
            // A seek or cancellation can leave a finished atlas unused. Drain it before
            // releasing its painter or the cache, even if this thread was interrupted.
            var interrupted=false
            while (!executor.isTerminated) {
                try { executor.awaitTermination(1,java.util.concurrent.TimeUnit.SECONDS) }
                catch (_: InterruptedException) { interrupted=true }
            }
            upcoming?.let { task -> runCatching { atlasPainter.recycle(task.get().bitmap) } }
            upcoming=null
            aheadPainter=null
            if (interrupted) Thread.currentThread().interrupt()
        }
        if(atlasWorker!=null) { atlasWorker?.close();atlasWorker=null }
        else if(::atlasPainter.isInitialized) atlasPainter.close()
        resident.clear()
        streets.close();terrain.release();routes=emptyList();world=null;localBase=null;mapWindow=null;requestedWindow=null
        ribbonPass?.release()
        ribbonPass = null
        globeGrid.release()
        mapGrid.release()
        stampPass?.release()
        stampPass = null
        solidPass?.release()
        solidPass = null
        if(program!=0) GL.glDeleteProgram(program)
        grove?.release();grove=null
        resident.clear();pixelsByTexture.clear()
        placeLayer?.release();placeLayer=null
        if (symbolTexture != 0) GL.glDeleteTextures(1,intArrayOf(symbolTexture),0)
        symbolTexture = 0
        GL.glDeleteTextures(5,intArrayOf(texture,mapTexture,spareTexture,overviewTexture,detailTexture),0)
        detailLayers=emptyList();detailTexture=0;detailId=0L
        overviewTexture=0;overviewWindow=null
        spareTexture=0;spareAllocated=false;previousWindow=null;lastWindow=null;forecast=null;blending=false
        program=0;texture=0;mapTexture=0;textureAllocated=false;mapAvailable=false
    }
}
