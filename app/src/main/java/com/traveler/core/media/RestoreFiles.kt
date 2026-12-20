package com.traveler.core.media

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * Reuse one reserved UUID across retries. Called only while holding TripMediaFiles.lock after
 * confirming that no committed trip owns this UUID. Never remove another operation's destination.
 */
internal class RestoreFiles(context: Context, private val id: String) {
    init { require(UUID.fromString(id).toString() == id) }
    private val staging = File(TripMediaFiles.root(context), "restore-$id")
    val target = TripMediaFiles.directory(context, id)
    private val marker = ".restore-owner"
    private var moved = false

    fun prepare(): File {
        if (target.exists()) {
            val file = File(target, marker)
            check(file.isFile && file.length() == id.length.toLong() && file.readText() == id) {
                "복원 위치에 다른 파일이 있습니다. 새 복원 작업을 시작하세요."
            }
            check(target.deleteRecursively()) { "중단된 복원 파일을 정리하지 못했습니다." }
        }
        if (staging.exists()) check(staging.deleteRecursively())
        check(staging.mkdir()) { "복원 폴더를 만들 수 없습니다." }
        return staging
    }

    fun publish(from: File) {
        require(from == staging || from.parentFile == staging)
        File(from, marker).outputStream().use { it.write(id.toByteArray()); it.fd.sync() }
        check(!target.exists() && from.renameTo(target)) { "복원한 사진 파일을 저장하지 못했습니다." }
        moved = true
    }

    fun finish(committed: Boolean) {
        if (moved) {
            if (committed) File(target,marker).delete() else target.deleteRecursively()
        }
        staging.deleteRecursively()
    }
}
