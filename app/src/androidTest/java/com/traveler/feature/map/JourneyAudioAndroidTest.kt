package com.traveler.feature.map

import android.media.AudioManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.traveler.MainActivity
import com.traveler.core.model.TripDayItem
import com.traveler.feature.map.threed.CanyonDemo
import com.traveler.feature.map.audio.TravelSoundtrackPlayer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class JourneyAudioAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun closeWhilePlayingAndPausedAllowsFreshAudio() {
        val player = TravelSoundtrackPlayer(compose.activity)
        try {
            repeat(3) { n ->
                player.start()
                assertTrue("Silent on start $n", player.isCurrentlyPlaying())
                if (n == 1) player.pause()
                player.stop()
                assertFalse(player.isCurrentlyPlaying())
            }
            player.start()
            player.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            assertFalse(player.isCurrentlyPlaying())
            player.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertTrue(player.isCurrentlyPlaying())
            player.isEnabled = false
            player.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertFalse(player.isCurrentlyPlaying())
        } finally { player.release() }
    }

    @Test fun mapExitAndReopenWithSoundAndMute() {
        val manager = compose.activity.getSystemService(AudioManager::class.java)
        val items = CanyonDemo.trip().days.single().items
        val visits = items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit }
        val moves = items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment }
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.onActivity {
            it.setContent { MaterialTheme { TravelMapView(visits, moves, modifier = Modifier.fillMaxSize()) } }
        }
        compose.mainClock.advanceTimeBy(180)
        fun tap(label: String) {
            compose.onNodeWithContentDescription(label).performClick()
            compose.mainClock.advanceTimeBy(320)
        }
        // The 3D surface reports its first frame asynchronously. With autoAdvance
        // off, Compose cannot deliver sceneReady to the playback effect by itself.
        fun sound(active: Boolean) {
            compose.waitUntil(4000) {
                compose.mainClock.advanceTimeByFrame()
                manager.isMusicActive == active
            }
        }
        sound(false)
        tap("Start Playback")
        sound(true)
        tap("Exit Playback")
        sound(false)
        tap("Start Playback")
        sound(true)
        tap("Pause")
        sound(false)
        tap("Exit Playback")
        tap("Start Playback")
        sound(true)
        tap("Mute music")
        sound(false)
        tap("Exit Playback")
        tap("Start Playback")
        compose.onNodeWithContentDescription("Enable music").assertExists()
        sound(false)
        tap("Enable music")
        sound(true)
        tap("Exit Playback")
        sound(false)
    }
}
