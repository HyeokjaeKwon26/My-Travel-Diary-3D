package com.traveler.core.media

import android.graphics.Bitmap
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReanalysisSpeedAndroidTest {
    @Test fun galleryGenerationInvalidatesAnEdit() = runBlocking {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 30)
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = c.contentResolver
        val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = checkNotNull(resolver.insert(collection, android.content.ContentValues().apply {
            put("_display_name","diary-test-"+java.util.UUID.randomUUID()+".jpg")
            put("mime_type","image/jpeg")
            put("is_pending",1)
        }))
        try {
            fun write(color: Int) {
                val bitmap = Bitmap.createBitmap(1024,768,Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(color)
                resolver.openOutputStream(uri,"wt")!!.use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)) }
                bitmap.recycle()
                resolver.update(uri,android.content.ContentValues().apply { put("is_pending",0) },null,null)
            }
            val list = listOf(MediaItem("test",uri.toString(),"sample.jpg","image/jpeg",1L))
            suspend fun analyze(reused: Int, precision: Boolean = false): PhotoVisualFeatures {
                val engine = PhotoVisualAnalyzer(c, precision=precision)
                val result = engine.analyzePlanned(list, emptyMap()) { _,_-> }.single()
                assertEquals(reused,engine.reused)
                return checkNotNull(result.visualFeatures)
            }
            write(android.graphics.Color.RED)
            val decoded = checkNotNull(MediaBitmapDecoder.analysisPhoto(c,list.single()))
            val original = checkNotNull(MediaBitmapDecoder.decode(c,list.single(),512,512))
            try { assertTrue(decoded.sameAs(original)) } finally { decoded.recycle(); original.recycle() }
            val before = analyze(0)
            assertEquals(before,analyze(1))
            resolver.update(uri,android.content.ContentValues().apply { put("is_pending",1) },null,null)
            write(android.graphics.Color.GREEN)
            val green = analyze(0)
            assertNotEquals(before,green)
            // Simulate an 8.0 cache left by an upgrade, on this test image only.
            val version = android.provider.MediaStore.getVersion(c,android.provider.MediaStore.getVolumeName(uri))
            val stamp = resolver.query(uri,arrayOf("generation_modified","_size","date_modified"),null,null,null)!!.use {
                assertTrue(it.moveToFirst())
                "$uri|$version|"+it.getLong(0)+"|"+it.getLong(1)+"|"+it.getLong(2)
            }
            fun cache(key: String) = File(c.cacheDir,"photo_features_v2/"+TripMediaFiles.hash(key)+".json")
            val current = cache("pixels9|$stamp|false|null|null|null")
            val legacy = cache("pixels4|$stamp|null|null|null")
            assertTrue(current.renameTo(legacy))
            try {
                assertEquals(green,analyze(1,true))
                resolver.update(uri,android.content.ContentValues().apply { put("is_pending",1) },null,null)
                write(android.graphics.Color.BLACK)
                val quick = analyze(0)
                assertTrue(quick.emptyFrame && !quick.labelsComputed)
                val detail = analyze(0,true)
                assertTrue(!detail.emptyFrame && detail.labelsComputed && detail.facesComputed)
                assertEquals(detail,analyze(1))
                Log.i("DiarySpeed","legacy hit, edit invalidated, precision replaced empty frame")
            } finally { legacy.delete() }
        } finally { resolver.delete(uri,null,null) }
        Unit
    }

    @Test fun repeatOnDevice() = runBlocking {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue(RegionModel.ASIA.installed(c) && RegionModel.NORTH.installed(c))
        val id = "qa-" + java.util.UUID.randomUUID()
        val dir = TripMediaFiles.directory(c,id).apply { mkdirs() }
        fun write(f: File, color: Int) {
            val b = Bitmap.createBitmap(1536,1024,Bitmap.Config.ARGB_8888)
            b.eraseColor(color)
            android.graphics.Canvas(b).drawCircle(550f,500f,400f,android.graphics.Paint().apply { this.color = color xor 0x00ffffff })
            f.outputStream().use { assertTrue(b.compress(Bitmap.CompressFormat.JPEG,91,it)) }
            b.recycle()
        }
        // Pass -e photoCount 240 to exercise a larger album on a dedicated QA device.
        val count = InstrumentationRegistry.getArguments().getString("photoCount")
            ?.toIntOrNull()?.coerceIn(3, 4000) ?: 12
        val photos = List(count) { i ->
            val p = MediaItem("$id-$i","content://test/$i","$i.jpg","image/jpeg",1000L+i,
                location=if (i%2==0) GeoPoint(37.57,126.98) else GeoPoint(42.35,-71.06),isRepresentative=i==2)
            write(File(dir,TripMediaFiles.name(p)),0xff333333.toInt()+i*2000)
            p
        }
        val trip=Trip(id,"keep","2026-02-01","2026-02-01",0.0,days=listOf(TripDay(1,"2026-02-01",
            items=listOf(TripDayItem.VisitItem(Visit("stop",location=photos.first().location!!,startTimestampEpochMs=0,endTimestampEpochMs=5000),photos)))))
        val store=tripMemoryStore(c,id)
        try {
            suspend fun measure(mode:String): TripMemorySnapshot {
                val start=android.os.SystemClock.elapsedRealtime()
                var done=0
                var reused=0
                libraryReanalysis(c) {trip}.run(listOf(id),emptyList(),AnalysisTotals(),{_,_->},{_,t->done=t.photos;reused=t.reused})
                val ms=android.os.SystemClock.elapsedRealtime()-start
                val snapshot=store.snapshot(id)!!
                Log.i("DiarySpeed","$mode count=$done reuse=$reused ms=$ms labels="+snapshot.photos.values.count{it.features?.labelsComputed==true}+" faces="+snapshot.photos.values.count{it.features?.facesComputed==true})
                assertEquals(when(mode) { "repeat" -> count; "one-edited" -> count-1; else -> 0 }, reused)
                assertEquals(count,done)
                assertEquals(count,snapshot.photos.size)
                photos.forEach { assertEquals(RegionModel.suggested(it.location!!).slug,snapshot.photos[it.id]?.features?.subjectModel) }
                return snapshot
            }
            if (InstrumentationRegistry.getArguments().getString("testResume")=="yes") {
                val pending=File(c.filesDir,"trip_memories/"+TripMediaFiles.hash(id)+".pending")
                val stop=runCatching {
                    libraryReanalysis(c) {trip}.run(listOf(id),emptyList(),AnalysisTotals(),{_,message->
                        if ("사진 분석 · 3/" in message) throw kotlinx.coroutines.CancellationException("test cancel")
                    },{_,_-> error("cancelled pass must not commit") })
                }
                assertTrue(stop.exceptionOrNull() is kotlinx.coroutines.CancellationException)
                assertNull(store.snapshot(id))
                val keys=pending.readLines().filter { it.contains('\t') }.map { it.substringBefore('\t') }
                assertEquals(3, keys.size)
                // Evict only files created for this isolated test, never another trip's data.
                for (key in keys) {
                    require(key.matches(Regex("[0-9a-f]{64}")))
                    assertTrue(File(c.cacheDir,"photo_features_v2/$key.json").delete())
                }
                var restored=0
                libraryReanalysis(c) {trip}.run(listOf(id),emptyList(),AnalysisTotals(),{_,_->},{_,total->restored=total.reused})
                assertEquals(3,restored)
                assertFalse(pending.exists())
                assertNotNull(store.snapshot(id))
                Log.i("DiarySpeed","resumed from private journal=$restored after cache eviction")
                return@runBlocking
            }
            val first=measure("cold")
            assertEquals(first,measure("repeat"))
            write(File(dir,TripMediaFiles.name(photos[0])),0xffeeddcc.toInt())
            val edited=measure("one-edited")
            assertNotEquals(first.photos[photos[0].id],edited.photos[photos[0].id])
            assertEquals(first.photos-photos[0].id,edited.photos-photos[0].id)
            assertTrue(store.prepare(trip).memoryPhotos().single { it.isRepresentative }.id==photos[2].id)
            File(dir,TripMediaFiles.name(photos[1])).delete()
            val failed=runCatching { measure("missing") }
            assertTrue(failed.isFailure)
            assertEquals(edited,store.snapshot(id))
        } finally {
            store.delete(id)
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
        Unit
    }
}
