package com.traveler.core.media

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

internal enum class FramePolicy { SERIAL, PIPELINE, PREFETCH;
    fun forBursts(candidates: Int, cores: Int, headroom: Long) =
        if (this == PIPELINE && candidates >= 12 && cores >= 2 && headroom > 96L * 1024 * 1024)
            PREFETCH else this

    companion object {
        fun choose(count:Int, cores:Int, headroom:Long, powerSave:Boolean, hot:Boolean, lowBattery:Boolean) = when {
            hot || lowBattery || powerSave || headroom < 48L*1024*1024 -> SERIAL
            count >= 96 && cores >= 6 && headroom > 160L*1024*1024 -> PREFETCH
            else -> PIPELINE
        }
        fun device(c:android.content.Context,count:Int):FramePolicy {
            val r=Runtime.getRuntime()
            val power=c.getSystemService(android.os.PowerManager::class.java)
            val battery=c.getSystemService(android.os.BatteryManager::class.java)
            val low=runCatching { battery != null && !battery.isCharging &&
                battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..15 }.getOrDefault(false)
            val hot=android.os.Build.VERSION.SDK_INT>=29 && (power?.currentThermalStatus ?: 0)>=3
            return choose(count,r.availableProcessors(),r.maxMemory()-r.totalMemory()+r.freeMemory(),
                power?.isPowerSaveMode==true,hot,low)
        }
    }
}

/** Sample phone conditions only at drained boundaries. No in-flight task changes
 * owner on a thermal transition, and order is preserved across windows. */
internal suspend fun <T:Any> adaptiveAnalysis(
    indices:List<Int>,read:(Int)->T,release:(T)->Unit,initial:FramePolicy,
    sample:()->FramePolicy, activate:(FramePolicy)->Unit,consume:suspend (Int,T)->Unit
) {
    var start=0
    var active=initial
    var cool=0
    while (start<indices.size) {
        currentCoroutineContext().ensureActive()
        if (start>0) {
            val next=sample()
            when {
                next.ordinal<=active.ordinal -> { active=next; cool=0 }
                ++cool>=2 -> { active=FramePolicy.entries[active.ordinal+1]; cool=0 }
            }
        }
        activate(active)
        val end=minOf(indices.size,start+if (active==FramePolicy.SERIAL) 16 else 48)
        analyzeWindow(indices.subList(start,end),read,release,active,consume)
        start=end
    }
}

/** The consumer or the cancelled channel owns the input frame, never both. */
internal suspend fun <T : Any> analyzeWindow(
    indices: List<Int>,
    read: (Int) -> T,
    release: (T) -> Unit,
    policy:FramePolicy=FramePolicy.PIPELINE,
    consume: suspend (Int, T) -> Unit
) = coroutineScope {
    if (policy==FramePolicy.SERIAL) {
        for(i in indices) {
            ensureActive()
            val frame=read(i)
            try { ensureActive(); consume(i,frame) } finally { release(frame) }
            yield()
        }
        return@coroutineScope
    }
    val slots=if(policy==FramePolicy.PREFETCH) 1 else 0
    val channel = Channel<T>(capacity = slots, onUndeliveredElement = release)
    val producer = launch(Dispatchers.IO) {
        for (i in indices) {
            ensureActive()
            channel.send(read(i))
        }
    }
    try {
        for (i in indices) {
            val input = channel.receive()
            try { consume(i,input) } finally { release(input) }
        }
    } finally {
        channel.cancel()
        producer.cancel()
    }
}
