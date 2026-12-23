package com.traveler.feature.trip

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Base64OutputStream
import com.traveler.R
import com.traveler.core.media.MediaBitmapDecoder
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.UUID

internal data class ExhibitionOptions(val writing: Boolean, val places: Boolean, val dates: Boolean)

internal data class ExhibitionFrame(
    val chapter: Int, val label: String, val title: String, val note: String, val caption: String,
    val media: MediaItem?
)

internal object PhotoExhibition {
    const val MAX_CHAPTERS = 12
    private const val SLOT = "<!--EXHIBITION-->"

    fun frames(book: PhotoBook, chapters: List<BookChapter>, options: ExhibitionOptions): List<ExhibitionFrame> {
        require(chapters.size in 1..MAX_CHAPTERS)
        val visible = chapters.flatMap { it.media }.associateBy { it.id }
        val manualCover = book.trip.bookEdits.coverId?.let(visible::get)
        val cover = manualCover ?: chapters.firstNotNullOfOrNull { it.spread.firstOrNull() }
        return frames(book.title, chapters, cover, options, collection = false)
    }

    fun collectionFrames(title: String, chapters: List<BookChapter>, options: ExhibitionOptions): List<ExhibitionFrame> {
        require(chapters.size in 1..MAX_CHAPTERS)
        val cover = chapters.firstNotNullOfOrNull { it.spread.firstOrNull() }
        return frames(title.ifBlank { "나의 여행 모음집" }, chapters, cover, options, collection = true)
    }

    private fun frames(bookTitle: String, chapters: List<BookChapter>, cover: MediaItem?,
                       options: ExhibitionOptions, collection: Boolean): List<ExhibitionFrame> =
        buildList {
            add(ExhibitionFrame(0, "사진전", if (options.writing) bookTitle else "여행 사진전",
                "", "${chapters.size}개의 장", cover))
            chapters.forEachIndexed { i, ch ->
                val label = if (collection) "CHAPTER " + (i + 1).toString().padStart(2, '0')
                    else ch.dayNumber?.let { "DAY " + it.toString().padStart(2, '0') } ?: "기록"
                val title = ch.edit.title.takeIf { options.writing && it.isNotBlank() }
                    ?: ch.exportPlaces.firstOrNull()?.takeIf { options.places }
                    ?: if (collection) "여행의 순간 ${i + 1}" else ch.dayNumber?.let { "여행 ${it}일째" } ?: "날짜 미확인"
                val details = buildList {
                    if (options.dates && ch.dayNumber != null) add(ch.dateLabel)
                    if (options.places) addAll(ch.exportPlaces.filter { it != title })
                }.joinToString("  ·  ")
                val pictures = ch.spread
                for (slot in 0 until maxOf(1, pictures.size)) {
                    add(ExhibitionFrame(i + 1, label, title,
                        if (options.writing && slot == 0) ch.edit.note else "", details, pictures.getOrNull(slot)))
                }
            }
        }
    internal fun htmlText(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    // All exhibitions carry the same offline track, including collections and saved HTML.
    suspend fun render(context: Context, frames: List<ExhibitionFrame>, overview:com.traveler.feature.map.renderer.TravelMapRenderModel?=null, progress: (Int) -> Unit): File {
        val root = File(context.cacheDir, "exports/exhibitions").apply { mkdirs() }
        val expiry = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        root.listFiles()?.filter { it.isDirectory && it.lastModified() < expiry }?.forEach { it.deleteRecursively() }
        val dir = File(root, UUID.randomUUID().toString()).apply { check(mkdir()) }
        val file = File(dir, "여행-사진전.html")
        try {
            val template = context.assets.open("photo_exhibition.html").bufferedReader().use { it.readText() }
            check(SLOT in template)
            file.outputStream().buffered().use { out ->
                fun put(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
                put(template.substringBefore(SLOT).replace("<!--TITLE-->", htmlText(frames.first().title)))
                frames.forEachIndexed { index, frame ->
                    currentCoroutineContext().ensureActive()
                    progress(index)
                    put("<article data-chapter=\"${frame.chapter}\" id=\"frame-${index + 1}\"><div class=\"image\">")
                    val bitmap = frame.media?.let { MediaBitmapDecoder.decode(context, it, 1600, 1600) }
                    if (bitmap != null) {
                        try {
                            put("<img alt=\"${if (index == 0) "표지 사진" else "전시 사진"}\" src=\"data:image/jpeg;base64,")
                            Base64OutputStream(out, Base64.NO_WRAP or Base64.NO_CLOSE).use { encoded ->
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 84, encoded)) { "사진 변환에 실패했습니다." }
                            }
                            put("\">")
                        } finally { bitmap.recycle() }
                    } else {
                        val fallback = if (frame.media == null) "기록" else "사진을 읽을 수 없습니다"
                        put("<span class=\"empty\">$fallback</span>")
                    }
                    put("</div><div class=\"copy\"><span class=\"label\">${htmlText(frame.label)}</span>")
                    put("<h2>${htmlText(frame.title)}</h2>")
                    if (frame.note.isNotBlank()) put("<p class=\"note\">${htmlText(frame.note)}</p>")
                    if (frame.caption.isNotBlank()) put("<p class=\"caption\">${htmlText(frame.caption)}</p>")
                    put("</div></article>\n")
                    if (index==0 && overview!=null) {
                        val image=BookRoute.image(context,overview)
                        try {
                            put("<article data-chapter=\"0\" id=\"route-overview\"><div class=\"image\"><img alt=\"여정 요약\" src=\"data:image/png;base64,")
                            Base64OutputStream(out, Base64.NO_WRAP or Base64.NO_CLOSE).use { encoder ->
                                check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,encoder))
                            }
                            put("\" /></div><div class=\"copy\"><span class=\"label\">여정 요약</span><h2>여행의 발자취</h2></div></article>\n")
                        } finally { image.recycle() }
                    }
                }
                currentCoroutineContext().ensureActive()
                put("<audio id=\"score\" loop preload=\"none\" src=\"data:audio/mp4;base64,")
                context.resources.openRawResource(R.raw.gallery_window).use { source ->
                    Base64OutputStream(out, Base64.NO_WRAP or Base64.NO_CLOSE).use { encoded ->
                        source.copyTo(encoded)
                    }
                }
                put("\"></audio>")
                put(template.substringAfter(SLOT))
            }
            currentCoroutineContext().ensureActive()
            progress(frames.size)
            return file
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }
}
