package com.traveler.feature.trip

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.children
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.traveler.MainActivity
import com.traveler.R
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class GalleryAudioAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val frames = (0..3).map { ExhibitionFrame(it, "DAY $it", "사진전 $it", "", "", null) }

    private fun find(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> view.children.firstNotNullOfOrNull { find(it) }
        else -> null
    }

    private fun js(script: String): String {
        val latch = CountDownLatch(1)
        var result = ""
        compose.activityRule.scenario.onActivity { activity ->
            val web = checkNotNull(find(activity.window.decorView))
            web.evaluateJavascript(script) { result = it; latch.countDown() }
        }
        check(latch.await(5, TimeUnit.SECONDS))
        return result
    }

    private fun expectScreenOn(expected: Boolean) {
        compose.waitUntil(5000) {
            var on: Boolean? = null
            compose.activityRule.scenario.onActivity { on = find(it.window.decorView)?.keepScreenOn }
            on == expected
        }
    }

    private fun click(id: String) {
        val box = JSONArray(js("""(() => {
            const b = document.getElementById('$id').getBoundingClientRect()
            return [(b.left+b.width/2)*devicePixelRatio,(b.top+b.height/2)*devicePixelRatio]
        })()"""))
        val origin = IntArray(2)
        compose.activityRule.scenario.onActivity { checkNotNull(find(it.window.decorView)).getLocationOnScreen(origin) }
        assertTrue(device.click(origin[0]+box.getInt(0), origin[1]+box.getInt(1)))
    }

    @Test fun finalFrameReleasesScreenWithoutUserInput() {
        val context = compose.activity
        val file = runBlocking { PhotoExhibition.render(context, frames.take(1)) {} }
        try {
            compose.activityRule.scenario.onActivity { it.setContent { ExhibitionViewer(file, Modifier.fillMaxSize()) } }
            compose.waitForIdle()
            compose.waitUntil(15000) { js("document.documentElement.classList.contains('js')") == "true" }
            click("play")
            expectScreenOn(true)
            compose.waitUntil(11000) { js("document.getElementById('play').getAttribute('aria-pressed') === 'false'") == "true" }
            expectScreenOn(false)
        } finally { file.delete() }
    }

    @Test fun everyExhibitionIncludesExactlyOneScore() {
        val context = compose.activity
        for (contents in listOf(frames.take(1), frames)) {
            val file = runBlocking { PhotoExhibition.render(context, contents) {} }
            try {
                val html = file.readText()
                assertTrue(html.contains("배경음악 · 창가의 여행"))
                assertEquals(1, Regex("<audio ").findAll(html).count())
                assertTrue(html.contains("data:audio/mp4;base64,"))
            } finally { file.delete() }
        }
    }

    @Test fun savedGalleryPlaysAutomaticallyAndCanBeMutedOffline() {
        val context = compose.activity
        val file = runBlocking { PhotoExhibition.render(context, frames) {} }
        try {
            val encoded = file.readText().substringAfter("data:audio/mp4;base64,").substringBefore('"')
            assertArrayEquals(context.resources.openRawResource(R.raw.gallery_window).use { it.readBytes() },
                android.util.Base64.decode(encoded, android.util.Base64.DEFAULT))
            compose.activityRule.scenario.onActivity { it.setContent { ExhibitionViewer(file, Modifier.fillMaxSize()) } }
            compose.waitForIdle()
            compose.waitUntil(15000) { js("document.documentElement.classList.contains('js')") == "true" }
            val score = "document.getElementById('score')"
            fun expect(condition: String) {
                compose.waitUntil(6000) { js(condition) == "true" }
            }
            expect("$score.paused && $score.currentTime === 0")
            expectScreenOn(false)
            click("play")
            expect("!$score.paused && $score.currentTime > 0.3")
            expectScreenOn(true)
            val position = js("$score.currentTime").toDouble()
            click("next")
            expect("document.getElementById('progress').value === 2 && $score.currentTime > $position")
            click("music")
            expect("$score.paused")
            expectScreenOn(true)
            click("music")
            expect("!$score.paused")
            click("play")
            expect("$score.paused")
            expectScreenOn(false)
            click("play")
            expect("!$score.paused")
            click("browse")
            expect("$score.paused")
            expectScreenOn(false)
            click("browse")
            click("play")
            expect("!$score.paused")
            expectScreenOn(true)
            js("window.dispatchEvent(new Event('pagehide'))")
            expectScreenOn(false)
            expect("$score.paused && document.getElementById('play').getAttribute('aria-pressed') === 'false'")
        } finally {
            file.delete()
        }
    }
}
