package com.traveler.feature.map.environment

import org.junit.Test

class DaylightInkTest {
    @Test fun continuousRoadHierarchyAndSeparateBridgeDecks() {
        val tiers = listOf("track","service","minor","tertiary","secondary","primary","trunk","motorway")
            .map { checkNotNull(DaylightInk.road(it)) }
        check(tiers.zipWithNext().all { (a,b) -> a.core<b.core && a.core+a.casing < b.core+b.casing })
        check(tiers.last().core<4f)
        check(DaylightInk.level("bridge") > DaylightInk.level(""))
        check(DaylightInk.level("tunnel") < DaylightInk.level(""))
        check(DaylightInk.level("ford")==DaylightInk.level(""))
        for (tag in listOf("ferry","aerialway","unknown","")) check(DaylightInk.road(tag)==null)
    }

    @Test fun mappedLandCoverIsDistinctAndNeverInventsUnclassifiedLand() {
        val palette = listOf("wood","grass","sand","ice","wetland","residential","industrial","farmland")
            .map { DaylightInk.cover("landcover",it) }
        check(palette.toSet().size==palette.size && palette.all { it ushr 24==255 })
        check(DaylightInk.cover("park","national_park") != 0)
        check(DaylightInk.cover("landuse","unknown")==0)
        val green=DaylightInk.cover("landcover","forest")
        check((green ushr 8 and 255) > (green ushr 16 and 255))
    }
}
