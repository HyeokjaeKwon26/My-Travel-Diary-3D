package com.traveler.core.media

import android.content.Context
import com.traveler.core.model.MediaItem

/** Local category votes only. Never store a face, coordinates, or a gallery URI here. */
internal object PhotoTaste {
    val categories = linkedMapOf("scenery" to "풍경", "people" to "인물", "places" to "건축·도시",
        "food" to "음식", "activity" to "활동")
    private fun prefs(c: Context) = c.getSharedPreferences("photo_taste_v1", Context.MODE_PRIVATE)
    fun chosen(c: Context) = prefs(c).getStringSet("chosen", emptySet()).orEmpty().intersect(categories.keys)
    fun learns(c: Context) = prefs(c).getBoolean("learn", true)
    fun set(c: Context, picked: Set<String>, learn: Boolean) {
        prefs(c).edit().putStringSet("chosen", picked.toSet()).putBoolean("learn", learn).apply()
    }
    fun clear(c: Context) { prefs(c).edit().clear().putBoolean("learn", false).apply() }
    fun vote(c: Context, trip: String, photo: MediaItem, selected: Boolean) {
        val key = "vote/" + TripMediaFiles.hash(trip) + "/" + TripMediaFiles.hash(photo.id)
        val category = photo.visualFeatures?.category
        val editor = prefs(c).edit()
        if (selected && learns(c) && category in categories.keys) editor.putString(key, category)
        else editor.remove(key)
        editor.apply()
    }
    fun forget(c: Context, trip: String) {
        val prefix = "vote/" + TripMediaFiles.hash(trip) + "/"
        val changes = prefs(c).edit()
        prefs(c).all.keys.filter { it.startsWith(prefix) }.forEach { changes.remove(it) }
        changes.apply()
    }
    fun weights(picks: Set<String>, votes: List<String>): Map<String, Int> {
        val counts = votes.groupingBy { it }.eachCount()
        return categories.keys.associateWith {
            (if (it in picks) 135 else 0) + 22 * (counts[it] ?: 0).coerceAtMost(4)
        }.filterValues { it > 0 }
    }
    fun read(c: Context): Map<String, Int> {
        val hidden = TripTrash.ids(c).map(TripMediaFiles::hash).toSet()
        val votes = if (!learns(c)) emptyList() else prefs(c).all.mapNotNull { (key, value) ->
            if (key.startsWith("vote/") && key.split('/').getOrNull(1) !in hidden) value as? String else null
        }
        return weights(chosen(c), votes)
    }
}
