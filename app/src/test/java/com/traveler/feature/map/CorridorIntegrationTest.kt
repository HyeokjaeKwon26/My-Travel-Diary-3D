package com.traveler.feature.map

import com.traveler.core.common.geo.*
import com.traveler.core.model.*
import com.traveler.core.model.TransportMode.*
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** A real protobuf tile, with two consecutive links, encoded without a network dependency. */
class CorridorIntegrationTest {
    private fun number(i:Int):ByteArray=if(i<128)byteArrayOf(i.toByte())
        else byteArrayOf((i or 128).toByte())+number(i ushr 7)
    private fun blob(t:Int,bytes:ByteArray)=number(t)+number(bytes.size)+bytes
    private fun text(t:Int,s:String)=blob(t,s.toByteArray())
    private fun tile(kind:String,oneway:Boolean=false):ByteArray {
        // x/y start at 2048. Include a pronounced bend at (2108,2078).
        val line=number(9)+number(4096)+number(4096)+number(18)+number(120)+number(60)+number(120)+number(59)
        val tags=blob(18,byteArrayOf(0,0,1,1))
        val feature=tags+byteArrayOf(24,2)+blob(34,line)
        val layer=text(10,"transportation")+blob(18,feature)+text(26,"class")+text(26,"oneway")+
            blob(34,text(10,kind))+blob(34,byteArrayOf(40,if(oneway)1 else 0))+number(40)+number(4096)+byteArrayOf(120,2)
        return blob(26,layer)
    }

    @Test fun storedNetworkAcrossLatitudesAndModesIsAlsoTheFrozenFilmNetwork()=runBlocking {
        val dir=Files.createTempDirectory("corridor").toFile()
        try {
            for(origin in listOf(GeoPoint(-33.87,151.20),GeoPoint(35.67,139.75),
                GeoPoint(40.7,-74.0),GeoPoint(0.0,179.99),GeoPoint(63.0,-21.0))) {
                val key=RoutePack.key(origin,13)
                fun p(x:Int,y:Int)=WebMercator.unproject(WorldPoint((key.x+x/4096.0)/8192,(key.y+y/4096.0)/8192))
                val a=p(2048,2048);val b=p(2168,2048)
                val expected=p(2108,2078)
                val file=File(dir,key.name)
                for((mode,kind) in listOf(CAR to "primary",TRAIN to "rail",FERRY to "ferry",
                    WALK to "path",BICYCLE to "cycleway",SUBWAY to "transit")) {
                    file.writeBytes(tile(kind,true))
                    val leg=MovementSegment("observed",0,60000L,a,b,simplifiedPoints=listOf(a,b),
                        durationMillis=60000L,distanceMeters=120.0,transport=TransportPrediction(mode,.9f,"test"),
                        geometryProvenance=GeometryProvenance.OBSERVED)
                    val input=TravelMapRenderModel(emptyList(),listOf(leg))
                    val live=RouteAlignment.apply(input,dir)
                    check(live==RouteAlignment.apply(input,dir,setOf(key.name)))
                    val path=live.segments.single().simplifiedPoints
                    check(path.size==3 && path.first()==a && path.last()==b) { "$mode at $origin" }
                    check(GeodesicUtils.distanceMeters(path[1],expected)<.01)
                    check(live.segments.single().copy(simplifiedPoints=listOf(a,b))==leg)
                    check(RouteAlignment.apply(input,dir,emptySet())===input)
                    for(unchanged in listOfNotNull(leg.copy(isUserOverride=true),leg.copy(userOverrideMode=CAR),
                        leg.copy(geometryProvenance=GeometryProvenance.ENDPOINT_INTERPOLATED),
                        if(mode==WALK)null else leg.copy(simplifiedPoints=listOf(b,a)))) {
                        val protected=input.copy(segments=listOf(unchanged))
                        check(RouteAlignment.apply(protected,dir)==protected)
                    }
                }
            }
        } finally { dir.deleteRecursively() }
        Unit
    }
}
