package com.traveler.feature.trip

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Test

class DiaryProofAndroidTest {
    private val c=InstrumentationRegistry.getInstrumentation().targetContext
    private val date="2026-08-01"
    private val stops=listOf("집" to GeoPoint(37.4617,126.9662), "서울역" to GeoPoint(37.5547,126.9707),
        "대전역" to GeoPoint(36.3315,127.4343), "부산역" to GeoPoint(35.1153,129.0425)).mapIndexed { i,(label,point) ->
        Visit("v"+i,label,location=point,
            startTimestampEpochMs=i*700000L,endTimestampEpochMs=i*700000L+600000)
    }

    @Test fun exportOnlySelectedNonPrivateStops() = runBlocking<Unit>(Dispatchers.IO) {
        val trip=Trip("proof","Test",date,date,0.0,days=listOf(TripDay(1,date,
            items=stops.map { TripDayItem.VisitItem(it) })))
        val book=PhotoBook.from(trip)
        val plan=checkNotNull(BookRoute.plan(trip,setOf(date),true,true))
        check(plan.visits.size==3 && plan.visits.none { it.placeName=="집" })
        check(plan.visits.none { v->stops.any { it.location==v.location } })
        check(plan.segments.all { it.rawPoints.isEmpty() && it.simplifiedPoints.isEmpty() })
        check(BookRoute.plan(trip,setOf(date),false,true)==null)
        check(BookRoute.plan(trip,setOf(date),true,false)==null)
        check(BookRoute.plan(trip,setOf("2025-08-01"),true,true)==null)
        for (show in listOf(false,true)) {
            val pdf=File.createTempFile("sample13",".pdf",c.cacheDir)
            try {
                PhotoBookPdf.write(c,book,book.chapters,show,Uri.fromFile(pdf),route=true) { _,_-> }
                PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    check(renderer.pageCount==if(show) 3 else 2)
                    if (show) renderer.openPage(1).use { page ->
                        val bmp=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                        page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        File(c.cacheDir,"route13.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
                        bmp.recycle()
                    }
                }
            } finally { pdf.delete() }
            val frames=PhotoExhibition.frames(book,book.chapters,ExhibitionOptions(false,show,false))
            val html=PhotoExhibition.render(c,frames,plan.takeIf { show }) {}
            try {
                val body=html.readText()
                check(!body.contains(">집<") && !body.contains("집  ·"))
                check(("id=\"route-overview\"" in body)==show)
                check(("data:image/png;base64," in body)==show)
                check(!body.contains("37.4617") && !body.contains("126.9662"))
            } finally { html.delete() }
        }
    }

    @Test fun captureScanStoreAndReopen() = runBlocking<Unit>(Dispatchers.IO) {
        val id=UUID.randomUUID().toString()
        val repo=TripRepositoryImpl(TravelerDatabase.getDatabase(c))
        val resolver=c.contentResolver
        val files=mutableListOf<Uri>()
        val now=System.currentTimeMillis()
        val source=Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888)
        try {
            repeat(4) { i ->
                val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    ContentValues().apply { put("_display_name",id+"-"+i+".jpg"); put("mime_type","image/jpeg"); put("datetaken",now) }))
                files+=uri
                source.eraseColor(0xff008080.toInt()+i*1500)
                resolver.openOutputStream(uri,"w")!!.use { source.compress(Bitmap.CompressFormat.JPEG,92,it) }
                resolver.openFileDescriptor(uri,"rw")!!.use {
                    ExifInterface(it.fileDescriptor).apply {
                        setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,"2026:08:01 23:55:02")
                        setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL,"+09:00")
                        setLatLong(37.56,126.97)
                        saveAttributes()
                    }
                }
            }
            val begin=SystemClock.elapsedRealtime()
            val all=AndroidMediaStoreScanner(c,strictPhotosOnly=true)
                .queryMediaCandidatesForDateRange(now-3600000,now+3600000)
            val rows=all.filter { it.fileName.orEmpty().startsWith(id) }
            check(rows.size==4 && rows.all { it.exifOffset=="+09:00" && it.exifDateTimeOriginal=="2026:08:01 23:55:02" })
            if (MediaAccessCapabilities.checkCapabilities(c).locationMetadata==MediaAccessCapabilities.LocationMetadataAccess.UNAVAILABLE)
                check(rows.all { it.directGps==null })
            val scanned=SystemClock.elapsedRealtime()
            val photos=rows.mapIndexed { i,r -> MediaItem(id+i,r.contentUriString,r.fileName.orEmpty(),"image/jpeg",now+i,
                matchedVisitId="stop",assignedDayIso=date,isRepresentative=i==0) }
            val visit=Visit("stop","서울",location=GeoPoint(37.56,126.97),startTimestampEpochMs=now,
                endTimestampEpochMs=now+60000L,timezoneId="UTC")
            val day=java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
            val trip=Trip(id,"Synthetic",day,day,0.0,days=listOf(TripDay(1,day,items=listOf(
                TripDayItem.VisitItem(visit,photos.map { it.copy(assignedDayIso=day) })))),totalMediaCount=4)
            repo.saveTrip(trip)
            check(TripMediaFiles.keep(c,trip) { _,_-> }.saved==4)
            val copied=SystemClock.elapsedRealtime()
            val saved=checkNotNull(repo.getTripById(id))
            tripMemoryStore(c,id).prepare(saved)
            val prepared=SystemClock.elapsedRealtime()
            val reopened=checkNotNull(tripMemoryStore(c,id).currentSelection(checkNotNull(repo.getTripById(id))))
            check(reopened.allMedia().size==4 && reopened.allMedia().any { it.isRepresentative })
            val parts=OfflineKit.inspect(c,reopened)
            check(parts.first().complete && parts.first().ready==4)
            val end=SystemClock.elapsedRealtime()
            repo.editRoute(saved,RouteEdits(hidden=setOf("stop")))
            val edited=checkNotNull(repo.getTripById(id))
            check(tripMemoryStore(c,id).currentSelection(edited)==null)
            val projected=edited.displayRoute()
            check(projected.allMedia().size==4 && projected.days.flatMap { it.items }.none { it is TripDayItem.VisitItem })
            check(runCatching { repo.saveTrip(projected) }.exceptionOrNull() is IllegalArgumentException)
            check(repo.getTripById(id)?.days==saved.days)
            repo.editRoute(edited,RouteEdits())
            check(tripMemoryStore(c,id).currentSelection(checkNotNull(repo.getTripById(id)))!=null)
            val stats="scan="+(scanned-begin)+" saveCopy="+(copied-scanned)+" prepare="+(prepared-copied)+
                " reopenInspect="+(end-prepared)+" total="+(end-begin)
            File(c.cacheDir,"proof13.txt").writeText(stats)
            android.util.Log.i("Diary13",stats)
        } finally {
            source.recycle()
            files.forEach { resolver.delete(it,null,null) }
            repo.deleteTrip(id)
            TripMediaFiles.delete(c,id)
            tripMemoryStore(c,id).delete(id)
        }
    }
}
