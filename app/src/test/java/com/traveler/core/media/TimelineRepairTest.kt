package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.entity.MovementSegmentEntity
import com.traveler.core.model.*
import org.junit.Test

class TimelineRepairTest {
    private val old=MovementSegmentEntity("trip","leg",0,900000,40.0,-74.0,40.02,-74.0,
        7800.0,900000,"WALK",.5f,"before",polylineJson="",isUserOverride=false)
    private fun leg(id:String,t:Long,u:Long,from:Double,to:Double,mode:TransportMode):MovementSegment {
        val a=GeoPoint(from,-74.0);val b=GeoPoint(to,-74.0)
        return MovementSegment(id,t,u,a,b,simplifiedPoints=listOf(a,b),distanceMeters=1100.0,
            durationMillis=u-t,transport=TransportPrediction(mode,.95f,"new"),
            geometryProvenance=GeometryProvenance.SIMPLIFIED_OBSERVED)
    }
    private val fresh=listOf(leg("boat",0,300000,40.0,40.01,TransportMode.FERRY),
        leg("walk",300000,900000,40.01,40.02,TransportMode.WALK))
    @Test fun splitRespectsExistingPhotoIdentityAndIsRepeatable() {
        val links=mapOf("leg" to listOf(450000L))
        val parts=TimelineRepair.replacements(listOf(old),fresh,links).getValue("leg")
        check(parts.map { it.predictedTransportMode }==listOf("FERRY","WALK"))
        check(parts.last().sourceId==old.sourceId && parts.sumOf{it.distanceMeters}==2200.0)
        check(TimelineRepair.replacements(parts,fresh,links).isEmpty())
        check(TimelineRepair.replacements(listOf(old),fresh,mapOf("leg" to listOf(50L,800000L))).isEmpty())
    }
    @Test fun neverReplaceManualUnrelatedTruncatedOrAmbiguousIntervals() {
        for(row in listOf(old.copy(isUserOverride=true),old.copy(userOverrideTransportMode="CAR"),
            old.copy(rawPointsJson="MANUAL_USER"),old.copy(polylineJson="MANUAL_USER"),old.copy(endLat=52.0),old.copy(endTimestampEpochMs=900001))) {
            check(TimelineRepair.replacements(listOf(row),fresh,emptyMap()).isEmpty())
        }
        check(TimelineRepair.replacements(listOf(old),fresh+fresh,emptyMap()).isEmpty())
        check(TimelineRepair.replacements(listOf(old),fresh.take(1),emptyMap()).isEmpty())
    }
}
