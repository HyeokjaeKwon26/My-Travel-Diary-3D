package com.traveler.feature.map

import android.graphics.RectF
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelPlaybackState
import java.io.File
import kotlin.math.*
import org.junit.Test

/** Replays the label layer at fixed scale, independently of map downloads and GPU speed.
 * An optional local track is never written to the output. */
class LabelCoverageAndroidTest {
    @Test fun sparsePortraitKeepsContextWithoutMovingTownDotsOrCoveringControls() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val p=GeoPoint(42.99,-76.83)
        val model=TravelMapRenderModel(emptyList(),emptyList()).apply {
            regionalNames=RegionalNames(PlaceAtlas.load(context),emptyList())
        }
        val frame=TravelPlaybackState(.4f,1000L,p,TransportMode.CAR,0f,
            cameraCenter=p,cameraSpanLat=1.5,cameraSpanLng=.72)
        for (theme in JourneyTheme.entries) {
            val type=MapLettering(context,theme)
            type.groundRadius=.38
            for (hidden in listOf(false,true,false)) {
                val button=if(hidden) DiaryBox(10f,1430f,130f,1530f) else DiaryBox(10f,1250f,130f,1350f)
                type.sourceFootprint=SourceFootprint(720,1544,button,hidden)
                type.layout(720,1544,model,frame,p,2.8,3.7,false,theme.styled,{ pt,xy ->
                    xy[0]=(360+(pt.longitude-p.longitude)*1000).toFloat()
                    xy[1]=(772-(pt.latitude-p.latitude)*1000).toFloat()
                    true
                },{_,box ->
                    check(!button.intersects(box.left,box.top,box.right,box.bottom))
                    if (!hidden) check(box.bottom<=1544-300)
                })
                check(type.visibleNames.size>=4) { "$theme ${type.visibleNames}" }
            }
        }
    }


    @Test fun movingWindows() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val out = ctx.getExternalFilesDir(null)!!
        val local = InstrumentationRegistry.getArguments().getString("localProbe") == "true"
        val points = if (local) File(out, "probe.csv").readLines().map {
            val fields = it.split(',')
            GeoPoint(fields[0].toDouble(), fields[1].toDouble())
        } else List(96) { GeoPoint(42.965 + .027 * sin(it * .09), -77.2 + .009 * it) }
        val model = TravelMapRenderModel(emptyList(), emptyList()).apply {
            regionalNames = RegionalNames(PlaceAtlas.load(ctx), emptyList())
        }
        val audit = InstrumentationRegistry.getArguments().getString("auditLabels") == "true"
        if (ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName != "20.0.0") {
            val resolver = PlaceResolver(JourneyPlaces.load(ctx), Localities.load(ctx),
                PlaceChapters(com.traveler.feature.map.story.TravelStoryTimeline.build(model)))
            val near = points.count { resolver.proximity(it)!=null }
            val named = points.count { resolver.proximity(it)!=null || resolver.bearings(it)!=null }
            File(out, "references.txt").writeText("total=${points.size} near=$near withDistance=$named")
            if (!local) check(named > near && named == points.size)
        }
        val sets = StringBuilder()
        val csv = StringBuilder("span,film,frame,count,micros,rasters,signature\n")
        for (film in listOf(false, true)) for (span in listOf(.07, .22, .48)) {
            val w = if (film) 1280 else 720
            val h = if (film) 720 else 1544
            val labels = MapLettering(ctx, JourneyTheme.ORIGINAL)
            val boxes = mutableListOf<RectF>()
            val scale = min(w,h) / (span * 2)
            points.forEachIndexed { i, p ->
                val state = TravelPlaybackState(i.toFloat()/points.size, i*1000L, p, TransportMode.CAR, 0f,
                    cameraCenter=p, cameraSpanLat=h/scale, cameraSpanLng=w/scale, animationTimeSeconds=i/30.0)
                val cosLat = cos(Math.toRadians(p.latitude))
                boxes.clear()
                val start = System.nanoTime()
                labels.layout(w,h,model,state,p,h/scale*.5,w/scale*.5/cosLat,film,false,{ pt,xy ->
                    xy[0] = (w*.5 + Math.IEEEremainder(pt.longitude-p.longitude,360.0)*scale*cosLat).toFloat()
                    xy[1] = (h*.5 - (pt.latitude-p.latitude)*scale).toFloat()
                    true
                },{ _,rect -> boxes.add(RectF(rect)) })
                val us = (System.nanoTime()-start)/1000
                check(boxes.size == labels.visibleNames.size)
                boxes.forEachIndexed { index, box ->
                    check(box.left >= 0 && box.top >= 0 && box.right <= w && box.bottom <= h)
                    check(!RectF.intersects(box, RectF(w*.5f-68, h*.5f-68, w*.5f+68, h*.5f+60)))
                    for (k in 0 until index) check(!RectF.intersects(box,boxes[k]))
                }
                val signature = if (audit) {
                    val key = labels.visibleNames.joinToString("|")+boxes.joinToString("|")
                    java.util.zip.CRC32().apply { update(key.toByteArray()) }.value
                } else 0L
                if (audit) sets.appendLine("$span-$film\t$i\t" + labels.visibleNames.sorted().joinToString("|"))
                csv.appendLine("$span,$film,$i,${boxes.size},$us,${labels.rasterizedCount},$signature")
            }
        }
        File(out, "coverage.csv").writeText(csv.toString())
        if (audit) File(out, "coverage.tsv").writeText(sets.toString())
    }
}
