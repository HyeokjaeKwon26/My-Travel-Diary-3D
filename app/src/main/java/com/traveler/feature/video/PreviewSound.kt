package com.traveler.feature.video

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import java.io.Closeable
import kotlinx.coroutines.*

/** The audio head is the clock. Buffering or a slow frame never advances the song twice. */
internal class PreviewSound private constructor(
    private val manager: AudioManager, private val request: AudioFocusRequest,
    private val player: AudioTrack, private val mixer: ClipAudioMixer,
    private val run: PreviewRun, private val total: Long
) : Closeable {
    private var next = FilmPcm.sample(run.start)
    private val end = FilmPcm.sample(run.span.end)
    private val buffer = ByteArray(4096)
    private val origin = FilmPcm.sample(run.span.start)
    @Volatile private var failed = false
    private var head = 0L
    private var advancedAt = System.nanoTime()

    private suspend fun feed(): Boolean {
        if (next >= end) {
            if (run.loop == null) return false
            next = origin
            mixer.seek(next)
        }
        val count = minOf((end - next) * FilmPcm.FRAME, buffer.size.toLong()).toInt()
        if (count <= 0) return false
        val pcm = if (count == buffer.size) buffer else ByteArray(count)
        mixer.read(pcm, next)
        FilmPcm.fade(pcm, next, total)
        var sent = 0
        while (sent < count) {
            currentCoroutineContext().ensureActive()
            val n = player.write(pcm, sent, count - sent, AudioTrack.WRITE_NON_BLOCKING)
            check(n >= 0)
            if (n == 0) delay(5) else sent += n
        }
        next += count / FilmPcm.FRAME
        return true
    }

    suspend fun start() {
        mixer.seek(next)
        check(feed())
        if (run.rate != 1f) player.playbackParams = PlaybackParams().setPitch(1f).setSpeed(run.rate)
        player.play()
        advancedAt = System.nanoTime()
    }

    suspend fun stream() {
        try {
            while (currentCoroutineContext().isActive && feed()) Unit
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }

    fun position(): Double {
        val frames = player.playbackHeadPosition.toLong() and 0xffffffffL
        if (frames != head) { head = frames; advancedAt = System.nanoTime() }
        check(!failed && System.nanoTime() - advancedAt < 2_000_000_000L)
        return if (run.loop == null && frames + FilmPcm.sample(run.start) >= end - 1)
            run.span.length.toDouble() else frames.toDouble() / FilmPcm.RATE
    }

    override fun close() {
        runCatching { player.pause() }
        runCatching { player.flush() }
        runCatching { player.release() }
        runCatching { mixer.close() }
        runCatching { manager.abandonAudioFocusRequest(request) }
    }

    companion object {
        fun open(context: Context, plan: FilmPlan, run: PreviewRun, job: Job, lost: () -> Unit): PreviewSound {
            val manager = context.getSystemService(AudioManager::class.java)
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
            val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs).setOnAudioFocusChangeListener({ change ->
                    if (change < 0 && job.isActive) lost()
                }, Handler(Looper.getMainLooper())).build()
            check(manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            var track: AudioTrack? = null
            try {
                val min = AudioTrack.getMinBufferSize(FilmPcm.RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT)
                track = AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(FilmPcm.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
                ).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(24576, min * 2)).build()
                check(track.state == AudioTrack.STATE_INITIALIZED)
                val mixer = ClipAudioMixer(context, plan.timeline, run.music) { job.ensureActive() }
                return PreviewSound(manager, focus, track, mixer, run, FilmPcm.sample(plan.seconds))
            } catch (e: Throwable) {
                track?.release()
                manager.abandonAudioFocusRequest(focus)
                throw e
            }
        }
    }
}
