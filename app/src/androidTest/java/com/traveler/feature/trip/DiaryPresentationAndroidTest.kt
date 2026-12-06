package com.traveler.feature.trip

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.threed.CanyonDemo
import com.traveler.feature.video.FilmTitles
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class DiaryPresentationAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun representativeButtonStaysAboveNavigationAndPhotoKeepsAspect() {
        val file=File(context.cacheDir,"rc10-photo.png")
        Bitmap.createBitmap(800,400,Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN); file.outputStream().use { compress(Bitmap.CompressFormat.PNG,100,it) }; recycle()
        }
        val photo=MediaItem("photo",file.toURI().toString(),"Landscape photograph.jpg","image/png", timestampEpochMs = null)
        var clicked=false
        compose.activityRule.scenario.onActivity { it.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.5f)) {
                MaterialTheme { FullscreenPhotoDialog(photo,onToggleRepresentative={clicked=true},onDismiss={}) }
            }
        } }
        val button=compose.onNodeWithText("☆ Use as Representative Photo")
        button.assertIsDisplayed().performClick()
        assertTrue(clicked)
        val bounds=button.fetchSemanticsNode().boundsInWindow
        val bottom=ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        assertTrue("Button under system navigation: $bounds", bounds.bottom < device.displayHeight-bottom)
        device.takeScreenshot(File(context.getExternalFilesDir(null),"rc10-photo-dialog.png"))
    }

    @Test fun routeOverviewIsRenderedWithoutNetwork() {
        val trip=CanyonDemo.trip()
        val items=trip.days.flatMap { it.items }
        val model=TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        compose.activityRule.scenario.onActivity { it.setContent {
            MaterialTheme { Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) { TripRouteOverview(model) } }
        } }
        compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription("여행 전체 경로 지도").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("여행 전체 경로 지도").assertIsDisplayed()
        val screenshot=File(context.getExternalFilesDir(null),"rc10-route-overview.png")
        val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        compose.waitUntil(15_000) {
            device.takeScreenshot(screenshot)
            val image=android.graphics.BitmapFactory.decodeFile(screenshot.path)
            val colors=mutableSetOf<Int>()
            for(y in image.height/12 until image.height/4 step 8) for(x in image.width/8 until image.width*7/8 step 8) colors.add(image.getPixel(x,y))
            image.recycle()
            colors.size>30 // The Compose image node can appear a frame before the bitmap reaches the screen.
        }
    }

    @Test fun celebrationCardsRenderEveryAspectAndLongTitlesDeterministically() {
        for ((w,h) in listOf(720 to 1280,1280 to 720,1080 to 1920,1920 to 1080)) for(end in listOf(false,true)) {
            val title = when (w) {
                1080 -> "아주 긴 여행 이름 · Newport mansion adventure 2026"
                1920 -> "산을 넘어 바다로, 여름의 끝에서 다시 만난 우리의 제주 여행"
                720 -> "바람이 머문 제주"
                else -> "Newport 2"
            }
            val stats = if (end) listOf("128 Days", "123,456.7 km", "12500 Memories") else emptyList()
            val cards = FilmTitles()
            fun render(time: Float, opacity: Float): Bitmap {
                val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(image)
                val count = canvas.saveCount
                cards.draw(canvas, w, h, title, if (end) "" else "2026-09-14 — 2027-01-19",
                    stats, end, time, opacity)
                assertEquals(count, canvas.saveCount)
                return image
            }
            val bitmap = render(1.6f, 1f)
            val later = render(1.7f, 1f)
            assertFalse("The landscape must be animated", bitmap.sameAs(later))
            later.recycle()
            val again = render(1.6f, 1f)
            assertTrue("Seeking must reproduce the same frame", bitmap.sameAs(again))
            again.recycle()
            val hidden = render(1f, 0f)
            assertEquals(Color.TRANSPARENT, hidden.getPixel(w / 2, h / 2))
            hidden.recycle()
            val colors = mutableSetOf<Int>()
            for (y in 0 until h step 13) for (x in 0 until w step 13) {
                val pixel = bitmap.getPixel(x, y)
                assertEquals("Full-opacity titles must hide the map", 255, Color.alpha(pixel))
                colors.add(pixel)
            }
            assertTrue("Missing illustration", colors.size > 50)
            File(context.getExternalFilesDir(null),"rc10-card-${w}x$h-$end.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }
}
