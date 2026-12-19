package com.traveler.core.media

import android.content.Context
import java.io.File

fun tripMemoryStore(context: Context, tripId: String? = null): TripMemoryStore {
    val analyzer = PhotoVisualAnalyzer(context.applicationContext)
    return TripMemoryStore(File(context.filesDir, "trip_memories"), { PhotoTaste.read(context) }) { photos, _, progress ->
        analyzer.analyze(if (tripId == null) photos else photos.map { TripMediaFiles.resolveMedia(context,tripId,it) }, progress)
    }.also { it.normalSession = analyzer }
}
