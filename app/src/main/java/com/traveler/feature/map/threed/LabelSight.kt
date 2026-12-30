package com.traveler.feature.map.threed

import com.traveler.core.common.geo.GeoPoint
import kotlin.math.*

private val fractions=doubleArrayOf(.12,.32,.55,.78,.92)
internal fun labelInSight(target:Vec3,eye:Vec3,elevation:(GeoPoint)->Double?):Boolean {
    val ray=eye-target
    for(t in fractions) {
        val p=target+ray*t
        val d=p.length()
        val height=(d-1)*EarthGeometry.R
        if(height>9200) break
        val lat=Math.toDegrees(asin((p.y/d).coerceIn(-1.0,1.0)))
        val lon=Math.toDegrees(atan2(-p.z,p.x))
        val ground=elevation(GeoPoint(lat,lon)) ?: continue
        if(ground>height+12) return false
    }
    return true
}
