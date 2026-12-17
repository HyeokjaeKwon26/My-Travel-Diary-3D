package com.traveler.feature.video

import android.content.Context
import android.graphics.Bitmap
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.*

/** A seekable preview of the export timeline using locally available maps. */
internal class FilmFrames private constructor(
    private val renderer: TravelVideoRenderer, val width: Int, val height: Int
) : AutoCloseable {
    private val surface = OffscreenFilm(width, height)
    private var prepared = false
    fun prepare(seconds: Float, check: () -> Unit) {
        if (prepared) return
        // Bound camera planning on long journeys. The continuous camera remains available beyond this window.
        val rate = if (seconds <= 240f) 30 else 12
        if (seconds * rate <= 9000) {
            renderer.prepareFrames(width, height, rate, maxOf(rate, (seconds * rate).toInt())) { check() }
        }
        prepared = true
    }

    private var warmed = false
    fun warmMovement(at: Float) {
        if (!warmed) {
            draw(at).recycle()
            warmed = true
        }
    }

    fun draw(seconds: Float): Bitmap {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderer.previewFrame(image, seconds, surface)
        return image
    }

    override fun close() {
        try { renderer.release() } finally { surface.close() }
    }

    companion object {
        suspend fun open(context: Context, plan: FilmPlan, theme: JourneyTheme, landscape: Boolean): FilmFrames {
            val model = plan.model
            val environment = if (theme.styled) TripEnvironment(EnvironmentStore.load(context, model, false),
                Climate.load(context), model) else null
            val terrain = com.traveler.core.terrain.JourneyTerrain.load(context, model)
            val renderer = TravelVideoRenderer(context, context.assets.open("basemap_world.json"),
                model, plan.timeline, sceneGeometry = com.traveler.feature.map.threed.SceneGeometry(model, plan.timeline, terrain),
                tripStartDateIso = plan.trip.startDateIso, mapTheme = theme)
            renderer.environment = environment
            renderer.aerial = plan.aerial
            return try {
                if (landscape) FilmFrames(renderer, 768, 432) else FilmFrames(renderer, 432, 768)
            } catch (failure: Throwable) { renderer.release(); throw failure }
        }
    }
}
