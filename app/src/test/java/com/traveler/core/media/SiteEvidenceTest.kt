package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import java.io.File
import org.junit.Test

class SiteEvidenceTest {
    private val p=GeoPoint(48.85,2.35)
    private val scene=PhotoVisualFeatures(1L,400f,.9f,listOf(.2f),
        category="places",labels=listOf("sky","tower","skyscraper","skyline","building"))
    @Test fun supplementalDataCoversSeveralContinents() {
        val index = PlaceIndex { File("src/main/assets/architecture.gaz").inputStream() }
        val cities = listOf(GeoPoint(51.505,-.12),GeoPoint(37.79,-122.4),
            GeoPoint(-33.86,151.21),GeoPoint(35.68,139.76))
        for (city in cities) {
            val first=index.near(city,15000.0)
            check(first.isNotEmpty() && first.all { it.distance<=15000.0 })
            index.trim()
            check(index.near(city,15000.0)==first)
        }
    }
    @Test fun aSharedPrefixOrAnImpreciseLocationIsInsufficient() {
        val castle=Sight(p,"heritage","성","Silverwood",18,12.0)
        fun find(name:String, f:PhotoVisualFeatures=scene, site:Sight=castle) =
            LandmarkEvidence.named(Recognition(name,.79f),f,listOf(site)) { null }
        check(find("Silverwood Castle")?.name=="Silverwood")
        check(find("Silverwood Hotel")==null)
        check(find("Silverwood Annex")==null)
        check(find("Silverwood Castle",site=castle.copy(distance=115.0))==null)
        check(find("Silverwood Castle",scene.copy(faceCount=1))==null)
        check(find("Silverwood Castle",scene.copy(labels=listOf("cloud")))==null)
        check(LandmarkEvidence.resolve(Recognition("Silverwood Castle",.79f),p,false,scene)==null)
        val hotel=Sight(p,"hotel","Sunrise Court","",0,120.0)
        fun tower(city:String,score:Float)=LandmarkEvidence.named(
            Recognition("Sunrise Court Chicago",score),scene,listOf(hotel)){ city }
        check(tower("Chicago",.92f)?.name==hotel.name)
        check(tower("Boston",.92f)==null && tower("Chicago",.85f)==null)
    }
    @Test fun noGenericPromotionForRivalSiteOrWeakContext() {
        val one=Sight(p,"building","Harbor Tower","",50,20.0)
        val broad=Recognition("Harbor District",.92f)
        fun resolve(sites:List<Sight>,v:PhotoVisualFeatures=scene,raw:Recognition=broad) =
            LandmarkEvidence.buildingHint(raw,v,sites)
        check(resolve(listOf(one))?.name==one.name)
        check(resolve(listOf(one,one.copy(name="West Tower")))==null)
        check(resolve(listOf(one.copy(distance=120.0)))==null)
        check(resolve(listOf(one),scene.copy(labels=listOf("building","sky")))==null)
        check(resolve(listOf(one),scene.copy(category="food"))==null)
        check(resolve(listOf(one),raw=Recognition("Union Tower",.89f))==null)
        check(resolve(listOf(one),raw=Recognition("Market District",.55f))==null)
    }
}
