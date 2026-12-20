package com.traveler.feature.map

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.*
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.video.ExportMapSnapshot
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import kotlin.math.*

class MapSevenAndroidTest {
    private val ctx get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val out get()=File(ctx.getExternalFilesDir(null),"map-seven").apply { mkdirs() }

    @Test fun indexedNamesAndCamera() {
        val sites=listOf("제주" to GeoPoint(33.51,126.52),"서울" to GeoPoint(37.57,126.98),
            "New York" to GeoPoint(40.71,-74.0),"Venice" to GeoPoint(45.438,12.335),
            "Niagara" to GeoPoint(43.08,-79.07),"Manaus" to GeoPoint(-3.14,-60.02))
        val model=TravelMapRenderModel(emptyList(),emptyList())
        val image=Bitmap.createBitmap(768,432,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        File(out,"names.tsv").printWriter().use { report ->
            for (theme in JourneyTheme.entries) {
                val text=MapLettering(ctx,theme)
                for ((city,p) in sites) {
                    val center=WebMercator.project(p)
                    val span=.22/360
                    var first=setOf<String>()
                    for(step in 0..2) {
                        canvas.drawColor(theme.land)
                        val view=TravelViewportCalculator(768,432,SafeContentInsets(),p.longitude,
                            center.x-span*.5+step*span/768,center.y-span*.28125,span,span*.5625)
                        text.flat(canvas,view,model,null,false,false)
                        val names=text.visibleNames.toSet()
                        check(names.isNotEmpty()) { "No places: $city $theme" }
                        if(step>0) check(first.intersect(names).isNotEmpty())
                        if(step==0) first=names
                    }
                    report.println("${theme.id}\t$city\t${first.joinToString()}")
                }
            }
        }
        image.recycle()
    }

    @Test fun visibleGeometryIsPreserved() {
        val data=FloatArray(48000)
        for (i in 0 until 24000) {
            val angle=i*PI/12000
            data[i*2]=(.5+.3*cos(angle)).toFloat()
            data[i*2+1]=(.5+.29*sin(angle)).toFloat()
        }
        val pen=Paint().apply { color=Color.BLACK }
        val index=WorldPathIndex()
        fun pixels(x:Double,y:Double,indexed:Boolean):Bitmap {
            val image=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
            val path=Path()
            if(indexed) index.append(path,data,x,y,6000.0,6000.0,256,256,true)
            else {
                for(i in data.indices step 2) {
                    val px=((data[i]-x)*6000).toFloat();val py=((data[i+1]-y)*6000).toFloat()
                    if(i==0) path.moveTo(px,py) else path.lineTo(px,py)
                }
                path.close()
            }
            Canvas(image).drawPath(path,pen)
            return image
        }
        for ((x,y) in listOf(.78 to .49,.48 to .48,.18 to .50,.23 to .19)) {
            val a=pixels(x,y,true);val b=pixels(x,y,false)
            check(a.sameAs(b))
            a.recycle();b.recycle()
        }
    }

    @Test fun frozenCoastAndPublicLabels()=runBlocking {
        val file=File(ctx.filesDir,"jeju.pbf")
        org.junit.Assume.assumeTrue(file.isFile)
        val bytes=file.readBytes()
        val key=RoutePack.key(GeoPoint(33.51,126.52),12)
        check(key.name=="12-3487-1642.mvt")
        for (theme in JourneyTheme.entries) {
            val labels=mutableListOf<VectorInk.Anchor>()
            val b=VectorInk.draw(bytes,theme,labels)
            check(labels.isNotEmpty())
            val sea = b.getPixel(34,20)
            if (theme==JourneyTheme.HYBRID) {
                check(Color.alpha(sea) in 1..60 && abs(Color.blue(sea)-Color.blue(theme.water)) < 6)
            } else check(sea==theme.water)
            check(b.getPixel(192,380)!=theme.water)
            File(out,"jeju-${theme.id}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
            b.recycle()
        }
        if(InstrumentationRegistry.getArguments().getString("qaV5")!="isolated") return@runBlocking
        val cache=File(ctx.cacheDir,"street_maps_v1").apply { mkdirs() }
        val seed=File(cache,key.name)
        val pinned=File(RoutePack.folder(ctx),key.name)
        check(!pinned.exists() && !seed.exists())
        seed.writeBytes(bytes)
        try {
            check(RoutePack.prepare(ctx,listOf(key)) { _,_-> }==1)
            seed.delete()
            val frozen=ExportMapSnapshot.create(ctx) {}
            try {
                RoutePack.remove(ctx,listOf(key))
                check(File(frozen,key.name).readBytes().contentEquals(bytes))
                val view=GeoDetail(frozen,false,JourneyTheme.ORIGINAL,this) {}
                val result=Bitmap.createBitmap(384,384,Bitmap.Config.ARGB_8888)
                check(view.draw(Canvas(result),key.x/4096.0,key.y/4096.0,1.0/4096,1.0/4096))
                check(view.names().isNotEmpty())
                result.recycle()
            } finally { ExportMapSnapshot.clear(frozen) }
        } finally { seed.delete();pinned.delete() }
        Unit
    }
}
