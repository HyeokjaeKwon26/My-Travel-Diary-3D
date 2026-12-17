package com.traveler.feature.atlas

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.model.MediaItem
import com.traveler.core.common.geo.GeoPoint
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test

class Diary55AndroidTest {
    @Test fun rendersChaptersAndStripsLocation() = runBlocking {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(c.getExternalFilesDir(null), "export55").apply { mkdirs() }
        val a = MediaItem("a", "android.resource://" + c.packageName + "/drawable/demo_boston",
            "MARKER-PRIVATE.jpg", "image/jpeg", 1000L, location = GeoPoint(42.35,-71.06))
        val b = a.copy(id = "b", contentUriString = a.contentUriString.replace("demo_boston","demo_niagara"))
        val set = listOf(Plate("one","2026-01-22",a,0),Plate("two","2026-08-20",b,1))
        val poster = File(out,"poster.png")
        poster.outputStream().use { stream -> Poster.print(c, set, Stock.LINEN, "2026", stream) }
        val img = checkNotNull(BitmapFactory.decodeFile(poster.path))
        check(img.width==1440 && img.height==1800)
        check(img.getPixel(720,560)!=img.getPixel(0,0))
        img.recycle()
        for (annual in listOf(true,false)) {
            val mp4 = File(out, if (annual) "annual.mp4" else "public.mp4")
            val reel = ImageReel(c, listOf(a,b), Stock.NIGHT, if(annual) "2026" else null,
                chapters=if(annual) listOf(1,2) else emptyList())
            reel.movie(mp4) {}
            val meta = MediaMetadataRetriever()
            try {
                meta.setDataSource(mp4.path)
                check(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)==null)
                check(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes")
                val ms=checkNotNull(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                check(kotlin.math.abs(ms - reel.seconds*1000)<160)
            } finally { meta.release() }
            for (file in listOf(poster,mp4)) {
                check(!String(file.readBytes(),Charsets.ISO_8859_1).contains("MARKER-PRIVATE"))
            }
        }
    }
}
