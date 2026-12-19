package com.traveler.feature.video

import com.traveler.core.model.Visit
import com.traveler.feature.map.renderer.TravelMapRenderModel

/** Screen labels only. The separate public-photo workflow excludes protected areas. */
object ExportPrivacy {
    private val personal = Regex("""(?i)\b(?:home|work|office|inferred_home|inferred_work)\b|자택|우리\s*집|본가|직장|사무실|회사|(?:^|[\s(])집(?:$|[\s)앞근주·])|(?:부모님|친구|엄마|아빠|할머니|할아버지)\s*집""")
    private val address = Regex("""(?i)\b\d+[a-z]?\s+.{0,100}\b(?:street|st|road|rd|avenue|ave|drive|dr|lane|ln|court|ct|boulevard|blvd|way|place|pl|terrace|highway|hwy)\b|[가-힣]+(?:로|길|동|리|가|읍|면)\s*\d+|\d+\s*(?:번지|동|호|층|丁目|番地)|\b(?:apt|unit|suite)\.?\s*#?\d|[-+]?\d{1,3}\.\d{4,}\s*[, ]\s*[-+]?\d{1,3}\.\d{4,}""")
    private val numberedPlace = Regex("""(?i)^(?:pier|terminal|gate|platform|route|station)\s*\d+[a-z]?$|^[\p{L}\d ·.()-]+(?:공원|공항|터미널|빌딩|경기장|박물관|미술관|전망대|역|호선|출구|대교|해수욕장)$""")
    fun sensitive(value: String) = personal.containsMatchIn(value) || address.containsMatchIn(value)
    fun label(value: String): String {
        val name = value.trim()
        return if (sensitive(name) || (name.any(Char::isDigit) && !numberedPlace.matches(name))) "Private place" else value
    }
    fun label(visit: Visit): String = if (visit.placeId?.lowercase() in setOf("home","work","inferred_home","inferred_work"))
        "Private place" else label(visit.placeName ?: "Stop")
    fun title(value: String): String = if (sensitive(value)) "My Travel Story" else value
    fun generalize(model: TravelMapRenderModel) = model.copy(visits = model.visits.map {
        it.copy(placeName = label(it), placeAddress = null)
    })
}
