package com.traveler.domain.repository

import com.traveler.core.database.entity.UserOverrideEntity
import com.traveler.core.model.TransportMode
import com.traveler.core.model.Trip
import kotlinx.coroutines.flow.Flow

data class OrphanCleanupSummary(
    val deletedVisits: Int,
    val deletedSegments: Int,
    val deletedMedia: Int
)

internal const val LIBRARY_PAGE_SIZE = 16

interface TripRepository {
    /** Return compact projections only. Full routes are not retained for the entire library. */
    suspend fun <T : Any> projectPage(ids: List<String>, project: (Trip) -> T): Map<String, T> {
        require(ids.size <= LIBRARY_PAGE_SIZE)
        val output = linkedMapOf<String, T>()
        for (id in ids) getTripById(id)?.let { output[id] = project(it) }
        return output
    }
    fun getAllTrips(): Flow<List<Trip>>
    suspend fun getTripById(tripId: String): Trip?
    suspend fun saveTrip(trip: Trip)
    suspend fun deleteTrip(tripId: String)
    suspend fun cleanOrphanTripData(): OrphanCleanupSummary
    suspend fun updateTransportMode(tripId: String, segmentSourceId: String, mode: TransportMode)
    suspend fun updateVisitName(tripId: String, visitSourceId: String, name: String)
    suspend fun updateMediaVisit(tripId: String, mediaKey: String, visitSourceId: String?)
    suspend fun setRepresentativeMedia(tripId: String, mediaKey: String, isRepresentative: Boolean)
    suspend fun getDurableUserOverrides(): List<UserOverrideEntity>
}
