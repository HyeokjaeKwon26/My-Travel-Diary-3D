package com.traveler.core.media

import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.importtrip.PhotoJourney
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** Opt in on an isolated emulator. Run seed against 4.0.0 then verify after adb install -r. */
class PlaceUpgradeAndroidTest {
    private val c get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val action get()=InstrumentationRegistry.getArguments().getString("placeQA")
    private val repo get()=TripRepositoryImpl(TravelerDatabase.getDatabase(c))
    private fun hash(file:File)=MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString(""){"%02x".format(it)}

    @Test fun seed() = runBlocking {
        assumeTrue(action=="seed")
        val source=File(fixtureDir(c),"qa-place.jpg")
        check(source.isFile)
        val prefs=c.getSharedPreferences("qa-journey",0)
        check(!prefs.contains("id"))
        ExifInterface(source).apply {
            setLatLong(48.8583,2.2945)
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,"2025:04:09 10:00:00")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL,"+02:00")
            saveAttributes()
        }
        val trip=PhotoJourney.save(c,repo,listOf(Uri.parse(TripMediaFiles.uri(c,source))),null,"Paris · 4.0.0") {}
        check(prefs.edit().putString("id",trip.id).putString("sha",hash(source)).commit())
        assertTrue(source.delete())
        verify()
    }

    private suspend fun verify() {
        val prefs=c.getSharedPreferences("qa-journey",0)
        val id=requireNotNull(prefs.getString("id",null))
        val trip=requireNotNull(repo.getTripById(id))
        assertEquals("Paris · 4.0.0",trip.title)
        assertEquals("2025-04-09",trip.startDateIso)
        val photo=trip.allMedia().single()
        assertEquals(48.8583,photo.location!!.latitude,.001)
        val copy=File(TripMediaFiles.directory(c,id),TripMediaFiles.name(photo))
        assertEquals(prefs.getString("sha",null),hash(copy))
        assertNotNull(MediaBitmapDecoder.decode(c,TripMediaFiles.resolveMedia(c,id,photo),120,120))
        println("Preserved $id ${hash(copy)}")
    }

    @Test fun upgraded()=runBlocking {
        assumeTrue(action=="verify")
        verify()
    }

    @Test fun allRegions()=runBlocking {
        assumeTrue(action=="regions")
        val id=requireNotNull(c.getSharedPreferences("qa-journey",0).getString("id",null))
        val trip=requireNotNull(repo.getTripById(id))
        val photo=trip.allMedia().single()
        val image=checkNotNull(MediaBitmapDecoder.decode(c,TripMediaFiles.resolveMedia(c,id,photo),512,512))
        try {
            for(model in RegionModel.entries) {
                val archive=File(c.cacheDir,"qa-${model.slug}.tgz")
                val temp=File.createTempFile("qa-region-", ".tflite", c.cacheDir)
                try {
                    model.unpack(archive.inputStream().buffered(),temp) {}
                    val result=LandmarkVision.Classifier(temp).use { it.recognize(image) }
                    if(model==RegionModel.EUROPE) assertEquals("Eiffel Tower",result?.name)
                    val keep=result?.supported(photo.location)==true
                    assertEquals(model==RegionModel.EUROPE,keep)
                    println("Loaded ${model.slug}: $result, accepted=$keep")
                } finally { temp.delete() }
            }
        } finally { image.recycle() }
    }

    @Test fun realLandmark()=runBlocking {
        assumeTrue(action=="vision")
        val id=requireNotNull(c.getSharedPreferences("qa-journey",0).getString("id",null))
        val trip=requireNotNull(repo.getTripById(id))
        val photo=trip.allMedia().single()
        val model=RegionModel.EUROPE
        val archive=File(c.cacheDir,"qa-europe.tgz")
        if (archive.exists()) {
            model.unpack(archive.inputStream().buffered(),model.file(c)) {}
            archive.delete()
        } else model.install(c) {}
        assertTrue(model.installed(c))
        val image=checkNotNull(MediaBitmapDecoder.decode(c,TripMediaFiles.resolveMedia(c,id,photo),512,512))
        val candidate=LandmarkVision.Classifier(model.file(c)).use { it.recognize(image) }
        image.recycle()
        println("Visual prediction $candidate")
        assertEquals("Eiffel Tower",candidate?.name)
        val prepared=tripMemoryStore(c,id).prepare(trip,true)
        val shot=prepared.memoryPhotos().single()
        assertTrue(PlaceStories().scene(shot).corroborated)
        assertEquals("Eiffel Tower",shot.visualFeatures?.subjectCandidate)
        verify()
    }
}
