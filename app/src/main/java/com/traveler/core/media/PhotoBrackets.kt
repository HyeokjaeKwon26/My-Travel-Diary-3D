package com.traveler.core.media

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.*

/** Only the two original, adjacent GPS observations can vouch for an unlocated capture.
 * Never chain estimates or synthesize coordinates. Preserve the EXIF and all manual decisions. */
internal object PhotoBrackets {
    private val reliable = setOf(TimestampConfidence.EXIF_EXACT, TimestampConfidence.EXIF_LOCAL, TimestampConfidence.MEDIASTORE)
    fun assign(photos: List<MediaItem>): List<MediaItem> {
        val inferred = mutableMapOf<String,String>()
        val sorted = photos.filter { it.timestampEpochMs != null }.sortedBy { it.timestampEpochMs }
        var start = -1
        for ((end,right) in sorted.withIndex()) {
            if (right.location == null && !right.isUserLocationOverride && right.matchedSegmentId == null && right.matchedVisitId == null) continue
            val prior = start
            start = end
            if (prior < 0 || end == prior+1) continue
            val left = sorted[prior]
            val visit = left.matchedVisitId ?: continue
            val a = left.timestampEpochMs!!
            val b = right.timestampEpochMs!!
            if (b-a !in 1L..600_000L || left.assignedDayIso == null || left.assignedDayIso != right.assignedDayIso ||
                visit != right.matchedVisitId || left.captureTimezoneId != right.captureTimezoneId ||
                left.isUserLocationOverride || right.isUserLocationOverride ||
                left.timestampConfidence !in reliable || right.timestampConfidence !in reliable ||
                left.locationConfidence != LocationConfidenceLevel.GPS_EXACT || right.locationConfidence != LocationConfidenceLevel.GPS_EXACT ||
                left.location == null || right.location == null || GeodesicUtils.distanceMeters(left.location,right.location)>100) continue
            for (i in prior+1 until end) {
                val item = sorted[i]
                if (item.timestampEpochMs!! <= a || item.timestampEpochMs >= b || item.timestampConfidence !in reliable ||
                    item.assignedDayIso != left.assignedDayIso || item.captureTimezoneId != left.captureTimezoneId ||
                    item.matchedVisitId != null || item.dayAssignmentConfidence == DayAssignmentConfidence.AMBIGUOUS ||
                    item.isVideo || item.isUserLocationOverride || item.dayAssignmentProvenance=="USER_SELECTED" ||
                    item.captureEvidence in setOf(MediaCaptureEvidence.SCREENSHOT,MediaCaptureEvidence.DOWNLOADED_OR_EXTERNAL) ||
                    item.fileName.contains("screenshot",true) || item.fileName.contains("스크린샷")) continue
                inferred[item.id] = visit
            }
        }
        return photos.map { x -> inferred[x.id]?.let { visit ->
            x.copy(matchedVisitId=visit, locationConfidence=LocationConfidenceLevel.VISIT_INFERRED, confidenceScore=.8f)
        } ?: x }
    }
}
