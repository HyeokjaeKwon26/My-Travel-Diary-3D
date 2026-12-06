package com.traveler.core.model

import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class ChapterEdit(
    val title: String = "",
    val note: String = "",
    // null follows automatic selection; an empty list is an intentional text-only page.
    val photoIds: List<String>? = null
) {
    init {
        require(title.length <= 80 && note.length <= 240)
        require(photoIds == null || (photoIds.size <= 3 && photoIds.distinct() == photoIds))
    }
}

@Serializable
data class BookEdits(
    val title: String = "",
    val coverId: String? = null,
    val chapters: Map<String, ChapterEdit> = emptyMap(),
    // null derives the subtitle from this trip, "" hides it, other values are manual.
    val tripSubtitle: String? = null,
    val subtitleEnglish: Boolean = false
) {
    init {
        require((tripSubtitle?.length ?: 0) <= 100)
        require(title.length <= 80 && chapters.size <= 4002)
        require(chapters.keys.all { it == "undated" || runCatching { LocalDate.parse(it).toString() == it }.getOrDefault(false) })
    }

    fun withChapter(key: String, edit: ChapterEdit) = copy(chapters =
        if (edit == ChapterEdit()) chapters - key else chapters + (key to edit))

    fun remapIds(transform: (String) -> String) = copy(coverId = coverId?.let(transform),
        chapters = chapters.mapValues { (_, edit) -> edit.copy(photoIds = edit.photoIds?.map(transform)) })
}
