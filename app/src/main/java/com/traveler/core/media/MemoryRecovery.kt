package com.traveler.core.media

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** A private rollback journal. A complete marker is always published before touching either
 * active file. SQLite owns the commit decision. Replay is idempotent even if killed again. */
internal class MemoryRecovery(private val dir: File, val key: String) {
    val token = UUID.randomUUID().toString()
    private val marker = File(dir,"$key.tx")
    // Route repairs have their own marker. Old .tx journals cover only photos.
    private val files = if (key.endsWith(".route")) listOf(File(dir, "$key.gz"))
        else listOf("json", "undo").map { File(dir, "$key.$it") }
    private fun backup(file:File) = File(dir,file.name+".rollback")

    fun stage() {
        check(!marker.exists()) { "이전 저장을 복구하려면 앱을 다시 여세요." }
        for (file in files) {
            if (file.exists()) file.copyTo(backup(file), overwrite=true)
            else Files.deleteIfExists(backup(file).toPath())
        }
        val tmp = File(dir,"$key.tx.new")
        tmp.outputStream().use { it.write(token.toByteArray()); it.fd.sync() }
        replace(tmp,marker)
    }

    fun finish(committed:Boolean) {
        if (!committed) for (file in files) {
            val copy = backup(file)
            if (copy.exists()) {
                val tmp = File(dir,file.name+".restoring")
                copy.copyTo(tmp,overwrite=true)
                replace(tmp,file)
            } else Files.deleteIfExists(file.toPath())
        }
        Files.deleteIfExists(marker.toPath())
        files.forEach { backup(it).delete() }
    }

    companion object {
        private fun replace(from:File,to:File) {
            Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }
        fun recover(dir:File, decision:(String)->String?) {
            for (marker in dir.listFiles().orEmpty()) {
                if (!marker.name.matches(Regex("[0-9a-f]{64}([.]route)?[.]tx"))) continue
                val key = marker.nameWithoutExtension
                MemoryRecovery(dir,key).finish(marker.readText() == decision(key))
            }
        }
    }
}
