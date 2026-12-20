package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.OfflineCityResolver

/** A camera coordinate is not a landmark. Require a compatible scene and an
 * unambiguous nearby point of interest before refining a regional prediction. */
internal object LandmarkEvidence {
    private val types=mapOf(
        "tower" to setOf("tower","skyscraper"),
        "bridge" to setOf("bridge"),
        "peak" to setOf("mountain","volcano"),
        "falls" to setOf("waterfall"),
        "heritage" to setOf("castle","statue","monument","palace","temple","cathedral","ruins","shrine"),
        "stadium" to setOf("stadium"), "beach" to setOf("beach"),
        "shore" to setOf("beach"), "church" to setOf("cathedral","church")
    )
    private val architecture = setOf("building","architecture","roof","skyscraper","tower","palace","monument","stadium","cathedral","church")
    private val contexts = setOf("sky","garden","mountain","landscape","architecture","building","roof","tower")
    private val compatibleLabels = types.values.flatten().toSet() + architecture
    private val heritageSuffix = Regex("(?i) (palace|castle|temple|shrine|cathedral|fortress|monument)$")
    private val area=Regex("(?i)\\b(island|district|county|neighbou?rhood|mall|municipality|province|county|borough)\\b")
    fun resolve(raw:Recognition?, point:GeoPoint?, precise:Boolean, features:PhotoVisualFeatures):Recognition? {
        val visual=raw?.takeIf { it.supported(point.takeIf { precise }) }
        if (!precise || point==null) return visual
        if (visual!=null && !area.containsMatchIn(visual.name)) return visual
        if (features.emptyFrame || features.faceCount>0 || features.category=="people" ||
            features.category=="food" || features.labels.isEmpty()) return null
        val tags = features.labels
        val hasSignal = tags.any { it in compatibleLabels }
        if (!hasSignal && (raw == null || raw.score < .75f || tags.count { it in contexts } < 2)) return null
        val local = WorldPlaces.nearby(point,180.0)
        val sites = if (tags.any { it in architecture }) WorldPlaces.buildings(point,180.0) else emptyList()
        // Reconcile the visual prediction with a real site before considering any other nearby site.
        named(raw, features, local + sites) { OfflineCityResolver.resolveNearestCity(point,15.0)?.name }
            ?.let { return it }
        return nearby(visual,features,local) ?: corroborate(raw,features,local)
            ?: buildingHint(raw,features,sites)

    }

    private fun Sight.displayName():String =
        alias.takeIf { it.isNotBlank() && name.none { c->c in 'A'..'Z' || c in 'a'..'z' } } ?: name

    /** A hint needs a specific visual name. Do not use substring matches or drop arbitrary words. */
    internal fun named(raw:Recognition?, features:PhotoVisualFeatures, sites:List<Sight>,
                       city:()->String?): Recognition? {
        if (raw == null || raw.score !in .75f..1f || raw.name.isBlank() || area.containsMatchIn(raw.name) ||
            features.emptyFrame || features.faceCount>0 || features.category in setOf("food","people")) return null
        val tags = features.labels
        val name = raw.name.trim()
        val stem = name.replace(heritageSuffix,"")
        val matches = sites.filter { site ->
            if (site.name.isBlank() || site.distance !in 0.0..180.0) return@filter false
            when(site.kind) {
                "heritage" -> {
                    val close = site.salience >= 4 && site.distance <= 90 && tags.any { it in architecture }
                    val unique = site.salience >= 12 && site.distance <= 35 && tags.count { it in contexts } >= 2
                    (close || unique) && (site.matches(name) ||
                        (stem != name && stem.length>=5 && site.matches(stem)))
                }
                "hotel" -> {
                    if (raw.score < .90f || "building" !in tags ||
                        tags.none { it=="skyscraper" || it=="tower" }) return@filter false
                    val locality = city()?.takeIf { it.isNotBlank() }
                    site.matches(name) || (locality != null && name.endsWith(" "+locality,true) &&
                        site.matches(name.dropLast(locality.length+1)))
                }
                "building","civic" -> site.distance<=100 && site.salience>=4 &&
                    site.matches(name) && tags.any { it in architecture }
                "stadium","church" -> site.distance<=120 && site.matches(name) &&
                    tags.any { it in types.getValue(site.kind) }
                else -> false
            }
        }
        val first = matches.minByOrNull { it.distance } ?: return null
        if (matches.any { it !== first && !it.matches(first.displayName()) &&
                !first.matches(it.displayName()) && !it.matches(stem) }) return null
        return Recognition(first.displayName(), .81f)
    }

    /** A regional model often returns a district, rather than the building in the frame.
     * Only suggest a unique, prominent site for a compatible architectural scene.
     * A competing specific model label vetoes this fallback. */
    internal fun buildingHint(raw: Recognition?, features: PhotoVisualFeatures, sites: List<Sight>): Recognition? {
        if (raw == null || raw.score !in .80f..1f || !area.containsMatchIn(raw.name) ||
            features.emptyFrame || features.faceCount>0 || features.category!="places") return null
        val tags=features.labels
        if ("building" !in tags) return null
        val candidates=sites.filter { it.salience>=20 && it.distance in 0.0..60.0 &&
            it.kind in setOf("building","civic") && it.name.isNotBlank() }
        val first = candidates.singleOrNull() ?: return null
        if (sites.any { it !== first && it.distance <= first.distance+30 && it.salience*2 >= first.salience &&
                    !it.matches(first.name) }) return null
        val compatible = when(first.kind) {
            "civic" -> "palace" in tags || "monument" in tags
            else -> "tower" in tags && "skyscraper" in tags && "skyline" in tags
        }
        if (!compatible) return null
        return Recognition(first.displayName(),.81f)
    }

    /** A lower regional match can support an explicit geographic hint, never an independent label.
     * Require the same named site (including its local alias), compatible visual tags and a unique site. */
    internal fun corroborate(raw:Recognition?, features:PhotoVisualFeatures, local:List<Sight>):Recognition? {
        if (raw==null || raw.score !in .65f..1f || raw.name.isBlank() || area.containsMatchIn(raw.name) ||
            features.emptyFrame || features.faceCount>0 || features.category in setOf("people","food")) return null
        val supported = local.filter { sight ->
            sight.distance in 0.0..175.0 && sight.salience >= 4 && sight.name.isNotBlank() &&
                types[sight.kind]?.any { it in features.labels } == true
        }
        val first = supported.filter { it.matches(raw.name) }.minByOrNull { it.distance } ?: return null
        if (supported.any { !it.matches(raw.name) && it.distance <= first.distance + 30.0 }) return null
        // Same display convention as nearby(). No increase in the raw model score stored for reanalysis.
        return Recognition(raw.name, .81f)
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
