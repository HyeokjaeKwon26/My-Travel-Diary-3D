package com.traveler.core.media

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Optional offline benchmark. Supply a private QA album and the two pinned regional models. */
class AddedModelTest {
    @Test fun coldAlbumAndSelection() = runBlocking {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val args = InstrumentationRegistry.getArguments()
        val input = File(c.filesDir,"qa90/index.tsv")
        org.junit.Assume.assumeTrue(input.isFile)
        val rows = input.readLines().map { it.split('\t') }
        org.junit.Assume.assumeTrue(rows.size==36 && args.getString("qaV5")=="isolated")
        val regions=listOf(RegionModel.ASIA,RegionModel.NORTH)
        org.junit.Assume.assumeTrue(regions.none { it.file(c).exists() } && regions.all { File(input.parentFile,it.slug+".tflite").length()==it.size })
        val start = 1700000000000L
        val report = File(c.cacheDir,"models9.tsv")
        report.writeText("")
        val copies = args.getString("copies")?.toIntOrNull()?.coerceIn(1,10) ?: 2
        repeat(args.getString("rounds")?.toIntOrNull()?.coerceIn(1,15) ?: 1) { round ->
            val id = "album-" + UUID.randomUUID()
            val dir = TripMediaFiles.directory(c,id).apply { mkdirs() }
            val store = tripMemoryStore(c,id)
            try {
                val groups = rows.indices.chunked(4)
                val items = groups.mapIndexed { index, indices ->
                    val t = start + index*3600000L
                    val pid = "stop-$index"
                    val list = indices.flatMap { i ->
                        val row = rows[i]
                        val loc = GeoPoint(row[1].toDouble(),row[2].toDouble())
                        List(copies) { n ->
                            val p = MediaItem("p-$i-$n","content://fixture/$i/$n","img-$i-$n.jpg","image/jpeg",
                                t+(i%4)*420000L+n*400L,TimestampConfidence.EXIF_EXACT,
                                location=loc,locationConfidence=LocationConfidenceLevel.GPS_EXACT,
                                matchedVisitId=pid,isRepresentative=i==0 && n==0)
                            File(input.parentFile,row[0]+".jpg").copyTo(File(dir,TripMediaFiles.name(p)))
                            p
                        }
                    }
                    TripDayItem.VisitItem(Visit(pid,location=list.first().location!!,startTimestampEpochMs=t,
                        endTimestampEpochMs=t+2400000L),list)
                }
                val trip=Trip(id,"album","2023-11-14","2023-11-14",0.0,
                    days=listOf(TripDay(1,"2023-11-14",items=items)))
                check(trip.landmarkPlan().values.toSet()==regions.toSet())
                var old:TripMemorySnapshot?=null
                suspend fun run(mode:String, local:Boolean=false) {
                    var totals = AnalysisTotals()
                    val startClock=SystemClock.elapsedRealtime()
                    libraryReanalysis(c,installedOnly=local) { trip }.run(listOf(id),emptyList(),AnalysisTotals(),{_,_->},{_,x->totals=x})
                    val elapsed=SystemClock.elapsedRealtime()-startClock
                    val snap=checkNotNull(store.snapshot(id))
                    check(totals.photos==36 && snap.selections.size==3)
                    if(mode=="model_added") {
                        assertEquals(36,totals.sightOnly)
                        val before=checkNotNull(old)
                        snap.photos.forEach { (id,p) ->
                            val b=checkNotNull(before.photos[id]?.features)
                            val v=checkNotNull(p.features)
                            assertEquals(b.labels,v.labels)
                            assertEquals(b.qualityScore,v.qualityScore)
                            assertEquals(b.faceCount,v.faceCount)
                        }
                    }
                    if(mode=="same_models") {
                        assertEquals(36,totals.restored)
                        assertEquals(old,snap)
                    }
                    old=snap
                    val cuts=snap.selections.values.map { it.map { m -> m.mediaId } }.hashCode()
                    report.appendText(listOf(round,mode,elapsed,totals.photos,totals.reused,totals.landmarks,cuts).joinToString("\t")+"\n")
                }
                run("initial_no_model",true)
                for(region in regions) check(File(input.parentFile,region.slug+".tflite").renameTo(region.file(c)))
                try {
                    run("model_added")
                    // Simulate system eviction of just this test run's volatile files.
                    val cache=File(c.cacheDir,"photo_features_v2")
                    val temp=File(c.cacheDir,"test-kept-"+UUID.randomUUID())
                    check(cache.renameTo(temp))
                    try {
                        run("same_models")
                        val ranked=store.preparePass(trip,true,null,rankingOnly=true)
                        assertEquals(old,ranked.memorySnapshot)
                    } finally {
                        // The test only swaps the original directory back after the Writer finishes.
                        cache.listFiles()?.forEach { file -> if(file.isFile && !File(temp,file.name).exists()) file.renameTo(File(temp,file.name)) }
                        cache.delete()
                        check(temp.renameTo(cache))
                    }
                } finally {
                    for(region in regions) check(region.file(c).renameTo(File(input.parentFile,region.slug+".tflite")))
                }
            } finally {
                store.delete(id)
                dir.listFiles()?.forEach { it.delete() }
                dir.delete()
            }
        }
    }
}
