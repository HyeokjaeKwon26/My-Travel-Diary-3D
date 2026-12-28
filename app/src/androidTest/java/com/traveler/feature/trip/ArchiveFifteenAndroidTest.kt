package com.traveler.feature.trip

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.model.*
import com.traveler.feature.atlas.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArchiveFifteenAndroidTest {
    @Test fun standaloneDocumentContainsOnlyRenderedMediaAndEscapedText() = runBlocking {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val id=UUID.randomUUID().toString()
        val item=MediaItem("secret-id","content://private/123","secret-name.jpg","image/jpeg",1000L)
        val folder=TripMediaFiles.directory(c,id)
        check(folder.mkdirs())
        val source=File(folder,TripMediaFiles.name(item))
        val output=File(c.cacheDir,"test-$id.html")
        try {
            val bitmap=Bitmap.createBitmap(80,48,Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff889933.toInt())
            source.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)) }
            bitmap.recycle()
            val date="2026-01-01"
            val trip=Trip(id,"A & B",date,date,0.0)
            val chapter=BookChapter(date,1,0,emptyList(),1,0.0,listOf(item),listOf(item),
                ChapterEdit(note="일기 <script>"))
            val book=PhotoBook(trip,listOf(chapter))
            BookArchive.save(c,book,Uri.fromFile(output)) { _,_ -> }
            val html=output.readText()
            assertTrue("A &amp; B" in html && "일기 &lt;script&gt;" in html)
            assertTrue("secret-" !in html && "content://" !in html)
            val bytes=Base64.decode(html.substringAfter("base64,").substringBefore("\""),Base64.DEFAULT)
            val sample=checkNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
            assertEquals(80,sample.width)
            sample.recycle()
            check(source.delete())
            assertTrue(runCatching { BookArchive.save(c,book,Uri.fromFile(output)) { _,_ -> } }.isFailure)
            assertEquals(html,output.readText())
        } finally {
            source.delete(); folder.delete(); output.delete()
        }
        Unit
    }
    @Test fun routeCardHasNoBridgeThroughHiddenPlace() {
        val path=listOf(-.3,-.2,.2,.3).map { GeoPoint(0.0,it) }
        val card=PublicRoute.build(sequenceOf(path),listOf(GeoPoint(0.0,0.0)),500).card()
        try {
            assertEquals(card.getPixel(0,0),card.getPixel(540,490))
            assertNotEquals(card.getPixel(0,0),card.getPixel(130,490))
        } finally { card.recycle() }
    }
}
