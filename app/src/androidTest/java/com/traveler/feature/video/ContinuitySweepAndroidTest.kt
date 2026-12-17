package com.traveler.feature.video

import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.TripDayItem
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.threed.CanyonDemo
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

/** Offline sweep on the same geographical fixture. PNG writing is deliberately outside the timer. */
class ContinuitySweepAndroidTest {
    @Test fun canyonSweep() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.getExternalFilesDir(null), "sweep").apply { mkdirs() }
        val trip = CanyonDemo.trip()
        val items = trip.days.single().items
        val model = TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val plan = planFilm(trip, model, StoryDurationProfile.SHORT, false, null)
        val start = (plan.timeline.titleCard?.durationSeconds ?: 0f) + .6f
        val end = plan.seconds - (plan.timeline.endCard?.durationSeconds ?: 0f) - .6f
        File(dir,"frames.csv").printWriter().use { out ->
            out.println("theme,frame,time,ms")
            for (theme in listOf(JourneyTheme.REALM, JourneyTheme.ORIGINAL, JourneyTheme.SCROLL,
                JourneyTheme.MINI, JourneyTheme.PIXEL, JourneyTheme.ATLAS)) {
                FilmFrames.open(ctx, plan, theme, true).use { film ->
                    film.prepare(plan.seconds) {}
                    val count = if (theme == JourneyTheme.REALM) 48 else if (theme == JourneyTheme.ORIGINAL) 16 else 3
                    for (i in 0 until count) {
                        val time = start + (end - start) * i / (count-1)
                        val tick = System.nanoTime()
                        val frame = film.draw(time)
                        val ms = (System.nanoTime() - tick) / 1e6
                        out.println("${theme.id},$i,$time,$ms")
                        out.flush()
                        check(frame.width == 768 && frame.height == 432)
                        File(dir,"${theme.id}-$i.png").outputStream().use {
                            check(frame.compress(Bitmap.CompressFormat.PNG,100,it))
                        }
                        frame.recycle()
                    }
                }
            }
        }
    }
}
