package com.traveler.core.media

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest

/** Hash bytes under the ZIP reader, including read-ahead and directory records, up to the same cap as preview. */
internal class BackupInput(source: InputStream) : FilterInputStream(source) {
    private val digest = MessageDigest.getInstance("SHA-256")
    private var count = 0L

    override fun read(): Int = `in`.read().also { value ->
        if (value >= 0) {
            account(1)
            digest.update(value.toByte())
        }
    }

    override fun read(bytes: ByteArray, off: Int, len: Int): Int = `in`.read(bytes, off, len).also { n ->
        if (n > 0) {
            account(n)
            digest.update(bytes, off, n)
        }
    }

    private fun account(n: Int) {
        count += n
        require(count <= BackupCatalog.MAX_ARCHIVE) { "백업 파일이 허용 크기를 초과했습니다." }
    }

    suspend fun requireDigest(expected: String) {
        val buffer = ByteArray(128 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            if (read(buffer) < 0) break
        }
        check(digest.digest().fastDigestHex() == expected) { "선택 후 백업 파일이 바뀌었습니다. 다시 선택하세요." }
    }
}
