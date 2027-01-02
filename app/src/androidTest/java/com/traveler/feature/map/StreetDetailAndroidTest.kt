package com.traveler.feature.map

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.feature.map.environment.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.Test
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.core.media.StoryDurationProfile
import com.traveler.feature.video.TravelVideoExporter
import com.traveler.feature.video.VideoResolution

class StreetDetailAndroidTest {
    private val app get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val cities=listOf(GeoPoint(40.758,-73.9855), GeoPoint(37.5665,126.978))

    @Test fun silentManhattanMovie() {
        val a=GeoPoint(40.7580,-73.9853)
        val b=GeoPoint(40.7668,-73.9789)
        val start=java.time.Instant.parse("2026-08-17T16:00:00Z").toEpochMilli()
        val path=listOf(a,b)
        val length=com.traveler.core.common.geo.GeodesicUtils.pathDistanceMeters(path)
        val stops=listOf(
            Visit("south",location=a,startTimestampEpochMs=start,endTimestampEpochMs=start+360000,placeName="Times Square"),
            Visit("north",location=b,startTimestampEpochMs=start+1080000,endTimestampEpochMs=start+1440000,placeName="Central Park"))
        val walk=MovementSegment("walk",start+360000,start+1080000,a,b,
            simplifiedPoints=path,distanceMeters=length,durationMillis=720000,
            transport=TransportPrediction(TransportMode.WALK,.99f,"synthetic"),
            geometryProvenance=GeometryProvenance.SIMPLIFIED_OBSERVED)
        val trip=Trip("city","맨해튼 산책","2026-08-17","2026-08-17",length)
        val model=TravelMapRenderModel(stops,listOf(walk))
        val result=runBlocking {
            checkNotNull(TravelVideoExporter.exportVideo(app,trip,model,StoryDurationProfile.SHORT,
                includeMusic=false,resolution=VideoResolution.HD))
        }
        val reader=android.media.MediaMetadataRetriever()
        try {
            reader.setDataSource(result.absolutePath)
            val duration=checkNotNull(reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
            check(duration>1000)
            checkNotNull(reader.getFrameAtTime(duration*500,android.media.MediaMetadataRetriever.OPTION_CLOSEST)).recycle()
            result.copyTo(File(app.getExternalFilesDir(null),"manhattan.mp4"),overwrite=true)
        } finally { reader.release() }
    }

    /** Offline build tool. The optional raster contains native premultiplied pixels
     * so no lossy conversion (including an alpha round trip) changes a road. */
    @Test fun generateStreetInk() {
        if (InstrumentationRegistry.getArguments().getString("buildInk")!="yes") return
        val lib=StreetLibrary(app.assets)
        val outDir=File(app.getExternalFilesDir(null),"street-ink").apply { mkdirs() }
        val raw=java.nio.ByteBuffer.allocate(384*384*4)
        File(outDir,"timing.csv").printWriter().use { log ->
            log.println("key,readUs,renderUs")
            for(name in lib.names.sorted()) {
                val (z,x,y)=name.removeSuffix(".mvt").split("-").map(String::toInt)
                val key=GeoDetail.Key(z,x,y)
                val anchors=mutableListOf<VectorInk.Anchor>()
                val start=System.nanoTime()
                val bytes=checkNotNull(lib.bytes(key))
                val read=System.nanoTime()
                val bitmap=VectorInk.draw(bytes,JourneyTheme.ORIGINAL,anchors)
                log.println("$name,${(read-start)/1000},${(System.nanoTime()-read)/1000}")
                raw.clear()
                bitmap.copyPixelsToBuffer(raw)
                bitmap.recycle()
                val file=File(outDir,"$name.ink")
                java.io.DataOutputStream(java.util.zip.DeflaterOutputStream(file.outputStream().buffered())).use { out ->
                    out.writeInt(0x53545231)
                    out.writeInt(anchors.size)
                    for(a in anchors) {
                        out.writeFloat(a.x);out.writeFloat(a.y);out.writeUTF(a.text);out.writeUTF(a.kind)
                    }
                    out.write(raw.array())
                }
            }
        }
    }

    @Test fun everyBundledCellCanBeDecoded() {
        val lib=StreetLibrary(app.assets)
        check(lib.names.isNotEmpty())
        for (name in lib.names.sorted()) {
            val (z,x,y)=name.removeSuffix(".mvt").split("-").map(String::toInt)
            val key=GeoDetail.Key(z,x,y)
            val data=checkNotNull(lib.bytes(key))
            val original=mutableListOf<VectorInk.Anchor>()
            val bitmap=VectorInk.draw(data,JourneyTheme.ORIGINAL,original)
            val anchors=mutableListOf<VectorInk.Anchor>()
            val fast=checkNotNull(lib.raster(key,anchors)) { name }
            check(bitmap.sameAs(fast) && original==anchors) { name }
            fast.recycle()
            check(bitmap.width==384 && bitmap.height==384) { name }
            bitmap.recycle()
        }
        check(lib.bytes(GeoDetail.Key(14,0,0))==null)
    }

    @Test fun nearAndFarWithNoNetworkOrDiskTiles() {
        val library=StreetLibrary(app.assets)
        for (city in cities) {
            val folder=File(app.cacheDir,"street-test-${System.nanoTime()}")
            val p=WebMercator.project(city)
            val worker=CoroutineScope(Dispatchers.IO+SupervisorJob())
            val image=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(image)
            try {
                for(live in listOf(false,true)) {
                    val data=GeoDetail(folder,live,JourneyTheme.ORIGINAL,worker,library=library) {}
                    data.allow(false)
                    fun draw(width:Double):List<GeoDetail.Stroke> {
                        val strokes=mutableListOf<GeoDetail.Stroke>()
                        data.draw(canvas,p.x-width/2,p.y-width/2,width,width,strokes=strokes)
                        return strokes
                    }
                    runBlocking {
                        withTimeout(30000) {
                            while(true) {
                                val close=draw(1.2/8192)
                                if(close.any { it.source<0L } && close.any { it.source>0L && it.opacity==255 })break
                                delay(60)
                            }
                        }
                    }
                    check(draw(30.0/8192).none { it.source<0L })
                    check(!folder.exists())
                }
            } finally {
                worker.cancel()
                image.recycle()
            }
        }
    }
}
