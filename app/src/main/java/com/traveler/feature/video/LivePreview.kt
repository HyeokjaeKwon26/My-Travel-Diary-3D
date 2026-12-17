package com.traveler.feature.video

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlin.math.*

/** Called on the renderer's dedicated thread. Never buffer a second of decoded pictures.
 * A late frame skips to the audio head, rather than delaying all subsequent frames. */
internal suspend fun FilmFrames.play(
    context: Context, plan: FilmPlan, run: PreviewRun,
    onFocusLost: () -> Unit, onSilent: suspend () -> Unit,
    display: suspend (Float, Bitmap) -> Unit
) = coroutineScope {
    val job = coroutineContext.job
    prepare(plan.seconds) { job.ensureActive() }
    display(run.start, draw(run.start))
    job.ensureActive()
    // On first play, warm the moving scene before acquiring the audio clock. A software
    // GL driver can otherwise stall the first second of music on shader compilation.
    val entry = (plan.timeline.titleCard?.durationSeconds ?: 0f) + .92f
    if (run.start < entry && entry < run.span.end && entry < plan.seconds - 2f) {
        warmMovement(entry)
        job.ensureActive()
    }
    var sound: PreviewSound? = null
    var audio: Job? = null
    var elapsed = 0.0
    try {
        if (run.sound) {
            try {
                val track = PreviewSound.open(context, plan, run, job, onFocusLost)
                sound = track
                track.start()
                audio = launch(Dispatchers.IO) { track.stream() }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                sound?.close()
                sound = null
                onSilent()
            }
        }
        var epoch = System.nanoTime()
        var previous = run.start
        while (isActive) {
            val now = System.nanoTime()
            try {
                elapsed = sound?.position() ?: ((now - epoch) * 1e-9 * run.rate)
            } catch (_: Exception) {
                audio?.cancelAndJoin()
                sound?.close()
                sound = null
                epoch = now - (elapsed * 1e9 / run.rate).toLong()
                onSilent()
            }
            val time = run.at(elapsed)
            val last = run.loop == null && time >= run.span.end
            if (!last && time >= previous && time - previous < run.rate / 30.5f) {
                delay(4)
                continue
            }
            val bitmap = draw(time)
            if (!isActive) { bitmap.recycle(); break }
            display(time, bitmap)
            previous = time
            if (last) break
        }
    } finally {
        withContext(NonCancellable) {
            audio?.cancelAndJoin()
            sound?.close()
        }
    }
}
