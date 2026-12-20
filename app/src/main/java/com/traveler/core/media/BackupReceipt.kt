package com.traveler.core.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.security.MessageDigest

/** Private receipts only. Do not include provider locations in exported journeys. */
@Serializable
internal data class BackupReceipt(
    val uri: String,
    val digest: String,
    val writtenAt: Long,
    val photos: Int,
    val bytes: Long,
    val manifest: String? = null
) {
    val kind get() = if (manifest == null) "ZIP" else "분할 백업"

    /** Hash exactly the copy the writer verified. File names, timestamps or length alone cannot prove that. */
    suspend fun verify(context: Context) = withContext(Dispatchers.IO) {
        val location = Uri.parse(uri)
        require(location.scheme == "content" && digest.matches(Regex("[a-f0-9]{64}")))
        if (manifest != null) {
            require(manifest == "mtd-$digest.travel-parts.json")
            FolderArchive(context, location).verify(manifest) { _, _ -> }
        } else {
            require(bytes > 0)
            val hash = MessageDigest.getInstance("SHA-256")
            var read = 0L
            val buffer = ByteArray(128 * 1024)
            checkNotNull(context.contentResolver.openInputStream(location)).use { input ->
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    read += count
                    check(read <= bytes)
                    hash.update(buffer, 0, count)
                }
            }
            check(read == bytes && hash.digest().fastDigestHex() == digest) { "백업 파일이 변경되었거나 손상되었습니다." }
        }
    }
}

internal enum class BackupCheck(val text: String) {
    CURRENT("원본과 백업 일치"),
    FIRST("사진 포함 백업 필요"),
    CHANGED("기록이나 원본 변경"),
    ORIGINAL("원본 접근 확인 필요"),
    DESTINATION("백업 파일·권한 재확인 필요"),
    UNKNOWN("백업 위치를 다시 지정해 주세요")
}
