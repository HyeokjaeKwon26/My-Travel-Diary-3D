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
class PhotoQualityAndroidTest {
    @Test fun coldAlbumAndSelection() = runBlocking {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val args = InstrumentationRegistry.getArguments()
        val input = File(c.filesDir,"qa90/index.tsv")
        org.junit.Assume.assumeTrue(input.isFile)
        val rows = input.readLines().map { it.split('\t') }
        check(rows.size >= 12 && RegionModel.NORTH.installed(c) && RegionModel.ASIA.installed(c))
        val start = 1700000000000L
        val report = File(c.cacheDir,"benchmark90.tsv")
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
                var totals = AnalysisTotals()
                val then=SystemClock.elapsedRealtime()
                libraryReanalysis(c) { trip }.run(listOf(id),emptyList(),AnalysisTotals(),{_,_->},{_,x->totals=x})
                val elapsed=SystemClock.elapsedRealtime()-then
                val snap=checkNotNull(store.snapshot(id))
                assertEquals(rows.size*copies,totals.photos)
                assertEquals(0,totals.reused)
                val result=buildString {
                    appendLine("run\t$round\t$elapsed\t${totals.photos}\t${totals.identical}\t${totals.screened}")
                    for ((i,row) in rows.withIndex()) {
                        val v=checkNotNull(snap.photos["p-$i-0"]?.features)
                        for (n in 1 until copies) assertEquals(v,snap.photos["p-$i-$n"]?.features)
                        if (args.getString("auditSites")=="1") {
                            appendLine("raw\t${row[0]}\t${v.regionalScore}\t${v.subjectScore}")
                        }
                        appendLine("photo\t${row[0]}\t${v.subjectCandidate ?: "-"}\t${v.faceCount}\t${v.category}\t${v.qualityScore}\t${v.labels.joinToString(",")}\t${v.sharpness}\t${v.exposure}\t${v.geographicHint}\t${v.regionalLabel ?: "-"}")
                    }
                    for ((name,cut) in snap.selections) {
                        check(cut.isNotEmpty() && cut.any { it.mediaId=="p-0-0" })
                        appendLine("cut\t$name\t"+cut.joinToString(","){it.mediaId})
                    }
                    check(snap.selections.size==3)
                }
                report.appendText(result)
                Log.i("Album90","round=$round photos=${totals.photos} ms=$elapsed")
            } finally {
                store.delete(id)
                dir.listFiles()?.forEach { it.delete() }
                dir.delete()
            }
        }
    }
}
