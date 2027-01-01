package com.traveler.core.tasks

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun copyExport(
    input: InputStream, output: OutputStream, size: Long, report: (Float) -> Unit = {}
) {
    require(size > 0) { "저장할 파일이 비어 있습니다." }
    val context = currentCoroutineContext()
    val buffer = ByteArray(65536)
    var copied = 0L
    while (true) {
        context.ensureActive()
        val n = input.read(buffer)
        context.ensureActive()
        if (n < 0) break
        output.write(buffer, 0, n)
        copied += n
        report((copied.toFloat() / size).coerceAtMost(1f))
    }
    check(copied == size) { "저장 도중 원본 파일이 변경되었습니다." }
    output.flush()
    context.ensureActive()
}

// ACTION_CREATE_DOCUMENT may be backed by a pipe. Never unlink an unknown provider's document.
internal suspend fun writeExhibition(
    resolver: ContentResolver, uri: Uri, file: File, progress: (Float) -> Unit
) {
    file.inputStream().use { input ->
        val stream = resolver.openFileDescriptor(uri, "wt")
            ?: error("선택한 위치에 사진전을 쓸 수 없습니다.")
        stream.use { fd ->
            val output = android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd)
            try {
                copyExport(input, output, file.length(), progress)
            } catch (failure: Throwable) {
                // Roll back bytes on seekable files. Signal the failed write on remote pipes.
                runCatching { output.channel.truncate(0) }
                runCatching { fd.closeWithError("Export interrupted") }
                throw failure
            } finally {
                output.close()
            }
        }
    }
}
