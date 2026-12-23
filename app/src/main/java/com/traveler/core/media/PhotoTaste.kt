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
    // Generic on-device topic labels only. Never persist a face, landmark name or URI as a preference.
    private val topics = setOf("beach","waterfall","sunset","snow","mountain","bridge","temple","tower",
        "statue","skyline","flower","forest","lake","river","animal","dog","cat","food","dessert",
        "coffee","sushi","boat","train","bicycle","architecture","castle","garden","museum","landscape",
        "people","portrait","selfie","smile","airplane","night","ocean","island","water")
    internal fun topicWeights(values:List<String>): Map<String,Int> {
        val sums = mutableMapOf<String,Int>()
        for (value in values) {
            val key=value.removePrefix("-")
            if (key in topics) sums[key]=(sums[key] ?: 0)+if(value.startsWith("-")) -1 else 1
        }
        return sums.filterValues { it!=0 }.mapKeys { "topic/"+it.key }.mapValues { it.value.coerceIn(-3,3)*22 }
    }
    fun vote(c: Context, trip: String, photo: MediaItem, selected: Boolean) {
        val key = "vote/" + TripMediaFiles.hash(trip) + "/" + TripMediaFiles.hash(photo.id)
        val category = photo.visualFeatures?.category
        val editor = prefs(c).edit()
        if (selected && learns(c) && category in categories.keys) editor.putString(key, category)
        else editor.remove(key)
        editor.apply()
    }
    private fun choice(trip:String,id:String) = "hint/" + TripMediaFiles.hash(trip) + "/" + TripMediaFiles.hash(id)
    fun hint(c:Context,trip:String,id:String) = prefs(c).getString(choice(trip,id),null)?.let { if(it.startsWith("-")) -1 else 1 } ?: 0
    fun respond(c:Context,trip:String,photo:MediaItem,value:Int) {
        val category=photo.visualFeatures?.category ?: return
        if(!learns(c) || category !in categories) return
        val edit=prefs(c).edit()
        val labels=photo.visualFeatures.labels.filter { it in topics }.distinct().take(5)
        val key=choice(trip,photo.id).replaceFirst("hint/","topics/")
        if(value==0 || labels.isEmpty()) edit.remove(key)
        else edit.putStringSet(key, labels.mapTo(mutableSetOf()) { if(value<0) "-"+it else it })
        if(value==0) edit.remove(choice(trip,photo.id))
        else edit.putString(choice(trip,photo.id),if(value>0) category else "-$category")
        edit.apply()
    }
    fun forget(c: Context, trip: String) {
        val hash=TripMediaFiles.hash(trip)
        val changes = prefs(c).edit()
        prefs(c).all.keys.filter { it.startsWith("vote/$hash/") || it.startsWith("hint/$hash/") || it.startsWith("topics/$hash/") }.forEach { changes.remove(it) }
        check(changes.commit()) { "정리 상태를 저장할 수 없습니다." }
    }
    fun weights(picks: Set<String>, votes: List<String>): Map<String, Int> {
        val counts = votes.groupingBy { it }.eachCount()
        return categories.keys.associateWith {
            (if (it in picks) 135 else 0) + 22 * (counts[it] ?: 0).coerceAtMost(4)
        }.filterValues { it > 0 }
    }
    fun combine(picks:Set<String>, votes:List<String>, feedback:List<String>):Map<String,Int> {
        val base=weights(picks,votes)
        val counts=feedback.groupingBy { it }.eachCount()
        return categories.keys.associateWith { key ->
            val explicit=((counts[key] ?: 0)-(counts["-$key"] ?: 0)).coerceIn(-3,3)
            ((base[key] ?: 0) + explicit*45).coerceIn(-135,260)
        }.filterValues { it!=0 }
    }
    fun read(c: Context): Map<String, Int> {
        val hidden = TripTrash.ids(c).map(TripMediaFiles::hash).toSet()
        val votes = if (!learns(c)) emptyList() else prefs(c).all.mapNotNull { (key, value) ->
            if (key.startsWith("vote/") && key.split('/').getOrNull(1) !in hidden) value as? String else null
        }
        val feedback=if(!learns(c)) emptyList() else prefs(c).all.mapNotNull { (key,value) ->
            if(key.startsWith("hint/") && key.split('/').getOrNull(1) !in hidden) value as? String else null
        }
        val topicVotes=if (!learns(c)) emptyList() else prefs(c).all.flatMap { (key,v) ->
            if (key.startsWith("topics/") && key.split('/').getOrNull(1) !in hidden)
                (v as? Set<*>)?.filterIsInstance<String>().orEmpty() else emptyList()
        }
        return combine(chosen(c),votes,feedback)+topicWeights(topicVotes)
    }
}
