package com.traveler.core.media

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.MemoryCommit
import com.traveler.core.model.Trip
import com.traveler.data.repository.TripRepositoryImpl
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Test

class PurgeRecoveryAndroidTest {
    @Test fun restartReplaysOnlyTheUnrestoredTrip() = runBlocking(Dispatchers.IO) {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val db = TravelerDatabase.getDatabase(c)
        val repo = TripRepositoryImpl(db)
        repeat(3) { scenario ->
            val id = UUID.randomUUID().toString()
            val dir = TripMediaFiles.directory(c,id)
            val image = File(dir,"saved.jpg")
            val trip = Trip(id,"Trip","2026-04-01","2026-04-02",0.0,createdAtEpochMs=13)
            try {
                repo.saveTrip(trip)
                val edits=com.traveler.core.model.RouteEdits(smooth=true)
                repo.editRoute(trip,edits)
                check(repo.getTripById(id)?.routeEdits==edits)
                db.openHelper.writableDatabase.execSQL("UPDATE route_edits SET content='broken' WHERE tripId=?",arrayOf(id))
                check(repo.getTripById(id)?.routeEdits==com.traveler.core.model.RouteEdits())
                TripTrash.move(c,id)
                dir.mkdirs()
                image.writeText("original")
                if (scenario == 0) TripPurge.remove(c,id)
                else {
                    repo.deleteTrip(id)
                    db.tripDao().commitMemory(MemoryCommit("purge:"+id,"pending"))
                    if (scenario == 2) repo.saveTrip(trip.copy(title="Restored"))
                }
                check(db.tripDao().routeContent(id)==null)
                repeat(2) { TripPurge.recover(c,db.openHelper.writableDatabase) }
                if (scenario == 2) {
                    check(repo.getTripById(id)?.title=="Restored" && image.readText()=="original")
                } else {
                    check(!image.exists() && repo.getTripById(id)==null && id !in TripTrash.ids(c))
                }
            } finally {
                db.tripDao().clearCommit("purge:"+id)
                repo.deleteTrip(id)
                TripTrash.restore(c,id)
                dir.deleteRecursively()
            }
        }
    }
}
