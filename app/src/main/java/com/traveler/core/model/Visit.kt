package com.traveler.core.model

import com.traveler.core.common.geo.GeoPoint
import kotlinx.serialization.Serializable

@Serializable
data class Visit(
    val id: String,
    val placeName: String? = null,
    val placeAddress: String? = null,
    val placeId: String? = null,
    val location: GeoPoint,
    val startTimestampEpochMs: Long,
    val endTimestampEpochMs: Long,
    val confidence: Float = 1.0f,
    val timezoneId: String? = null,
    val isUserOverride: Boolean = false
) {
    // Display-only. Storage, identity, edits and photo protection keep using the raw visit.
    val hasAutomaticPlaceLabel: Boolean
        get() = isAutomaticPlaceLabel(placeName, isUserOverride)
    val displayPlaceName: String?
        get() = if (hasAutomaticPlaceLabel) null else placeName?.trim()?.ifBlank { null }

    companion object {
        // Legacy UI cached "Home · City". Match the known separator, never substrings in real names.
        fun isAutomaticPlaceLabel(raw: String?, manual: Boolean): Boolean {
            if (manual || raw == null) return false
            val name = raw.trim()
            return name.equals("home", true) || name.equals("work", true) ||
                name.equals("inferred_home", true) || name.equals("inferred_work", true) ||
                name.startsWith("Home · ", true) || name.startsWith("Work · ", true)
        }
    }

    val durationMillis: Long
        get() = maxOf(0L, endTimestampEpochMs - startTimestampEpochMs)
}
