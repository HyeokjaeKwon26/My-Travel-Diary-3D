package com.traveler.core.media

/** Screen only the analysis input. Never exclude a file from the trip or change an override. */
internal object PhotoTriage {
    // Version 8.0 already ran the complete pipeline. Its generation keys include content,
    // region model digest and GPS, so complete entries remain safe after upgrading.
    fun reusable(value: PhotoVisualFeatures, model: String?, precise: Boolean): Boolean {
        if (value.subjectModel != model) return false
        if (precise && (value.emptyFrame || value.faceScreened || value.landmarkScreened)) return false
        return value.emptyFrame || (value.labelsComputed && (value.facesComputed || value.faceScreened))
    }

    // A second ML Kit client costs more than it saves for a short album on small CPUs.
    fun splitPass(photos: Int, cores: Int) = photos >= if (cores <= 2) 48 else 24

    fun worthAccelerating(cpu: Long, accelerated: Long) =
        cpu > 0 && accelerated > 0 && accelerated.toDouble()/cpu < .80
    fun equivalent(a: FloatArray, b: FloatArray): Boolean {
        if (a.isEmpty() || a.size != b.size) return false
        var best = 0
        var other = 0
        for (i in a.indices) {
            if (!a[i].isFinite() || !b[i].isFinite() || kotlin.math.abs(a[i]-b[i]) > .005f) return false
            if (a[i] > a[best]) best = i
            if (b[i] > b[other]) other = i
        }
        return best == other && (.8f <= a[best]) == (.8f <= b[other]) &&
            (.95f <= a[best]) == (.95f <= b[other])
    }

    private val placeHints = setOf("outdoor","architecture","building","sky","tower","landmark",
        "bridge","statue","monument","mountain","temple","castle","river","beach","city","travel",
        "street","sculpture","sunset","tourism","palace","house","road","landscape","church","art")
    private val closeUps = setOf("cuisine","food","meal","dish","sushi","cup","pizza","coffee","dessert","tableware","drink")
    fun skipSight(labels: List<String>, reliableGps: Boolean, pinned: Boolean,
                  nearSight: () -> Boolean): Boolean {
        if (pinned || !reliableGps || labels.any { it in placeHints }) return false
        return labels.count { it in closeUps } >= 2 && !nearSight()
    }

    private val portraitHints = setOf("people","person","face","human","baby","child","selfie","smile","portrait","skin","bride","groom","wedding","crowd","beard")
    fun needsPortrait(pinned: Boolean, labels: List<String>, screenedFaces: Int?) =
        pinned || screenedFaces == null || screenedFaces > 0 || labels.isEmpty() || labels.any { it in portraitHints }

    // Extremely dark, nearly uniform frames (e.g. lens covered) or blown-out white frames.
    // Preserve stars, silhouettes, simple graphics and intentional low-key photography.
    fun emptyFrame(rgb: IntArray, pinned: Boolean): Boolean {
        if (pinned || rgb.isEmpty()) return false
        var dark = true
        var white = true
        for (p in rgb) {
            val r = p shr 16 and 255
            val g = p shr 8 and 255
            val b = p and 255
            dark = dark && maxOf(r,g,b) <= 2
            white = white && minOf(r,g,b) >= 253
            if (!dark && !white) return false
        }
        return true
    }
}

/** Group potential bursts by capture time. Reuse inference only on identical model input,
 * never on a perceptual hash alone. Every frame keeps its own coordinates and story slot. */
internal class BurstIndex {
    private val recent = object : LinkedHashMap<String,PhotoVisualFeatures>(20,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,PhotoVisualFeatures>?) = size > 16
    }
    fun sensitiveNeighbor(visual: PhotoVisualFeatures): Boolean =
        recent.values.any { (it.faceCount > 0 || it.subjectCandidate != null) && it.similar(visual) }
    fun find(key: String?) = key?.let { recent[it] }
    fun remember(key: String?, features: PhotoVisualFeatures) {
        if (key != null && features.labelsComputed && (features.facesComputed || features.faceScreened))
            recent[key] = features
    }
    companion object {
        fun candidates(times: List<Long?>): BooleanArray {
            val flags = BooleanArray(times.size)
            val sorted = times.indices.filter { times[it] != null }.sortedBy { times[it] }
            for (i in 1 until sorted.size) {
                val a = sorted[i-1]
                val b = sorted[i]
                if (times[b]!! - times[a]!! in 0L..6000L) { flags[a] = true; flags[b] = true }
            }
            return flags
        }
    }
}
