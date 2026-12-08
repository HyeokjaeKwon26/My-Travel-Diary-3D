package com.traveler.feature.map.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import com.traveler.R

/**
 * Manages the optional offline background travel soundtrack during trip playback (P1-21 ~ P1-24).
 *
 * Requirements:
 * - 100% offline, zero network, works in airplane mode.
 * - Plays only during active playback.
 * - Respects Android audio focus (duck/pause on incoming calls or competing media).
 * - Story speed changes (0.5x, 1x, 2x, 3x) NEVER affect music tempo or pitch.
 * - Fails safely and silently if audio hardware or decoding encounters errors.
 */
class TravelSoundtrackPlayer(
    private val context: Context
) : AudioManager.OnAudioFocusChangeListener {

    private var mediaPlayer: MediaPlayer? = null
    private var isPlayingRequested = false
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false

    var isEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) {
                pause()
            }
        }

    var baseVolume: Float = 0.65f
        set(value) {
            field = value.coerceIn(0f, 1f)
            applyVolume()
        }

    private var duckMultiplier: Float = 1.0f

    fun start() {
        if (!isEnabled) return
        isPlayingRequested = true
        try {
            if (!requestAudioFocus()) return
            if (mediaPlayer == null) {
                val player = MediaPlayer.create(context, R.raw.traveler_memories, attributes,
                    AudioManager.AUDIO_SESSION_ID_GENERATE) ?: return release()
                mediaPlayer = player
                player.setOnErrorListener { failed, _, _ ->
                    if (failed === mediaPlayer) release()
                    true
                }
                player.isLooping = true
                applyVolume()
            }
            mediaPlayer?.start()
        } catch (_: Exception) {
            // A decoder failure must not poison the next playback session.
            release()
        }
    }

    fun pause() {
        isPlayingRequested = false
        try {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
        } catch (_: Exception) {
            release()
        }
        abandonAudioFocus()
    }

    fun resume() = start()

    // X ends the session even if paused. A stopped MediaPlayer cannot start again
    // without re-preparing it, so the next session creates a fresh one at time zero.
    fun stop() = release()

    fun release() {
        isPlayingRequested = false
        val player = mediaPlayer
        mediaPlayer = null
        try { player?.release() } catch (_: Exception) {}
        abandonAudioFocus()
    }

    fun isCurrentlyPlaying(): Boolean {
        return try {
            mediaPlayer?.isPlaying == true
        } catch (_: Exception) {
            false
        }
    }

    private fun applyVolume() {
        val vol = (baseVolume * duckMultiplier).coerceIn(0f, 1f)
        try {
            mediaPlayer?.setVolume(vol, vol)
        } catch (_: Exception) {}
    }

    private fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        if (hasAudioFocus) return true

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(this)
            .build()
        hasAudioFocus = am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (hasAudioFocus) focusRequest = request
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        val request = focusRequest
        focusRequest = null
        hasAudioFocus = false
        duckMultiplier = 1f
        applyVolume()
        if (request != null) runCatching { audioManager?.abandonAudioFocusRequest(request) }
    }

    override fun onAudioFocusChange(focusChange: Int) {
        if (focusRequest == null || !isPlayingRequested) return
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                duckMultiplier = 1.0f
                applyVolume()
                if (!isCurrentlyPlaying()) start()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckMultiplier = 0.30f
                applyVolume()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                duckMultiplier = 1.0f
                try { mediaPlayer?.pause() } catch (_: Exception) {}
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pause()
            }
        }
    }
}
