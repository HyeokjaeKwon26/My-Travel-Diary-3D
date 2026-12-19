package com.traveler.core.media

import kotlinx.coroutines.*

/**
 * Reuse the CPU interpreter between consecutive albums. A checked-out interpreter is
 * never in the idle map. Hardware delegates stay bound to their original worker.
 */
internal object LandmarkEngines {
    data class Key(val region:RegionModel,val signature:List<Long>)
    private val idle=linkedMapOf<Key,LandmarkVision.Classifier>()
    private val worker=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var timeout:Job?=null
    private var generation=0L

    @Synchronized fun take(key:Key) = idle.remove(key)

    fun giveBack(key:Key,engine:LandmarkVision.Classifier) {
        val evicted=synchronized(this) {
            val previous=idle.put(key,engine)
            val ticket=++generation
            timeout?.cancel()
            timeout=worker.launch { delay(25_000); expire(ticket) }
            previous ?: if (idle.size>2) idle.remove(idle.keys.first()) else null
        }
        evicted?.close()
    }

    private fun expire(ticket:Long) {
        val old=synchronized(this) {
            if (ticket!=generation) return
            idle.values.toList().also { idle.clear() }
        }
        old.forEach { it.close() }
    }

    fun discard(region:RegionModel?=null) {
        val old=synchronized(this) {
            idle.keys.filter { region==null || it.region==region }.mapNotNull { idle.remove(it) }
        }
        if(old.isNotEmpty()) worker.launch { old.forEach { it.close() } }
    }
}
