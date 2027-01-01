package com.traveler.core.media

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.*
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Test

class RouteRepairAndroidTest {
    @Test fun previewConflictApplyUndoPreserveOtherTables()=runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val db=TravelerDatabase.getDatabase(app)
        val trips=db.tripDao()
        val legs=db.movementSegmentDao()
        val media=db.tripMediaDao()
        val id="review-"+UUID.randomUUID()
        val input=File.createTempFile("timeline",".json",app.cacheDir)
        val time=Instant.parse("2026-07-04T10:00:00Z").toEpochMilli()
        val trip=TripEntity(id,"private","2026-07-04","2026-07-04",18000.0,"[]","[]",1,time)
        val leg=MovementSegmentEntity(id,"keep",time,time+1800000,42.3503,-71.0810,42.3650,-71.0100,
            18000.0,1800000L,"CAR",.9f,"old",polylineJson="",isUserOverride=false)
        val photo=TripMediaEntity(id,"a","content://test/a","demo.jpg","image/jpeg",time+500,
            "HIGH",null,null,null,"UNKNOWN",.5f,null,leg.sourceId,true,true)
        try {
            trips.insertTrip(trip)
            legs.insertSegments(listOf(leg))
            media.insertMediaItems(listOf(photo))
            trips.putBookContent(BookEditEntity(id,"notes"))
            trips.putRoute(RouteEditEntity(id,"{}"))
            val uri=Uri.fromFile(input)
            input.writeText("{")
            check(runCatching { TimelineRepair.preview(app,id,uri) }.isFailure)
            input.writeText("""
        {
          "semanticSegments": [
            {
              "startTime": "2026-07-04T10:00:00Z",
              "endTime": "2026-07-04T10:30:00Z",
              "activity": {
                "start": { "lat": 42.3503, "lng": -71.0810 },
                "end": { "lat": 42.3650, "lng": -71.0100 },
                "activityType": "IN_PASSENGER_VEHICLE",
                "probability": 0.95
              },
              "timelinePath": [
                { "point": "geo:42.3550,-71.0600", "durationMinutesOffsetFromStartTime": 10 },
                { "point": "geo:42.3600,-71.0300", "durationMinutesOffsetFromStartTime": 20 }
              ]
            }
          ]
        }
        """)
            val preview=TimelineRepair.preview(app,id,uri)
            check(preview.changes.size==1 && preview.after<preview.before)
            check(legs.getSegmentsForTrip(id)==listOf(leg) && !TimelineRepair.hasUndo(app,id))
            trips.rename(id,"edited")
            check(runCatching { preview.apply.invoke() }.isFailure)
            check(legs.getSegmentsForTrip(id)==listOf(leg) && !TimelineRepair.hasUndo(app,id))
            TimelineRepair.preview(app,id,uri).apply.invoke()
            check(legs.getSegmentsForTrip(id).single().let { it.distanceMeters<18000 && it.sourceId=="keep" })
            check(TimelineRepair.hasUndo(app,id) && media.getMediaForTrip(id)==listOf(photo))
            val changed=legs.getSegmentsForTrip(id).single()
            legs.insertSegments(listOf(changed.copy(isUserOverride=true)))
            check(runCatching { TimelineRepair.preview(app,id,null) }.isFailure)
            legs.insertSegments(listOf(changed))
            TimelineRepair.preview(app,id,null).apply.invoke()
            check(legs.getSegmentsForTrip(id)==listOf(leg) && !TimelineRepair.hasUndo(app,id))
            check(trips.getTripById(id)==trip.copy(title="edited"))
            check(media.getMediaForTrip(id)==listOf(photo))
            check(trips.bookContent(id)=="notes" && trips.routeContent(id)=="{}")
        } finally {
            input.delete()
            TimelineRepair.clear(File(app.filesDir,"trip_memories"),id)
            trips.clearChanges(id)
            media.deleteMediaForTrip(id)
            legs.deleteSegmentsForTrip(id)
            trips.deleteBookContent(id)
            trips.clearRoute(id)
            trips.deleteTrip(id)
        }
        Unit
    }
}
