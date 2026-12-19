package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint

/** A camera coordinate is not a landmark. Require a compatible scene and an
 * unambiguous nearby point of interest before refining a regional prediction. */
internal object LandmarkEvidence {
    private val types=mapOf(
        "tower" to setOf("tower","skyscraper"),
        "bridge" to setOf("bridge"),
        "peak" to setOf("mountain","volcano"),
        "falls" to setOf("waterfall"),
        "heritage" to setOf("castle","statue","monument","palace","temple","cathedral","ruins","shrine"),
        "stadium" to setOf("stadium"), "beach" to setOf("beach")
    )
    private val compatibleLabels = types.values.flatten().toHashSet()
    private val area=Regex("(?i)\\b(island|district|county|neighbou?rhood|mall|municipality|province|county|borough)\\b")
    fun resolve(raw:Recognition?, point:GeoPoint?, precise:Boolean, features:PhotoVisualFeatures):Recognition? {
        val visual=raw?.takeIf { it.supported(point) }
        if (!precise || point==null) return visual
        if (visual!=null && !area.containsMatchIn(visual.name)) return visual
        if (features.emptyFrame || features.faceCount>0 || features.category=="people" ||
            features.category=="food" || features.labels.none { it in compatibleLabels }) return null
        return nearby(visual,features,WorldPlaces.nearby(point,100.0))
    }

    fun nearby(visual:Recognition?, features:PhotoVisualFeatures, places:List<Sight>):Recognition? {
        if(features.emptyFrame || features.category in setOf("people","food") || features.faceCount>0)
            return null
        val candidates=places.filter { sight ->
            sight.distance <= 80 && sight.salience >= 3 && !sight.name.isBlank() &&
                types[sight.kind]?.any { it in features.labels }==true
        }.sortedBy { it.distance - it.salience.coerceAtMost(30) }
        val first=candidates.firstOrNull() ?: return null
        if(candidates.drop(1).any { !it.matches(first.name) && it.distance<first.distance+30 &&
                it.salience*2 >= first.salience }) return null
        // Never promote a district into a specific, visually unrelated monument.
        val display=first.alias.takeIf { it.isNotBlank() && first.name.none { ch->ch in 'A'..'Z' || ch in 'a'..'z' } }
            ?: first.name
        if (visual!=null && first.matches(visual.name)) return visual
        return Recognition(display,.81f)
    }
}
