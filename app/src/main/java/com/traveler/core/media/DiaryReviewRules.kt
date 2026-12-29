package com.traveler.core.media

import java.time.Instant
import java.time.ZoneId

internal object DiaryReviewRules {
    fun visitDay(epoch: Long, zone: String?, start: String, end: String): String {
        val local = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return start
        return Instant.ofEpochMilli(epoch).atZone(local).toLocalDate().toString().coerceIn(start, end)
    }

    fun resultingCount(original: Int, additions: Set<String>, excluded: Set<String>) =
        original + additions.count { it !in excluded }
}

// Restore rewrites the URI and row key. Restrict matching to automatic suggestions.
internal fun com.traveler.core.model.MediaItem.suggestionIdentity(): String =
    when {
        timestampEpochMs != null && fileName.isNotBlank() -> "capture:$timestampEpochMs:$mimeType:$fileName"
        contentUriString.isNotBlank() -> "uri:$contentUriString"
        else -> "media:$id"
    }
