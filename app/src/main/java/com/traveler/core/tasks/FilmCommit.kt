package com.traveler.core.tasks

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.UUID

/** The private receipt is durable before the single publication rename. Never overwrite an existing movie. */
internal class FilmCommit(
    filesDir: File, operationId: String, tripId: String, options: Map<String, String>,
    private val validate: (File) -> Boolean
) {
    private val id = UUID.fromString(operationId).toString()
    val output = File(filesDir, "finished_videos/$id.mp4")
    private val receipt = File(filesDir, "film_commits/$id")
    private val signature = buildString {
        append(tripId.length).append(':').append(tripId)
        for ((k,v) in options.toSortedMap()) append(k.length).append(':').append(k).append(v.length).append(':').append(v)
    }

    private fun fingerprint(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        hash.update(signature.toByteArray())
        hash.update(0.toByte())
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                hash.update(buf, 0, n)
            }
        }
        return file.length().toString() + " " + hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun recover(): File? {
        if (!output.exists()) return null
        check(output.isFile && output.length() > 0 && receipt.length() in 1L..128L &&
            receipt.readText() == fingerprint(output) && validate(output)) {
            "기존 영상과 작업 기록이 일치하지 않습니다. 보관함에서 확인하고 새로 제작하세요."
        }
        return output
    }

    fun publish(source: File, checkpoint: (Int) -> Unit = {}): File {
        recover()?.let { return it }
        check(source.isFile && source.length() > 0 && validate(source)) { "완성 영상을 확인할 수 없습니다." }
        checkpoint(1)
        val proof = fingerprint(source)
        checkpoint(2)
        output.parentFile!!.mkdirs()
        receipt.parentFile!!.mkdirs()
        val temp = File(receipt.path + ".pending")
        FileOutputStream(temp).use { it.write(proof.toByteArray()); it.fd.sync() }
        checkpoint(3)
        Files.move(temp.toPath(), receipt.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        checkpoint(4)
        check(!output.exists())
        Files.move(source.toPath(), output.toPath(), ATOMIC_MOVE)
        checkpoint(5)
        return output
    }
}
