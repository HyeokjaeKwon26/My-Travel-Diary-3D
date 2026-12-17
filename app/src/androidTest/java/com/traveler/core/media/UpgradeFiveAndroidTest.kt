package com.traveler.core.media

import android.content.ContentValues
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.core.tasks.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.VectorInk
import kotlinx.coroutines.*
import org.junit.*
import java.io.File
import java.time.Instant

/** Only for the isolated, disposable API 36 emulator with the six public map fixtures. */
class UpgradeFiveAndroidTest {
    private val c get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Before fun fixture() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("qaV5")=="isolated")
    }

    @Test fun onlineToOffline() = runBlocking {
        if (InstrumentationRegistry.getArguments().getString("tileNetwork")!="on") {
            Assume.assumeTrue("Explicit network test only",false)
        }
        val folder = java.nio.file.Files.createTempDirectory(c.cacheDir.toPath(),"qa-tiles").toFile()
        val worker = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val key = com.traveler.feature.map.environment.GeoDetail.Key(14,13971,6344)
        val view = com.traveler.feature.map.environment.GeoDetail(folder,true,JourneyTheme.REALM,worker) {}
        try {
            view.viewport(listOf(key))
            delay(300)
            check(folder.listFiles().isNullOrEmpty())
            view.allow(true)
            withTimeout(35000) { while (view.revision==0L) delay(150) }
            view.allow(false)
            val tile = File(folder,key.name)
            check(tile.length()>0)
            val frozen = com.traveler.feature.map.environment.GeoDetail(folder,false,JourneyTheme.REALM,worker) {}
            val image = Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
            for (layer in listOf(view,frozen)) {
                image.eraseColor(Color.TRANSPARENT)
                check(layer.draw(Canvas(image),key.x/16384.0,key.y/16384.0,1/16384.0,1/16384.0))
                val pixels=IntArray(256*256)
                image.getPixels(pixels,0,256,0,0,256,256)
                check(pixels.count { it!=0 }>1000)
            }
            image.recycle()
        } finally {
            worker.cancel()
            folder.listFiles()?.forEach { it.delete() }
            folder.delete()
        }
        Unit
    }

    @Test fun regions() {
        val output=File(c.getExternalFilesDir(null),"regions").apply { mkdirs() }
        for (city in listOf("seoul","jeju","tokyo","alps","canyon","amazon")) {
            val bytes=File(c.filesDir,"$city.pbf").readBytes()
            for (theme in JourneyTheme.entries.filter { it.styled }) {
                val image=VectorInk.draw(bytes,theme)
                val pixels=IntArray(384*384)
                image.getPixels(pixels,0,384,0,0,384,384)
                check(pixels.count { it!=0 }>100) { "$city $theme empty" }
                File(output,"$city-${theme.id}.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
                image.recycle()
            }
        }
        check(runCatching { VectorInk.draw(byteArrayOf(26,-1,127),JourneyTheme.REALM) }.isFailure)
    }

    @Test fun library() = runBlocking {
        val repo=TripRepositoryImpl(TravelerDatabase.getDatabase(c))
        val id="qa5-"+System.nanoTime()
        val day="2025-04-09"
        val time=Instant.parse("2025-04-09T10:00:00Z").toEpochMilli()
        val stop=Visit(id+"-a","My edited stop",location=GeoPoint(40.71,-74.00),
            startTimestampEpochMs=time-600000,endTimestampEpochMs=time+600000,timezoneId="UTC",isUserOverride=true)
        val leg=MovementSegment(id+"-b",time+600000,time+1800000,stop.location,GeoPoint(40.72,-73.91),
            distanceMeters=9200.0,durationMillis=1200000,transport=TransportPrediction(TransportMode.CAR,.95f,"test"),
            startTimezoneId="UTC",endTimezoneId="UTC",userOverrideMode=TransportMode.BUS)
        val files=mutableListOf<Uri>()
        fun insert(name: String, minute: Int, color: Int): Uri {
            val image=Bitmap.createBitmap(320,240,Bitmap.Config.ARGB_8888)
            val pen=Paint().apply { this.color=color }
            Canvas(image).apply { drawColor(Color.WHITE);drawCircle(140f,110f,90f,pen) }
            val values=ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,"$id-$name.jpg")
                put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
                put(MediaStore.Images.Media.DATE_TAKEN,time+minute*60000L)
                put(MediaStore.Images.Media.IS_PENDING,1)
            }
            val uri=checkNotNull(c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
            files.add(uri)
            c.contentResolver.openOutputStream(uri)!!.use { image.compress(Bitmap.CompressFormat.JPEG,94,it) }
            image.recycle()
            c.contentResolver.openFileDescriptor(uri,"rw")!!.use { fd ->
                ExifInterface(fd.fileDescriptor).apply {
                    setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,"2025:04:09 10:"+minute.toString().padStart(2,'0')+":00")
                    setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL,"+00:00")
                    saveAttributes()
                }
            }
            val published=ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) }
            c.contentResolver.update(uri,published,null,null)
            return uri
        }
        try {
            val one=insert("one",0,Color.RED)
            insert("two",2,Color.BLUE)
            insert("copy",2,Color.BLUE)
            insert("road",15,Color.GREEN)
            val manual=MediaItem("keep",one.toString(),"$id-one.jpg","image/jpeg",time,
                captureTimezoneId="UTC",location=stop.location,matchedVisitId=stop.id,
                isUserLocationOverride=true,isRepresentative=true,assignedDayIso=day,dayAssignmentProvenance="USER_SELECTED")
            val trip=Trip(id,"Private title",day,day,9200.0,
                days=listOf(TripDay(1,day,"UTC",listOf(TripDayItem.VisitItem(stop,listOf(manual)),TripDayItem.MovementItem(leg)))),totalMediaCount=1)
            repo.saveTrip(trip)
            repo.editBook(id) { BookEdits("Book","keep",mapOf(day to ChapterEdit("Day","Private note",listOf("keep")))) }
            val before=repo.getTripById(id)!!
            val memory=tripMemoryStore(c,id)
            val task=libraryReanalysis(c) { repo.getTripById(it) }
            task.run(listOf(id),emptyList(),AnalysisTotals(),{_,_->},{_,_->})
            val ordinary=checkNotNull(memory.snapshot(id))
            check(ordinary.photos.keys==setOf("keep") && ordinary.selections.size==3)
            check(repo.getTripById(id)==before)
            val denied=object: MediaRepository {
                override suspend fun queryMediaCandidatesForDateRange(startTimestampEpochMs: Long,endTimestampEpochMs: Long): List<RawMediaCandidate> =
                    throw SecurityException("denied")
            }
            check(runCatching { TripRebuild.preview(c,id,{},denied) }.exceptionOrNull() is SecurityException)
            check(runCatching { TripRebuild.preview(c,id,{ throw CancellationException() }) }.exceptionOrNull() is CancellationException)
            val preview=TripRebuild.preview(c,id,{})
            check(repo.getTripById(id)==before && memory.snapshot(id)==ordinary)
            check(preview.duplicates==1 && preview.proposed.allMedia().size==3) { "duplicate ${preview.duplicates}, size ${preview.proposed.allMedia().size}" }
            check(preview.proposed.allMedia().any { it.matchedSegmentId==leg.id })
            repo.renameTrip(id,"New title","manual",false)
            check(runCatching { preview.applyConfirmed() }.isFailure)
            check(repo.getTripById(id)!!.allMedia().size==1 && memory.snapshot(id)==ordinary)
            val updated=repo.getTripById(id)!!
            TripRebuild.preview(c,id,{}).applyConfirmed()
            val after=repo.getTripById(id)!!
            check(after.title==updated.title && after.bookEdits==updated.bookEdits && after.bookEdits.chapters[day]?.note=="Private note")
            check(after.memoryRenderModel().segments==updated.memoryRenderModel().segments)
            check(after.allMedia().first { it.id=="keep" }==updated.allMedia().single())
            check(after.allMedia().size==3 && after.totalMediaCount==3)
            check(memory.snapshot(id)!!.selections.size==3 && memory.snapshot(id)!!.photos.size==3)
            check(TripRebuild.preview(c,id,{}).proposed.allMedia().size==3)
            check(PhotoHistory.available(c,id))
            PhotoHistory.undo(c,id)
            check(repo.getTripById(id) == updated)
            check(memory.snapshot(id) == ordinary)
            val subset=TripRebuild.preview(c,id,{})
            subset.applyConfirmed(setOf(subset.changes.first().id))
            check(repo.getTripById(id)!!.allMedia().size==2)
            check(repo.getTripById(id)!!.allMedia().contains(manual) || repo.getTripById(id)!!.allMedia().contains(updated.allMedia().single()))
            PhotoHistory.undo(c,id)
            check(repo.getTripById(id)==updated)
            val zip=File(c.cacheDir,"sample-$id.travel.zip")
            try {
                PortableTripArchive.export(c,updated,Uri.fromFile(zip))
                check(BackupCatalog.status(c,id,updated).contains("검증 완료"))
                check(BackupCatalog.status(c,id,updated.copy(title="Another")).contains("변경됨"))
                val copy=PortableTripArchive.restore(c,Uri.fromFile(zip),{})
                try {
                    val imported=checkNotNull(repo.getTripById(copy))
                    check(imported.bookEdits.chapters[day]?.note=="Private note")
                    check(imported.allMedia().single().isRepresentative)
                } finally { repo.deleteTrip(copy);TripMediaFiles.delete(c,copy) }
            } finally { zip.delete() }
        } finally {
            repo.deleteTrip(id)
            tripMemoryStore(c,id).delete(id)
            files.forEach { c.contentResolver.delete(it,null,null) }
        }
    }
}
