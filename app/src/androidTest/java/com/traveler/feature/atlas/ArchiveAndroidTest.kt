package com.traveler.feature.atlas

import com.traveler.core.media.fixtureDir

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.importtrip.PhotoJourney
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class ArchiveAndroidTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private val out=context.getExternalFilesDir(null)!!

    @Test fun sphereAndMapShareTheSameCenterEvenInSoftware()=runBlocking {
        val surface=EarthSurface.make(context)
        val view=EarthView(true,127.0,37.5)
        val sphere=surface.raster(view,301,301)
        val plane=surface.raster(view.copy(globe=false),601,301)
        assertEquals(0,Color.alpha(sphere.getPixel(0,0)))
        // Center latitude 37.5° places the top row beyond the North Pole.
        assertEquals(0,Color.alpha(plane.getPixel(0,0)))
        assertEquals(255,Color.alpha(plane.getPixel(0,150)))
        assertTrue(kotlin.math.abs(Color.red(plane.getPixel(300,150))-Color.red(sphere.getPixel(150,150)))<6)
        assertTrue((0..300 step 3).map { sphere.getPixel(it,150) }.distinct().size>30)
        if (android.os.Build.VERSION.SDK_INT>=33) assertNotNull(surface.hardware())
    }

    @Test fun photoOnlyTripSurvivesRemovedSourceAndProtectedExportsHaveNoCoordinates()=runBlocking {
        val repo=TripRepositoryImpl(TravelerDatabase.getDatabase(context))
        val source=File(fixtureDir(context),UUID.randomUUID().toString()+".jpg")
        var imported:String?=null
        try {
            val sample=MediaItem("id","android.resource://"+context.packageName+"/drawable/demo_boston",
                "demo.jpg","image/jpeg",null)
            source.outputStream().use { checkNotNull(MediaBitmapDecoder.decode(context,sample,1024,1024)).compress(Bitmap.CompressFormat.JPEG,90,it) }
            ExifInterface(source).apply {
                setLatLong(42.35,-71.06)
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,"2025:12:31 23:55:00")
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL,"-05:00")
                setAttribute(ExifInterface.TAG_USER_COMMENT,"PRIVATE-SOURCE-MARKER")
                saveAttributes()
            }
            val uri=android.net.Uri.parse(TripMediaFiles.uri(context,source))
            val trip=PhotoJourney.save(context,repo,listOf(uri,uri),null,"PRIVATE-TITLE-MARKER") {}
            imported=trip.id
            assertEquals("2025-12-31",trip.startDateIso)
            assertTrue(source.delete())
            val restored=TripMediaFiles.resolve(context,requireNotNull(repo.getTripById(trip.id)))
            val photo=restored.allMedia().single()
            assertEquals(42.35,photo.location!!.latitude,.001)
            assertNotNull(MediaBitmapDecoder.decode(context,photo,120,120))
            assertEquals(1,restored.memoryRenderModel().visits.size)
            assertTrue(runCatching { ImageReel(context,emptyList(),Stock.LINEN,null) }.isFailure)
            assertTrue(runCatching { ImageReel(context,listOf(photo.copy(mimeType="video/mp4")),Stock.LINEN,null) }.isFailure)
            val pdf=File(out,"collection.pdf")
            pdf.outputStream().use { ImageReel(context,listOf(photo,sample,sample.copy(id="third",contentUriString=sample.contentUriString.replace("demo_boston","demo_niagara"))),Stock.LINEN,"2025").pdf(it) {} }
            val mp4=File(out,"protected.mp4")
            ImageReel(context,listOf(photo),Stock.NIGHT,null).movie(mp4) {}
            val retriever=MediaMetadataRetriever()
            try {
                retriever.setDataSource(mp4.absolutePath)
                assertNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
                assertEquals("yes",retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                assertNotNull(retriever.getFrameAtTime(1800000,MediaMetadataRetriever.OPTION_CLOSEST))
            } finally { retriever.release() }
            for (f in listOf(pdf,mp4)) {
                val bytes=f.readBytes().toString(Charsets.ISO_8859_1)
                assertFalse(bytes.contains("PRIVATE-"))
                assertFalse(bytes.contains("Exif\u0000"))
            }
        } finally {
            source.delete()
            imported?.let { repo.deleteTrip(it); TripMediaFiles.delete(context,it) }
        }
    }
}
