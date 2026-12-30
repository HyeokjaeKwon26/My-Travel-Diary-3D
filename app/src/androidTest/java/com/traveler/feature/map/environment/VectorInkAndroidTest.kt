package com.traveler.feature.map.environment

import com.traveler.feature.map.JourneyTheme
import java.io.ByteArrayOutputStream
import org.junit.Test

/** Deterministic, offline vector fixtures. All coordinates use the renderer's 384 px extent. */
class VectorInkAndroidTest {
    private fun numbers(vararg values: Int): ByteArray {
        val out=ByteArrayOutputStream()
        for (value in values) {
            var n=value
            while (n>=128) { out.write(128 or (n and 127)); n=n ushr 7 }
            out.write(n)
        }
        return out.toByteArray()
    }
    private fun field(tag:Int,data:ByteArray) = numbers(tag,data.size)+data
    private val words = listOf("motorway","secondary","bridge","tunnel","lake","forest","residential","house")
    private fun layer(name:String,vararg features:ByteArray):ByteArray {
        var bytes = numbers(120,2,40,384) + field(10,name.toByteArray())
        for (key in listOf("class","brunnel")) bytes += field(26,key.toByteArray())
        for (word in words) bytes += field(34,field(10,word.toByteArray()))
        for (feature in features) bytes += field(18,feature)
        return field(26,bytes)
    }
    private fun road(horizontal:Boolean,grade:String=""):ByteArray {
        val tags = numbers(0,if(horizontal) 0 else 1) +
            if(grade.isEmpty()) byteArrayOf() else numbers(1,words.indexOf(grade))
        val line = if(horizontal) numbers(9,0,384,10,768,0) else numbers(9,384,0,10,0,768)
        return field(18,tags)+numbers(24,2)+field(34,line)
    }
    private fun square(kind:String,hole:Boolean=false):ByteArray {
        // Outer [64,320] ring, then a real courtyard [128,256] in the same feature.
        val outline=numbers(9,128,128,26,512,0,0,512,511,0,15)
        val interior=if(hole) numbers(9,128,383,26,0,256,256,0,0,255,15) else byteArrayOf()
        return field(18,numbers(0,words.indexOf(kind)))+numbers(24,3)+field(34,outline+interior)
    }

    @Test fun roadContinuityAndGradeDoNotDependOnFeatureOrder() {
        fun cross(grade:String="",reverse:Boolean=false) = VectorInk.draw(
            if(reverse) layer("transportation",road(false,grade),road(true))
            else layer("transportation",road(true),road(false,grade)),JourneyTheme.ORIGINAL)
        val road=cross()
        val reverse=cross(reverse=true)
        val bridge=cross("bridge")
        val tunnel=cross("tunnel")
        try {
            check(road.sameAs(reverse))
            check(road.getPixel(192,192)==DaylightInk.Road.MOTORWAY.color)
            check(tunnel.getPixel(192,192)==road.getPixel(192,192))
            check(bridge.getPixel(192,192)==DaylightInk.Road.SECONDARY.color)
            check(road.getPixel(0,192)==road.getPixel(383,192))
            check(road.getPixel(0,192)==road.getPixel(160,192))
            check(road.getPixel(25,25)==0)
        } finally {
            road.recycle(); reverse.recycle(); bridge.recycle(); tunnel.recycle()
        }
    }

    @Test fun hybridKeepsTheSatelliteVisibleBeneathMappedFaces() {
        val water=VectorInk.draw(layer("water",square("lake")),JourneyTheme.HYBRID)
        val city=VectorInk.draw(layer("landuse",square("residential"))+
            layer("transportation",road(true)),JourneyTheme.HYBRID)
        try {
            check(water.getPixel(15,15)==0)
            check((water.getPixel(192,192) ushr 24) in 1..60)
            check((city.getPixel(90,90) ushr 24) in 1..50)
            check(city.getPixel(192,192)==DaylightInk.Road.MOTORWAY.color)
        } finally {
            city.recycle(); water.recycle()
        }
    }

    @Test fun onlyRealFootprintsReceiveInkAndCourtyardsStayOpen() {
        val theme=JourneyTheme.ORIGINAL
        val house=VectorInk.draw(layer("building",square("house",true)),theme)
        val water=VectorInk.draw(layer("water",square("lake")),theme)
        val forest=VectorInk.draw(layer("landcover",square("forest")),theme)
        try {
            check(house.getPixel(192,192)==0)
            check(house.getPixel(85,85) ushr 24==255)
            check(house.getPixel(192,320)!=0 && house.getPixel(192,324)==0)
            check(water.getPixel(192,192)==theme.water)
            // Inland lakes must not erase the underlying terrain outside the polygon.
            check(water.getPixel(15,15)==android.graphics.Color.TRANSPARENT)
            check(DaylightInk.coastal("ocean") && !DaylightInk.coastal("lake"))
            check(forest.getPixel(192,192)==DaylightInk.cover("landcover","forest"))
            check(forest.getPixel(15,15)==0)
        } finally {
            house.recycle(); water.recycle(); forest.recycle()
        }
    }
}
