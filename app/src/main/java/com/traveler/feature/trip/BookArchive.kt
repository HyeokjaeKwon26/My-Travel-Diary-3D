package com.traveler.feature.trip

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import com.traveler.core.media.MediaBitmapDecoder
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.model.BookEdits
import com.traveler.core.model.MediaItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.Writer
import java.security.DigestOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.*

/** Respect deliberate text-only chapters, custom image order, stars and the cover. */
internal fun PhotoBook.arrangeChapters():BookEdits {
    val changed=trip.bookEdits.chapters.toMutableMap()
    for (day in chapters) {
        if (day.edit.photoIds!=null || day.media.isEmpty()) continue
        val images=day.media.sortedBy { it.timestampEpochMs ?: Long.MAX_VALUE }
        val chosen=mutableListOf<MediaItem>()
        for (photo in PhotoBook.automaticSpread(images)) if (photo.isRepresentative) chosen.add(photo)
        for (part in 0..2) {
            if (chosen.size==3) break
            val group=images.subList(images.size*part/3,images.size*(part+1)/3)
            if (group.any { it in chosen }) continue
            val candidates=group.filter { next -> chosen.none {
                com.traveler.core.media.RepresentativeMediaSelector.visuallyDuplicate(it,next)
            } }
            PhotoBook.automaticSpread(candidates).firstOrNull()?.let { chosen.add(it) }
        }
        for (photo in day.spread) {
            if (chosen.size>=3) break
            if (chosen.none { it.id==photo.id ||
                com.traveler.core.media.RepresentativeMediaSelector.visuallyDuplicate(it,photo) }) chosen.add(photo)
        }
        val ids=chosen.sortedBy { it.timestampEpochMs ?: Long.MAX_VALUE }.map { it.id }
        if (ids.isNotEmpty() && ids!=day.spread.map { it.id }) changed[day.key]=day.edit.copy(photoIds=ids)
    }
    return trip.bookEdits.copy(chapters=changed)
}

internal fun bookText(text:String)=text.replace("&","&amp;").replace("<","&lt;")
    .replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")

/** Static self-contained reading copy. No scripts, remote fonts, paths, GPS or original EXIF.
 * Decode one bounded image at a time and never publish a partially rendered chapter. */
internal object BookArchive {
    internal suspend fun render(book:PhotoBook,out:Writer,jpeg:(MediaItem)->String,progress:(Int,Int)->Unit) {
        val title=bookText(book.title)
        out.write("""<!doctype html><html lang="ko"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
<title>$title</title><style>
body{margin:0;background:#faf7ef;color:#153a35;font:17px/1.7 system-ui;word-break:keep-all;overflow-wrap:anywhere}
main{margin:auto;max-width:840px;padding:5vw}header{padding:40px 0}
h1,h2{font-family:Georgia,serif;line-height:1.2}h1{font-size:clamp(32px,7vw,68px)}
section{border-top:1px solid #a6b9a9;padding:42px 0;break-before:page}
small{color:#90542c;letter-spacing:.08em}p{white-space:pre-wrap}
figure{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin:0}
img{width:100%;max-height:80vh;object-fit:contain}img:first-child{grid-column:1/-1}
</style><main><header><small>MY TRAVEL DIARY</small><h1>$title</h1><p>${bookText(book.subtitle)}</p></header>""")
        fun photo(item:MediaItem) {
            val data=jpeg(item)
            require(data.isNotEmpty())
            out.write("<img loading=\"lazy\" alt=\"여행 사진\" src=\"data:image/jpeg;base64,")
            out.write(data)
            out.write("\">")
        }
        book.cover?.let(::photo)
        for ((index,ch) in book.chapters.withIndex()) {
            currentCoroutineContext().ensureActive()
            out.write("<section><small>${bookText(ch.dateLabel)}</small><h2>${bookText(ch.heading)}</h2>")
            out.write("<p>${bookText(ch.edit.note)}</p><figure>")
            for (item in ch.spread) { currentCoroutineContext().ensureActive(); photo(item) }
            out.write("</figure></section>")
            progress(index+1,book.chapters.size)
        }
        out.write("</main></html>")
    }

    suspend fun save(c:Context,book:PhotoBook,dest:Uri,progress:(Int,Int)->Unit)=withContext(Dispatchers.IO) {
        val tmp=File.createTempFile("book-", ".html",c.cacheDir)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            DigestOutputStream(tmp.outputStream(),digest).bufferedWriter(Charsets.UTF_8).use { writer ->
                render(book,writer,{ item ->
                    check(c.cacheDir.usableSpace>24L*1024*1024) { "보관본을 만들 여유 공간이 필요합니다." }
                    val photo=TripMediaFiles.resolveMedia(c,book.trip.id,item)
                    val bitmap=checkNotNull(MediaBitmapDecoder.decode(c,photo,1280,1280)) { "읽을 수 없는 사진이 있습니다. 사진 연결을 확인하세요." }
                    try {
                        val bytes=ByteArrayOutputStream()
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG,87,bytes))
                        Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP)
                    } finally { bitmap.recycle() }
                },progress)
            }
            val expected=digest.digest()
            currentCoroutineContext().ensureActive()
            checkNotNull(c.contentResolver.openOutputStream(dest,"wt")).use { out ->
                tmp.inputStream().use { it.copyTo(out) }
            }
            checkNotNull(c.contentResolver.openInputStream(dest)).use { input ->
                val buffer=ByteArray(65536)
                var seen=0L
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=input.read(buffer); if(n<0) break
                    seen+=n; check(seen<=tmp.length())
                    digest.update(buffer,0,n)
                }
                check(expected.contentEquals(digest.digest())) { "저장된 보관본이 일치하지 않습니다." }
            }
        } finally { tmp.delete() }
    }
}
