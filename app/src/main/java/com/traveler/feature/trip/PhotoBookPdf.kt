package com.traveler.feature.trip

import com.traveler.core.model.resolvedSubtitle
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.traveler.core.media.MediaBitmapDecoder
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.roundToInt

internal object PhotoBookPdf {
    const val CHAPTERS_PER_VOLUME = 12
    private val paper = Color.rgb(249, 247, 240)
    private val ink = Color.rgb(27, 51, 43)
    private val muted = Color.rgb(68, 94, 80)
    private val line = Color.rgb(198, 204, 190)
    private val accent = Color.rgb(173, 88, 54)

    suspend fun write(context: Context, book: PhotoBook, chapters: List<BookChapter>, places: Boolean,
                      destination: Uri, writing: Boolean = true, route:Boolean = false, progress: (Int, Int) -> Unit) {
        require(chapters.size in 1..CHAPTERS_PER_VOLUME) { "저장할 장을 다시 선택하세요." }
        val temp = File.createTempFile("photobook-", ".pdf", context.cacheDir)
        try {
            val doc = PdfDocument()
            try {
                val pages = chapters.flatMap { ch ->
                    val text = ch.edit.note.takeIf { writing && it.isNotBlank() }
                    val parts = text?.let(::splitNote).orEmpty()
                    listOf(ch to parts.firstOrNull()) + parts.drop(1).map { ch to it }
                }
                val map=BookRoute.plan(book.trip,chapters.map { it.key }.toSet(),places,route)
                val offset=if (map==null) 1 else 2
                val total = pages.size + offset
                for (index in 0 until total) {
                    currentCoroutineContext().ensureActive()
                    progress(index, total)
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                    try {
                        val c = page.canvas
                        c.drawColor(paper)
                        if (index == 0) cover(context, c, book, chapters, places, writing)
                        else if (index==1 && map!=null) {
                            label(c, "여행의 발자취", 36, 64, 520, 34, ink, serif=true)
                            label(c, "방문지 "+map.visits.size+"곳  ·  이동 순서", 36, 126, 520, 15, accent)
                            val image = BookRoute.image(context,map)
                            try { c.drawBitmap(image,null,Rect(36,184,559,547),Paint(Paint.FILTER_BITMAP_FLAG)) }
                            finally { image.recycle() }
                            label(c, map.visits.joinToString("   →   ") { it.placeName.orEmpty() },
                                36,582,523,17,ink,6,serif=true)
                        } else {
                            val (ch, note) = pages[index - offset]
                            if (index > offset && pages[index - offset - 1].first.key == ch.key) {
                                label(c, ch.dateLabel, 36, 40, 523, 16, accent, bold = true)
                                label(c, note.orEmpty(), 36, 110, 523, 16, ink, 26, serif = true)
                            } else chapter(context, c, ch, places, writing, note)
                        }
                        c.drawLine(36f, 787f, 559f, 787f, Paint().apply { color = line })
                        label(c, "MY TRAVEL DIARY", 36, 799, 380, 10, muted)
                        label(c, "${index + 1} / $total", 496, 797, 64, 12, muted)
                    } finally { doc.finishPage(page) }
                }
                currentCoroutineContext().ensureActive()
                temp.outputStream().use(doc::writeTo)
            } finally { doc.close() }
            currentCoroutineContext().ensureActive()
            context.contentResolver.openOutputStream(destination, "wt")?.use { output ->
                temp.inputStream().use { it.copyTo(output) }
            } ?: error("선택한 위치에 PDF를 쓸 수 없습니다.")
            progress(1, 1)
        } finally { temp.delete() }
    }

    private fun cover(ctx: Context, c: Canvas, book: PhotoBook, chapters: List<BookChapter>, places: Boolean, writing: Boolean) {
        label(c, "여행 사진책", 36, 30, 260, 16, muted, bold = true)
        label(c, "${book.trip.startDateIso}   —   ${book.trip.endDateIso}", 36, 65, 520, 15, accent)
        label(c, if (writing) book.title else "여행 사진책", 34, 103, 525, 40, ink, 2, serif = true)
        val subtitle = if (places && !com.traveler.feature.video.ExportPrivacy.sensitive(book.subtitle) &&
            chapters.size == book.chapters.size && chapters.all { it.places == it.exportPlaces }) book.subtitle
            else book.trip.resolvedSubtitle(includePlaces = false)
        if ((writing || book.trip.bookEdits.tripSubtitle == null) && subtitle.isNotBlank())
            label(c, subtitle, 36, 207, 522, 15, muted)
        val image = book.coverFor(chapters,selectedOnly=true)
        if (image != null) photo(ctx, c, image, Rect(36, 240, 559, 666))
        else {
            c.drawRect(36f, 240f, 559f, 666f, Paint().apply { color = ink })
            label(c, chapters.first().dateLabel, 59, 490, 470, 48, paper, serif = true)
            label(c, chapters.last().dateLabel, 59, 573, 470, 27, paper, serif = true)
        }
        label(c, "수록한 장 ${chapters.size}개", 36, 703, 520, 20, muted, serif = true)
    }

    private fun chapter(ctx: Context, c: Canvas, ch: BookChapter, places: Boolean, writing: Boolean, note: String?) {
        label(c, ch.dayNumber?.let { "DAY   %02d".format(it) } ?: "날짜 미확인", 36, 31, 250, 16, accent, bold = true)
        label(c, ch.dateLabel, 406, 32, 153, 13, muted)
        val title = ch.edit.title.takeIf { writing && it.isNotBlank() } ?: ch.exportPlaces.firstOrNull()?.takeIf { places }
            ?: ch.dayNumber?.let { "여행 ${it}일째" } ?: "날짜 미확인"
        label(c, title, 35, 82, 524, 32, ink, 2, serif = true)
        label(c, ch.stats, 36, 191, 523, 14, muted, 2)
        val pictures = ch.spread
        if (note != null) label(c, note, 36, 237, 523, 16, ink, 5, serif = true)
        val top = if (note == null) 251 else 365
        if (pictures.isNotEmpty()) {
            photo(ctx, c, pictures.first(), Rect(36, top, 559, if (pictures.size == 1) 688 else 542))
            if (pictures.size >= 2) photo(ctx, c, pictures[1], Rect(36, 551, if (pictures.size == 2) 559 else 292, 688))
            if (pictures.size == 3) photo(ctx, c, pictures[2], Rect(302, 551, 559, 688))
            if (places) label(c, ch.exportPlaces.filter { it != title }.joinToString("   ·   "), 36, 702, 523, 16, ink, 3)
        } else {
            c.drawLine(36f, top.toFloat(), 559f, top.toFloat(), Paint().apply { color = line })
            if (places && ch.exportPlaces.isNotEmpty()) {
                ch.exportPlaces.take(6).forEachIndexed { i, name ->
                    label(c, "%02d".format(i + 1), 36, top + 35 + i * 56, 40, 14, accent)
                    label(c, name, 91, top + 28 + i * 56, 467, 23, ink, serif = true)
                }
                if (ch.exportPlaces.size > 6) label(c, "외 ${ch.exportPlaces.size - 6}곳", 91, 720, 450, 15, muted)
            } else if (note == null) label(c, "이 장에 수록한 사진이 없습니다.", 36, top + 40, 520, 20, muted)
        }
    }

    // Preserve every line, including explicit paragraph breaks, when a note runs past its photo page.
    private fun splitNote(text: String): List<String> {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16f; typeface = Typeface.SERIF }
        val parts = mutableListOf<String>()
        var remaining = text
        while (remaining.isNotEmpty()) {
            val layout = StaticLayout.Builder.obtain(remaining, 0, remaining.length, paint, 523)
                .setIncludePad(false).build()
            val count = minOf(if (parts.isEmpty()) 5 else 26, layout.lineCount)
            val end = layout.getLineEnd(count - 1)
            parts += remaining.substring(0, end).removeSuffix("\n")
            remaining = remaining.substring(end)
        }
        return parts
    }

    private fun photo(ctx: Context, c: Canvas, media: MediaItem, dest: Rect) {
        val bitmap = MediaBitmapDecoder.decode(ctx, media, dest.width() * 2, dest.height() * 2)
        if (bitmap == null) {
            c.drawRect(dest, Paint().apply { color = line })
            label(c, "미리보기를 읽을 수 없습니다", dest.left + 10, dest.centerY() - 12, dest.width() - 20, 13, ink)
            return
        }
        try {
            val scale = minOf(bitmap.width.toFloat() / dest.width(), bitmap.height.toFloat() / dest.height())
            val w = (dest.width() * scale).roundToInt().coerceIn(1, bitmap.width)
            val h = (dest.height() * scale).roundToInt().coerceIn(1, bitmap.height)
            val x = (bitmap.width - w) / 2
            val y = (bitmap.height - h) / 2
            c.drawBitmap(bitmap, Rect(x, y, x + w, y + h), dest, Paint(Paint.FILTER_BITMAP_FLAG))
        } finally { bitmap.recycle() }
    }

    private fun label(canvas: Canvas, text: String, x: Int, y: Int, width: Int, size: Int,
                      color: Int, lines: Int = 1, serif: Boolean = false, bold: Boolean = false) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size.toFloat()
            typeface = Typeface.create(if (serif) "serif" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END).build()
        canvas.save()
        canvas.translate(x.toFloat(), y.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }
}
