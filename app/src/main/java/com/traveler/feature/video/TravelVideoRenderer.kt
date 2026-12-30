package com.traveler.feature.video

import android.content.Context
import android.graphics.*
import com.traveler.core.model.MediaItem
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.renderer.RegionalBasemapCache
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelMapRenderer
import com.traveler.feature.map.story.TravelStoryTimeline
import java.io.InputStream

/**
 * Shared GPU scene with a transparent Canvas photo/title overlay.
 *
 * Renders pure, cinematic 1080x1920 (9:16 vertical) frames directly to a native [Canvas]
 * driven by the deterministic [TravelStoryTimeline].
 *
 * Invariants:
 * 1. Clean Video: Zero Android UI chrome (no status bar, nav bar, buttons, or dialogs).
 * 2. Privacy Protection: Generalizes private home/street addresses when requested.
 * 3. Deterministic Frame Evaluation: Rendering at timestamp T is pure and reproducible.
 */
class TravelVideoRenderer(
    private val context: Context,
    basemapStream: InputStream,
    private val renderModel: TravelMapRenderModel,
    private val timeline: TravelStoryTimeline,
    private val generalizeHomeAddress: Boolean = true,
    private val sceneGeometry: com.traveler.feature.map.threed.SceneGeometry =
        com.traveler.feature.map.threed.SceneGeometry(renderModel, timeline, emptyList()),
    private val streetCacheDirectory: java.io.File? = null,
    private val tripStartDateIso: String? = null,
    private val mapTheme: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL
) {
    internal var verification: FilmVerification? = null
    internal var environment: com.traveler.feature.map.environment.TripEnvironment? = null
    private val mapRenderer = TravelMapRenderer(basemapStream).apply {
        RegionalBasemapCache.preparedRegionalBasemap?.let { setPreparedRegionalBasemap(it) }
    }
    private val clips = ClipFrameReader(context)
    private var frameStorySeconds = 0f
    private val photoBitmapCache = object : android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (oldValue !== newValue) oldValue.recycle()
        }
    }
    private var glRenderer: com.traveler.feature.map.threed.TravelGlRenderer? = null
    private val calmCamera = true
    private val mapScale=1.0

    private var flight: com.traveler.feature.map.threed.FilmFlight? = null

    internal var aerial = false
    internal var cinematic = false
    private var shutter = 0f
    internal fun prepareFrames(w: Int, h: Int, fps: Int, count: Int, check: (Int) -> Unit) {
        clips.outputRate = fps
        shutter = if (cinematic) .5f/fps else 0f
        val samples = if (cinematic) 2 else 1
        flight = com.traveler.feature.map.threed.FilmFlight(sceneGeometry,w,h,fps*samples,count*samples,::mapState,direction::shot,check)
    }

    fun renderGlFrame(surface: CodecInputSurface, bitmap: Bitmap, canvas: Canvas, width: Int, height: Int,
                      storySeconds: Float, ptsNs: Long) {
        surface.makeCurrent()
        // Only the encoder can skip a fully opaque card. Keep the preview warm and
        // render every frame of both dissolves, with unchanged timestamps and credits.
        if (coveredByCard(storySeconds)) {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            val state = mapState(storySeconds)
            composite(canvas,width,height,storySeconds,false,state,direction.shot(state,storySeconds))
            surface.drawFrame(bitmap,ptsNs,clear=true)
            return
        }
        renderScene(canvas, width, height, storySeconds, null, surface)
        surface.drawFrame(bitmap, ptsNs, clear = false)
    }

    internal fun previewFrame(image: Bitmap, storySeconds: Float, surface: OffscreenFilm) {
        renderScene(Canvas(image), image.width, image.height, storySeconds, surface to image)
    }

    // Overlay is drawn into a separate, transparent CPU bitmap. All GL commands
    // stay on the surface owner, including the final ordered frame submission.
    private var compositor:java.util.concurrent.ExecutorService?=null
    private fun renderScene(canvas: Canvas, width: Int, height: Int, storySeconds: Float,
                            preview: Pair<OffscreenFilm, Bitmap>?, exposure: CodecInputSurface? = null) {
        val gl = glRenderer ?: com.traveler.feature.map.threed.TravelGlRenderer(context, sceneGeometry,
            com.traveler.feature.map.threed.StreetMapSession(context,cacheDirectory=streetCacheDirectory ?: java.io.File(context.cacheDir,"street_maps_v1"), theme=mapTheme,vectorOnly=true))
            .also {
                it.filmExport = true
                it.aerial = aerial
                it.smallPreview = preview!=null && maxOf(width,height)<=768
                it.theme = mapTheme
                it.initialize()
                glRenderer = it
            }
        val state = mapState(storySeconds)
        val shot = direction.shot(state, storySeconds)
        if (shutter > 0 && exposure != null && state.currentSegment != null && !state.isRecordingGap &&
            storySeconds > (timeline.titleCard?.durationSeconds ?: 0f)+shutter) {
            val time = storySeconds-shutter
            val prior = mapState(time)
            if (prior.episodeIndex == state.episodeIndex) {
                gl.ecology=environment?.frame(prior)
                gl.flight=flight
                gl.flightIndex=flight?.index(time) ?: 0
                gl.filmShot=direction.shot(prior,time)
                gl.render(width,height,prior,calmCamera,mapScale)
                exposure.holdMap()
            }
        }
        val overlayTask=if(preview==null) {
            val worker=compositor ?: java.util.concurrent.Executors.newSingleThreadExecutor { r ->
                Thread(r,"film-overlay").apply { isDaemon=true }
            }.also { compositor=it }
            worker.submit {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                composite(canvas,width,height,storySeconds,false,state,shot)
            }
        } else null
        try {
            gl.ecology=environment?.frame(state)
            gl.flight = flight
            gl.flightIndex = flight?.index(storySeconds) ?: 0
            gl.filmShot = shot
            gl.render(width, height, state, calmCamera, mapScale)
        } finally { overlayTask?.get() }
        if(preview!=null) {
            preview.first.capture(preview.second)
            composite(canvas,width,height,storySeconds,false,state,shot)
        }
    }

    fun loadRegionalBasemap(stream: InputStream) {
        mapRenderer.loadRegionalBasemap(stream)
    }

    private val filmTitles = FilmTitles()
    private val direction = FilmDirection(timeline, tripStartDateIso)
    private val regions = com.traveler.feature.map.JourneyPlaces.load(context)
    private val resolver = com.traveler.feature.map.PlaceResolver.load(context,timeline)
    init {
        if(renderModel.regionalNames==null)
            renderModel.regionalNames=com.traveler.feature.map.RegionalNames.prepare(context,renderModel)
    }
    private val overlay = FilmOverlay()

    fun renderFrame(canvas: Canvas, width: Int, height: Int, storyTimeSeconds: Float, renderMap: Boolean = true) {
        val state = mapState(storyTimeSeconds)
        composite(canvas,width,height,storyTimeSeconds,renderMap,state,direction.shot(state,storyTimeSeconds))
    }

    private fun mapState(seconds: Float): TravelPlaybackState {
        val start = timeline.titleCard?.durationSeconds ?: 0f
        val end = timeline.totalStoryDurationSeconds - (timeline.endCard?.durationSeconds ?: 0f)
        // Hold the adjacent map frame through the dissolve. The overview camera must
        // not replace the outgoing city during the final 15 frames of the map.
        return timeline.evaluateAtStoryTime(seconds.coerceIn(start,maxOf(start,end-.001f)))
    }

    private fun coveredByCard(time: Float) =
        timeline.titleCard?.let { time <= it.durationSeconds - .25f } == true ||
            timeline.endCard?.let { time >= timeline.totalStoryDurationSeconds - it.durationSeconds + .5f } == true

    private fun composite(canvas: Canvas, width: Int, height: Int, storyTimeSeconds: Float,
                          renderMap: Boolean, state: TravelPlaybackState, shot: FilmShot) {
        frameStorySeconds = storyTimeSeconds
        val totalSec = timeline.totalStoryDurationSeconds
        if (!coveredByCard(storyTimeSeconds)) {
            if (renderMap) {
                mapRenderer.render(canvas, width, height, renderModel, state)
            }
            if (storyTimeSeconds >= (timeline.titleCard?.durationSeconds ?: 0f) &&
                storyTimeSeconds < totalSec - (timeline.endCard?.durationSeconds ?: 0f)) {
                fun decode(photo: MediaItem): Bitmap? {
                    val w = (width * .94f).toInt()
                    val h = (height * .89f).toInt()
                    return getOrDecodePhotoBitmap(photo,w,h)
                }
                val media = shot.photo?.let(::decode)
                val prior = if (shot.crossfade < 1f) shot.previousPhoto?.let(::decode) else null
                val cue=resolver.cue(state)
                val frame=if(cue!=null) shot.copy(title=cue.line) else shot
                val country=when(cue?.evidence) {
                    com.traveler.feature.map.PlaceEvidence.PRIVATE,
                    com.traveler.feature.map.PlaceEvidence.GAP,
                    com.traveler.feature.map.PlaceEvidence.ESTIMATE -> null
                    else -> regions.country(state)
                }
                if(state.isRecordingGap && renderModel.omittedPlaces)
                    canvas.drawColor(0xff123d36.toInt())
                overlay.draw(canvas,width,height,frame,media,prior,false,cue?.headline,country)
                shot.photo?.let { photo ->
                    val opacity = if (prior != null) shot.crossfade else shot.media
                    verification?.presented(photo.id, minOf(shot.media, opacity), media != null, storyTimeSeconds)
                }
            }
        }
        // Keep the attribution on every map frame, including the dissolves.
        val opening = timeline.titleCard
        val closing = timeline.endCard
        if (opening != null && storyTimeSeconds < opening.durationSeconds) {
            val opacity = dissolve(opening.durationSeconds - storyTimeSeconds, .25f)
            filmTitles.draw(canvas, width, height, opening.title, opening.dateRangeStr,
                emptyList(), false, storyTimeSeconds, opacity, opening.subtitle)
            if (opacity == 1f) return
        } else if (closing != null && storyTimeSeconds >= totalSec - closing.durationSeconds) {
            val elapsed = storyTimeSeconds - (totalSec - closing.durationSeconds)
            val opacity = dissolve(elapsed, .5f)
            filmTitles.draw(canvas, width, height, closing.title, "",
                listOf(closing.totalDaysStr, closing.totalDistanceStr, closing.memoriesCountStr),
                true, elapsed, opacity, opening?.subtitle.orEmpty())
            if (opacity == 1f) return
        }
        overlay.credit(canvas,width,height,mapTheme.styled)
    }

    private fun dissolve(seconds: Float, duration: Float): Float = easeFilm(seconds / duration)

    private fun getOrDecodePhotoBitmap(photo: MediaItem, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (photo.isVideo && photo.videoClip?.enabled == true) {
            val moment = timeline.photoMoments.firstOrNull { it.mediaId == photo.id && frameStorySeconds >= it.displayStartStorySeconds && frameStorySeconds < it.displayEndStorySeconds }
            if (moment != null) return clips.frame(photo, frameStorySeconds - moment.displayStartStorySeconds, reqWidth, reqHeight)
        }

        photoBitmapCache.get(photo.id)?.let { return it }
        return com.traveler.core.media.MediaBitmapDecoder.decode(context, photo, reqWidth, reqHeight)?.also {
            photoBitmapCache.put(photo.id, it)
        }
    }

    fun release() {
        compositor?.let { worker ->
            worker.shutdown()
            var interrupted=false
            while(!worker.isTerminated) try { worker.awaitTermination(1,java.util.concurrent.TimeUnit.SECONDS) }
                catch (_:InterruptedException) { interrupted=true }
            if(interrupted) Thread.currentThread().interrupt()
            compositor=null
        }
        clips.close()
        photoBitmapCache.evictAll()
        glRenderer?.release()
        flight = null
        glRenderer = null
    }
}
