package com.traveler.core.media

import java.io.File
import java.io.FileOutputStream

/** Private, append-only recovery log. Only hashed, versioned lookup keys and descriptors.
 * The active trip snapshot stays unchanged until the entire pass has succeeded. */
internal class AnalysisJournal(private val file: File) : AutoCloseable {
    private val saved = mutableMapOf<String,String>()
    private var stream: FileOutputStream? = null
    private var written = file.length()

    init {
        if (written in 1..MAX_BYTES) runCatching {
            file.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val delimiter = line.indexOf('\t')
                    if (delimiter == 64 && line.endsWith('}')) saved[line.substring(0,64)] = line.substring(65)
                }
            }
        }
    }
    fun find(key:String): String? = saved[key]
    fun record(key:String, value:String) {
        if (written >= MAX_BYTES || key.length != 64 || saved[key] == value) return
        // A leading newline isolates a torn last write after process death.
        val data = ("\n$key\t$value").toByteArray()
        if (data.size + written > MAX_BYTES) return
        try {
            if (stream == null) {
                file.parentFile?.mkdirs()
                stream=FileOutputStream(file,true)
            }
            stream!!.write(data)
            written += data.size
        } catch (_: java.io.IOException) {
            // A full disk may prevent resuming but cannot invalidate the previous selection.
            close()
            written=MAX_BYTES
        }
    }
    override fun close() {
        runCatching { stream?.close() }
        stream=null
    }
    companion object { private const val MAX_BYTES = 24L * 1024 * 1024 }
}
