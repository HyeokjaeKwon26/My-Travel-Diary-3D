package com.traveler.core.media

import android.os.Build
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** A GPU interpreter and its delegate must be created, called and destroyed on one thread. */
internal class LandmarkAcceleration(private val model: ByteBuffer, labelCount: Int) : Closeable {
    private val thread = Executors.newSingleThreadExecutor()
    private val accelerated = arrayOf(FloatArray(labelCount))
    private var delegate: Delegate? = null
    private var engine: Interpreter? = null
    private var attempts = 0
    private var cpuTime = 0L
    private var acceleratedTime = 0L
    private var disabled = false

    private fun open(): Interpreter? {
        for (kind in 0..1) {
            try {
                val candidate: Delegate = if (kind == 0) {
                    val allowed = CompatibilityList().use { it.isDelegateSupportedOnThisDevice }
                    if (!allowed) continue
                    GpuDelegate(org.tensorflow.lite.gpu.GpuDelegateFactory.Options().setPrecisionLossAllowed(false).setQuantizedModelsAllowed(true))
                } else {
                    if (Build.VERSION.SDK_INT < 29) continue
                    NnApiDelegate(NnApiDelegate.Options().setUseNnapiCpu(false).setAllowFp16(false)
                        .setExecutionPreference(NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED))
                }
                delegate = candidate
                return Interpreter(model.duplicate().order(model.order()),Interpreter.Options().addDelegate(candidate).setNumThreads(2))
            } catch (_: Exception) { release() }
              catch (_: LinkageError) { release() }
        }
        return null
    }

    private fun release() {
        runCatching { engine?.close() }
        engine = null
        runCatching { delegate?.close() }
        delegate = null
    }
    private fun predict(input: ByteBuffer): Boolean {
        val worker = thread.submit<Boolean> {
            engine = engine ?: open() ?: return@submit false
            input.rewind()
            engine!!.run(input, accelerated)
            (delegate as? NnApiDelegate)?.hasErrors() != true
        }
        // Never race the caller's buffer against a still running delegate on cancellation.
        var interrupted = false
        try {
            while (true) {
                try { return worker.get() }
                catch (_: InterruptedException) { interrupted = true }
                catch (_: java.util.concurrent.ExecutionException) { return false }
            }
        } finally { if (interrupted) Thread.currentThread().interrupt() }
    }
    fun run(input: ByteBuffer, output: Array<FloatArray>, cpu: () -> Unit) {
        if (disabled) return cpu()
        val comparing = attempts < 4
        val start = System.nanoTime()
        if (comparing) cpu()
        val mid = System.nanoTime()
        if (!predict(input) || accelerated[0].any { !it.isFinite() }) {
            disable()
            if (!comparing) cpu()
            return
        }
        val end = System.nanoTime()
        if (comparing) {
            if (!PhotoTriage.equivalent(output[0], accelerated[0])) {
                disable()
                return
            }
            if (attempts++ > 0) {
                cpuTime += mid-start
                acceleratedTime += end-mid
            }
            if (attempts == 4 && !PhotoTriage.worthAccelerating(cpuTime,acceleratedTime)) disable()
        } else {
            val best = accelerated[0].maxOrNull() ?: 0f
            if (best >= .77f) cpu() // CPU always confirms a possible positive.
            else accelerated[0].copyInto(output[0])
        }
    }
    private fun disable() {
        if (disabled) return
        disabled = true
        thread.execute { release() }
        thread.shutdown()
    }
    override fun close() = disable()
}
