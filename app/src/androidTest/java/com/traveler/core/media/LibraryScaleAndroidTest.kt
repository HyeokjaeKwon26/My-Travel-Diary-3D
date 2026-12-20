package com.traveler.core.media

import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.UserOverrideEntity
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import org.junit.Test

class LibraryScaleAndroidTest {
    @Test fun cardsShareOnlyUnchangedDataAndObserveCrossTripOverrides() = runBlocking<Unit>(Dispatchers.IO) {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(c, TravelerDatabase::class.java).build()
        val repository = TripRepositoryImpl(db)
        val date = "2026-01-01"
        val epoch = 1767225600000L
        val id = "legacy_%"
        val records = listOf(id) + (1..24).map { "trip-$it" }
        val visits = List(40) { n -> TripDayItem.VisitItem(
            Visit("stop-$n", placeName = "Stop $n", location = GeoPoint(37.5, 127.0),
                startTimestampEpochMs = epoch + n * 60000, endTimestampEpochMs = epoch + n * 60000 + 30000,
                timezoneId = "UTC"))
        }
        try {
            records.forEach { key ->
                repository.saveTrip(Trip(key, "Original", date, date, 0.0,
                    days = listOf(TripDay(1, date, "UTC", visits)), createdAtEpochMs = epoch))
            }
            db.withTransaction {
                repeat(1000) { n ->
                    db.userOverrideDao().insertOverride(UserOverrideEntity("clip-$n", "VIDEO_CLIP", "legacy-$n:source", "test"))
                }
                db.userOverrideDao().insertOverride(UserOverrideEntity("match", "VIDEO_CLIP", "$id:source", "test"))
            }
            check(db.userOverrideDao().tripOverrides(id).map { it.id } == listOf("match"))
            val updates = Channel<List<Trip>>(Channel.UNLIMITED)
            val collecting = launch { repository.getAllTrips().collect { updates.send(it) } }
            suspend fun next(predicate: (List<Trip>) -> Boolean) = withTimeout(10000) {
                var rows = updates.receive()
                while (!predicate(rows)) rows = updates.receive()
                rows
            }
            try {
                val first = next { it.size == records.size }
                check(first.map { it.id } == records.sorted() && first.all { it.visitSummary.visitCount == 40 })
                repository.renameTrip(id, "Edited", null, false)
                val second = next { list -> list.any { it.id == id && it.title == "Edited" } }
                val reused = first.zip(second).count { (a,b) -> a === b }
                check(reused == records.size - 1)
                repository.editVisit(id, "stop-32", "New favorite", true)
                val third = next { list -> list.all { it.visitSummary.representativeNames.firstOrNull() == "New favorite" } }
                check(second.zip(third).none { (a,b) -> a === b })
                check(db.userOverrideDao().tripOverrides(id).map { it.id }.toSet() == setOf("match", "VISIT_NAME:stop-32"))
                check(third.all { it.visitSummary == repository.getTripById(it.id)!!.visitSummary })
                Log.i("Storage12", "cards=${records.size} visits=1000 reused=$reused scopedOverrides=2/1002")
            } finally { collecting.cancelAndJoin(); updates.close() }
        } finally { db.close() }
    }
}
