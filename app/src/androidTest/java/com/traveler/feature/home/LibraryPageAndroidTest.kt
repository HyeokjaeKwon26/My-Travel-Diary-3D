package com.traveler.feature.home

import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.BookEditEntity
import com.traveler.core.database.entity.RouteEditEntity
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.domain.repository.TripRepository
import com.traveler.feature.atlas.TravelArchive
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Synthetic only. The comparison path uses v13.0.0's seven singleton queries per miss. */
class LibraryPageAndroidTest {
    private val date = "2026-01-01"
    private val start = 1767225600000L
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun fixture(id: String, n: Int): Trip {
        val shared = if (n < 2) "shared" else id
        val a = GeoPoint(37.5,127.0)
        val b = GeoPoint(37.51,127.1)
        val place = Visit("visit-$shared", "한글 '표지' $n", location=a, startTimestampEpochMs=start,
            endTimestampEpochMs=start+60000, timezoneId="UTC")
        val leg = MovementSegment("leg-$shared",start+60000,start+120000,a,b,
            rawPoints=listOf(LocationPoint("A",start+60000,a), LocationPoint("B",start+120000,b)),
            simplifiedPoints=listOf(a,b),distanceMeters=8200.0,durationMillis=60000,
            transport=TransportPrediction(TransportMode.CAR,.8f,"fixture"),startTimezoneId="UTC",endTimezoneId="UTC")
        val photo = MediaItem("cover","content://example/p","image-$n.jpg","image/jpeg",start+1000,
            matchedVisitId=place.id,assignedDayIso=date,isRepresentative=true)
        val clip = MediaItem("v:1","content://example/v","clip.mp4","video/mp4",start+80000,
            matchedSegmentId=leg.id,assignedDayIso=date,videoClip=VideoClip(startMs=n.toLong()+1))
        val day = TripDay(1,date,"UTC",listOf(TripDayItem.VisitItem(place,listOf(photo)),
            TripDayItem.MovementItem(leg,listOf(clip))))
        return Trip(id,"Album $n",date,date,8200.0,days=listOf(day),totalMediaCount=2,
            createdAtEpochMs=start,bookEdits=BookEdits(coverId="cover",chapters=mapOf(date to
                ChapterEdit(note="일기 $n",photoIds=listOf("cover")))),
            routeEdits=RouteEdits(smooth=true,hidden=if (n==3) setOf(place.id) else emptySet()))
    }

    @Test fun countQueriesAndCompareColdWarmEditedPages() = runBlocking<Unit>(Dispatchers.IO) {
        val n = InstrumentationRegistry.getArguments().getString("libraryCount")?.toInt() ?: 25
        require(n in 10..1000)
        val selects = AtomicInteger()
        val c = context
        val db = Room.inMemoryDatabaseBuilder(c,TravelerDatabase::class.java)
            .setQueryCallback({ sql, _ ->
                if (sql.trimStart().startsWith("SELECT",ignoreCase=true) &&
                    !sql.contains("room_",ignoreCase=true)) selects.incrementAndGet()
            }, Executor { it.run() }).build()
        val repo = TripRepositoryImpl(db)
        val legacy = object : TripRepository by repo {
            override suspend fun <T : Any> projectPage(ids: List<String>, project: (Trip) -> T): Map<String,T> {
                val result = linkedMapOf<String,T>()
                for (id in ids) getTripById(id)?.let { result[id] = project(it) }
                return result
            }
        }
        val key = UUID.randomUUID().toString()
        val rows = List(n) { fixture("$key:%_'-$it",it) }
        val summaries = rows.map { it.copy(days=emptyList()) }.reversed()
        val report = StringBuilder("operation,trips,selects,ms\n")
        suspend fun <T> measure(name: String, read: suspend () -> T): Pair<T,Int> {
            selects.set(0)
            val started = System.nanoTime()
            val result = read()
            val elapsed = (System.nanoTime()-started)/1e6
            val count = selects.get()
            report.appendLine("$name,$n,$count,$elapsed")
            return result to count
        }
        fun clear() = rows.forEach { LibraryIndex.changed(it.id) }
        try {
            db.withTransaction { rows.forEach { repo.saveTrip(it) } }
            val sample = summaries.takeLast(10).map { it.id }
            val reference = sample.associateWith { repo.getTripById(it) }
            assertEquals(reference,repo.projectPage(sample) { it })
            val (before,oldReads) = measure("shelf-v13-single") { ShelfIndex.load(c,legacy,summaries) {} }
            check(before.failed==0 && oldReads==7*n) { "Unexpected singleton reads $oldReads" }
            clear()
            var completed=0
            val (after,newReads) = measure("shelf-batched") {
                ShelfIndex.load(c,repo,summaries) { check(it==++completed) }
            }
            check(completed==n && newReads>0 && newReads*5<=oldReads) { "Reads $oldReads -> $newReads" }
            assertEquals(before,after)
            val (world,oldAtlas) = measure("atlas-v13-single") { TravelArchive.load(c,legacy,summaries) {} }
            clear()
            val (archive,newAtlas) = measure("atlas-batched") { TravelArchive.load(c,repo,summaries) {} }
            check(world.failed==0 && oldAtlas==7*n && newAtlas>0 && newAtlas*5<=oldAtlas)
            assertEquals(world,archive)
            ShelfIndex.load(c,repo,summaries) {}
            LibraryIndex.trimMemory()
            val (_,warm) = measure("both-after-memory-eviction") {
                assertEquals(after,ShelfIndex.load(c,repo,summaries) {})
                assertEquals(archive,TravelArchive.load(c,repo,summaries) {})
            }
            check(warm==0) { "Disk hits triggered $warm reads" }
            repo.editBook(rows[2].id) { it.copy(title="Single edit") }
            val (one,changed) = measure("shelf-one-edit") { ShelfIndex.load(c,repo,summaries) {} }
            check(changed==7 && one.search("Single edit",null,ShelfFilter.ALL).single().tripId==rows[2].id)
            repo.editVisit(rows[0].id,"visit-shared","둘 다 변경",true)
            val (both,shared) = measure("shelf-shared-edit") { ShelfIndex.load(c,repo,summaries) {} }
            check(shared in 8..14 && both.search("둘 다 변경",null,ShelfFilter.ALL).size==2)
            repo.editTransport(rows[0].id,"leg-shared",TransportMode.BUS,true)
            assertEquals(sample.associateWith { repo.getTripById(it) },repo.projectPage(sample) { it })
            Log.i("LibraryPage",report.toString())
            File(c.getExternalFilesDir(null),"library-query-$n.csv").writeText(report.toString())
        } finally { clear(); db.close() }
    }

    @Test fun stalePageCannotRepublishAfterEditAndCorruptionIsIsolated() = runBlocking<Unit>(Dispatchers.IO) {
        val c = context
        val db = Room.inMemoryDatabaseBuilder(c,TravelerDatabase::class.java).build()
        val repo = TripRepositoryImpl(db)
        val rows = List(6) { fixture(UUID.randomUUID().toString(),it) }
        val first = rows.first().id
        val racing = object : TripRepository by repo {
            override suspend fun <T : Any> projectPage(ids: List<String>, project: (Trip) -> T): Map<String,T> {
                val old = repo.projectPage(ids,project)
                repo.editBook(first) { it.copy(title="Revised") }
                return old
            }
        }
        try {
            rows.forEach { repo.saveTrip(it) }
            val revised = ShelfIndex.load(c,racing,rows) {}
            check(revised.search("Revised",null,ShelfFilter.ALL).single().tripId==first)
            LibraryIndex.trimMemory()
            assertEquals(revised,ShelfIndex.load(c,repo,rows) {})
            val malformed = rows[1].id
            db.tripDao().putBookContent(BookEditEntity(malformed,"{"))
            rows.forEach { LibraryIndex.changed(it.id) }
            val result = ShelfIndex.load(c,repo,rows) {}
            check(result.failed==1 && result.days.map { it.tripId }.toSet()==rows.map { it.id }.toSet()-malformed)
            db.tripDao().deleteBookContent(malformed)
            // Six valid route edits fit separately but exceed the 2 MiB page budget together.
            rows.forEach { db.tripDao().putRoute(RouteEditEntity(it.id,"{}"+" ".repeat(390000))) }
            val ids = rows.map { it.id }
            check(db.tripDao().pageCost(ids)>2L*1024*1024)
            assertEquals(ids.associateWith { repo.getTripById(it) }, repo.projectPage(ids) { it })
        } finally { rows.forEach { LibraryIndex.changed(it.id) }; db.close() }
    }
}
