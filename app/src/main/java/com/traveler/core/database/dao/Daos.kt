package com.traveler.core.database.dao

import androidx.room.*
import com.traveler.core.database.entity.*
import kotlinx.coroutines.flow.Flow

data class ScopedOverride(val owner: String, @Embedded val edit: UserOverrideEntity)

@Dao
interface TripDao {
    // Bound the temporary page before materializing GPS tracks. Never combine book and
    // route payloads in one CursorWindow row: individually valid large edits must still open.
    @Query("""
        SELECT COALESCE((SELECT SUM(256 + length(CAST(polylineJson AS BLOB)) +
               length(CAST(rawPointsJson AS BLOB))) FROM movement_segments WHERE tripId IN (:ids)), 0)
             + COALESCE((SELECT SUM(length(CAST(content AS BLOB))) FROM route_edits WHERE tripId IN (:ids)), 0)
             + COALESCE((SELECT SUM(length(CAST(content AS BLOB))) FROM photo_book_edits WHERE tripId IN (:ids)), 0)
             + 512 * (SELECT COUNT(*) FROM visits WHERE tripId IN (:ids))
             + 768 * (SELECT COUNT(*) FROM trip_media WHERE tripId IN (:ids))
    """)
    suspend fun pageCost(ids: List<String>): Long

    @Query("SELECT * FROM trips WHERE id IN (:ids)")
    suspend fun pageHeads(ids: List<String>): List<TripEntity>

    @Query("SELECT * FROM photo_book_edits WHERE tripId IN (:ids)")
    suspend fun pageBooks(ids: List<String>): List<BookEditEntity>

    @Query("SELECT * FROM route_edits WHERE tripId IN (:ids)")
    suspend fun pageRoutes(ids: List<String>): List<RouteEditEntity>

    @Query("SELECT content FROM route_edits WHERE tripId=:id")
    suspend fun routeContent(id:String):String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRoute(entry:RouteEditEntity)

    @Query("DELETE FROM route_edits WHERE tripId=:id")
    suspend fun clearRoute(id:String)

    @Insert
    suspend fun addChange(event:JourneyChange)

    @Query("SELECT * FROM journey_changes WHERE tripId=:id ORDER BY sequence DESC LIMIT 80")
    fun changes(id:String): Flow<List<JourneyChange>>

    @Query("DELETE FROM journey_changes WHERE tripId=:id AND sequence NOT IN (SELECT sequence FROM journey_changes WHERE tripId=:id ORDER BY sequence DESC LIMIT 80)")
    suspend fun trimChanges(id:String)

    @Transaction
    suspend fun recordChange(id:String, event:String) {
        addChange(JourneyChange(tripId=id,event=event))
        trimChanges(id)
    }

    @Query("DELETE FROM journey_changes WHERE tripId=:id")
    suspend fun clearChanges(id:String)

    @Query("DELETE FROM memory_commits WHERE journey=:key")
    suspend fun clearCommit(key:String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun commitMemory(commit: MemoryCommit)

    @Query("UPDATE trips SET totalMediaCount = (SELECT COUNT(*) FROM trip_media WHERE tripId = :tripId) WHERE id = :tripId")
    suspend fun refreshCount(tripId: String)

    @Query("UPDATE trips SET totalDistanceMeters=:distance WHERE id=:id")
    suspend fun updateDistance(id:String,distance:Double):Int

    @Query("UPDATE trips SET title = :title WHERE id = :tripId")
    suspend fun rename(tripId: String, title: String): Int

    @Query("SELECT content FROM photo_book_edits WHERE tripId = :tripId")
    suspend fun bookContent(tripId: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putBookContent(row: BookEditEntity)

    @Query("DELETE FROM photo_book_edits WHERE tripId = :tripId")
    suspend fun deleteBookContent(tripId: String)

    @Query("""
        SELECT t.*, v.sourceId AS summaryVisitId,
               CASE WHEN v.isUserOverride = 1 THEN v.placeName ELSE COALESCE(o.overrideValue, v.placeName) END AS summaryPlaceName,
               v.latitude AS summaryLatitude, v.longitude AS summaryLongitude,
               v.startTimestampEpochMs AS summaryStart, v.endTimestampEpochMs AS summaryEnd,
               v.timezoneId AS summaryTimezone,
               (o.id IS NOT NULL OR COALESCE(v.isUserOverride, 0)) AS summaryUserOverride,
               COALESCE(p.photoCount, 0) AS summaryPhotoCount
        FROM trips t
        LEFT JOIN visits v ON v.tripId = t.id
        LEFT JOIN user_overrides o ON o.targetType = 'VISIT_NAME' AND o.targetSourceId = v.sourceId
        LEFT JOIN (
            SELECT tripId, matchedVisitId, COUNT(*) AS photoCount FROM trip_media
            WHERE matchedVisitId IS NOT NULL GROUP BY tripId, matchedVisitId
        ) p ON p.tripId = v.tripId AND p.matchedVisitId = v.sourceId
        ORDER BY t.createdAtEpochMs DESC, t.id, v.startTimestampEpochMs, v.sourceId
    """)
    fun getTripCardRowsFlow(): Flow<List<TripCardRow>>

    @Query("SELECT * FROM trips ORDER BY createdAtEpochMs DESC")
    fun getAllTripsFlow(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE id = :tripId")
    suspend fun getTripById(tripId: String): TripEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripEntity)

    @Query("DELETE FROM trips WHERE id = :tripId")
    suspend fun deleteTrip(tripId: String)
}

@Dao
interface VisitDao {
    @Query("SELECT tripId FROM visits WHERE sourceId = :source")
    suspend fun containing(source: String): List<String>

    @Query("SELECT * FROM visits WHERE tripId IN (:ids) ORDER BY tripId, startTimestampEpochMs")
    suspend fun pageRows(ids: List<String>): List<VisitEntity>

    @Query("SELECT * FROM visits WHERE tripId = :tripId AND sourceId = :visitId")
    suspend fun visit(tripId: String, visitId: String): VisitEntity?

    @Query("SELECT * FROM visits WHERE tripId = :tripId ORDER BY startTimestampEpochMs ASC")
    suspend fun getVisitsForTrip(tripId: String): List<VisitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVisits(visits: List<VisitEntity>)

    @Query("DELETE FROM visits WHERE tripId = :tripId")
    suspend fun deleteVisitsForTrip(tripId: String)

    @Query("DELETE FROM visits WHERE tripId NOT IN (SELECT id FROM trips)")
    suspend fun deleteOrphanVisits(): Int

    @Query("UPDATE visits SET placeName = :name, isUserOverride = 1 WHERE tripId = :tripId AND sourceId = :sourceId")
    suspend fun updateVisitName(tripId: String, sourceId: String, name: String)
}

@Dao
interface MovementSegmentDao {
    @Query("SELECT tripId FROM movement_segments WHERE sourceId = :source")
    suspend fun containing(source: String): List<String>

    @Query("SELECT * FROM movement_segments WHERE tripId IN (:ids) ORDER BY tripId, startTimestampEpochMs")
    suspend fun pageRows(ids: List<String>): List<MovementSegmentEntity>

    @Query("SELECT * FROM movement_segments WHERE tripId = :tripId ORDER BY startTimestampEpochMs ASC")
    suspend fun getSegmentsForTrip(tripId: String): List<MovementSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<MovementSegmentEntity>)

    @Query("DELETE FROM movement_segments WHERE tripId = :tripId")
    suspend fun deleteSegmentsForTrip(tripId: String)

    @Query("DELETE FROM movement_segments WHERE tripId NOT IN (SELECT id FROM trips)")
    suspend fun deleteOrphanSegments(): Int

    @Query("UPDATE movement_segments SET userOverrideTransportMode = :mode, isUserOverride = 1 WHERE tripId = :tripId AND sourceId = :sourceId")
    suspend fun updateTransportMode(tripId: String, sourceId: String, mode: String)
}

@Dao
interface TripMediaDao {
    @Query("SELECT * FROM trip_media WHERE tripId IN (:ids) ORDER BY tripId, timestampEpochMs")
    suspend fun pageRows(ids: List<String>): List<TripMediaEntity>

    @Query("SELECT mediaKey FROM trip_media WHERE tripId = :tripId AND mediaKey IN (:ids)")
    suspend fun existingKeys(tripId: String, ids: List<String>): List<String>

    @Query("SELECT COUNT(*) FROM trip_media WHERE tripId = :tripId")
    suspend fun countForTrip(tripId: String): Int

    @Query("SELECT * FROM trip_media WHERE tripId = :tripId AND mediaKey = :id")
    suspend fun media(tripId: String, id: String): TripMediaEntity?

    // A second writer must never replace a manual edit with an older snapshot.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun append(items: List<TripMediaEntity>)

    @Query("""
        UPDATE trip_media SET
            matchedVisitId = :visitId, matchedSegmentId = NULL, isUserLocationOverride = 1,
            assignedDayIso = :day, dayAssignmentConfidence = :confidence, dayAssignmentProvenance = 'USER_SELECTED',
            latitude = CASE WHEN locationConfidence='GPS_EXACT' THEN latitude ELSE :lat END,
            longitude = CASE WHEN locationConfidence='GPS_EXACT' THEN longitude ELSE :lon END,
            locationConfidence = CASE WHEN locationConfidence='GPS_EXACT' THEN locationConfidence ELSE 'UNKNOWN' END,
            confidenceScore = CASE WHEN locationConfidence='GPS_EXACT' THEN confidenceScore ELSE 0.0 END
        WHERE tripId = :tripId AND mediaKey IN (:ids) AND (
            :allowManual OR (isUserLocationOverride = 0 AND isRepresentative = 0 AND mimeType NOT LIKE 'video/%'
                AND COALESCE(dayAssignmentProvenance, '') NOT IN ('USER_SELECTED', 'USER_DATE')
                AND instr(mediaKey, ':added:') = 0))
    """)
    suspend fun place(tripId: String, ids: List<String>, day: String?, confidence: String,
                      visitId: String?, lat: Double?, lon: Double?, allowManual: Boolean): Int

    @Query("SELECT * FROM trip_media WHERE tripId = :tripId ORDER BY timestampEpochMs ASC")
    suspend fun getMediaForTrip(tripId: String): List<TripMediaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMediaItems(items: List<TripMediaEntity>)

    @Query("DELETE FROM trip_media WHERE tripId = :tripId")
    suspend fun deleteMediaForTrip(tripId: String)

    @Query("DELETE FROM trip_media WHERE tripId NOT IN (SELECT id FROM trips)")
    suspend fun deleteOrphanMedia(): Int

    @Query("UPDATE trip_media SET matchedVisitId = :visitId, matchedSegmentId = NULL, isUserLocationOverride = 1 WHERE tripId = :tripId AND mediaKey = :mediaKey")
    suspend fun updateMediaVisit(tripId: String, mediaKey: String, visitId: String?): Int

    @Query("UPDATE trip_media SET isRepresentative = :isRepresentative WHERE tripId = :tripId AND mediaKey = :mediaKey")
    suspend fun updateRepresentative(tripId: String, mediaKey: String, isRepresentative: Boolean): Int
}

@Dao
interface UserOverrideDao {
    // Preserve membership when several trips reuse a source ID, including legacy IDs
    // containing '%' or '_'. VIDEO_CLIP uses the exact same prefix range as tripOverrides.
    @Query("""
        SELECT v.tripId AS owner, o.* FROM visits v
        JOIN user_overrides o ON o.targetType='VISIT_NAME' AND o.targetSourceId=v.sourceId
        WHERE v.tripId IN (:ids)
        UNION ALL
        SELECT m.tripId AS owner, o.* FROM movement_segments m
        JOIN user_overrides o ON o.targetType='SEGMENT_TRANSPORT' AND o.targetSourceId=m.sourceId
        WHERE m.tripId IN (:ids)
        UNION ALL
        SELECT t.id AS owner, o.* FROM trips t
        JOIN user_overrides o ON o.targetType='VIDEO_CLIP'
          AND o.targetSourceId >= (t.id || ':') AND o.targetSourceId < (t.id || ';')
        WHERE t.id IN (:ids)
    """)
    suspend fun pageOverrides(ids: List<String>): List<ScopedOverride>

    // Room can use the existing (targetType, targetSourceId) index. Colon and semicolon
    // are adjacent in BINARY order, so the range is the literal "tripId:" prefix, even
    // for old trip identifiers containing LIKE wildcards.
    @Query("""
        SELECT * FROM user_overrides WHERE targetType='VISIT_NAME'
          AND targetSourceId IN (SELECT sourceId FROM visits WHERE tripId=:tripId)
        UNION ALL
        SELECT * FROM user_overrides WHERE targetType='SEGMENT_TRANSPORT'
          AND targetSourceId IN (SELECT sourceId FROM movement_segments WHERE tripId=:tripId)
        UNION ALL
        SELECT * FROM user_overrides WHERE targetType='VIDEO_CLIP'
          AND targetSourceId >= (:tripId || ':') AND targetSourceId < (:tripId || ';')
    """)
    suspend fun tripOverrides(tripId: String): List<UserOverrideEntity>

    @Query("SELECT * FROM user_overrides WHERE targetType IN ('VISIT_NAME','SEGMENT_TRANSPORT')")
    suspend fun routeOverrides(): List<UserOverrideEntity>

    @Query("SELECT * FROM user_overrides WHERE targetSourceId = :sourceId")
    suspend fun getOverridesForSource(sourceId: String): List<UserOverrideEntity>

    @Query("SELECT * FROM user_overrides")
    suspend fun getAllOverrides(): List<UserOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOverride(override: UserOverrideEntity)

    @Query("DELETE FROM user_overrides WHERE targetType = :targetType AND targetSourceId = :sourceId")
    suspend fun deleteOverride(targetType: String, sourceId: String)
}
