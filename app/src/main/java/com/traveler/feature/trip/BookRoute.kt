package com.traveler.feature.trip

import android.content.Context
import android.graphics.*
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.*
import com.traveler.feature.atlas.PhotoShield
import com.traveler.feature.map.renderer.*
import com.traveler.feature.video.ExportPrivacy
import kotlin.math.round

/** Never carry raw tracks, precise photo positions, source IDs or timestamps into an illustration. */
internal object BookRoute {
    fun publishable(v: Visit):Boolean {
        val name=v.placeName?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (name.any { it.isISOControl() || it in "<>\\/" } || ".." in name || ':' in name) return false
        return ExportPrivacy.label(v)!="Private place"
    }

    fun plan(trip:Trip, dates:Set<String>, places:Boolean, requested:Boolean): TravelMapRenderModel? {
        if (!requested || !places || dates.isEmpty()) return null
        val shield=PhotoShield(trip)
        val selected=trip.days.asSequence().filter { it.dateIso in dates }
            .flatMap { it.items.asSequence() }.filterIsInstance<TripDayItem.VisitItem>().map { it.visit }
            .filter { publishable(it) && !shield.hidden(it) }
            .distinctBy { it.id }.take(600)
        val stops=arrayListOf<Visit>()
        for (v in selected) {
            val p=GeoPoint(round(v.location.latitude*20)/20,round(v.location.longitude*20)/20)
            if (stops.lastOrNull()?.location==p) continue
            val order=stops.size+1
            val start=order*3600000L
            stops += Visit("stop-"+order,placeName=ExportPrivacy.label(v).take(32),
                location=p,startTimestampEpochMs=start,endTimestampEpochMs=start+60000L)
        }
        if (stops.size<2) return null
        val connections=stops.zipWithNext { a,b ->
            MovementSegment("leg-"+a.id,a.endTimestampEpochMs,b.startTimestampEpochMs,a.location,b.location,
                distanceMeters=GeodesicUtils.distanceMeters(a.location,b.location),
                durationMillis=b.startTimestampEpochMs-a.endTimestampEpochMs,
                transport=TransportPrediction(TransportMode.UNKNOWN,0f,"overview"),
                geometryProvenance=GeometryProvenance.ESTIMATED_GEODESIC)
        }
        return TravelMapRenderModel(stops,connections)
    }

    fun image(c:Context,model:TravelMapRenderModel):Bitmap {
        val bitmap=Bitmap.createBitmap(1440,1000,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val renderer=TravelMapRenderer()
        val (base,detail)=BundledBasemapCache.load(c.applicationContext)
        renderer.setPreparedRegionalBasemap(base)
        renderer.surface=EarthSurface(c,com.traveler.feature.map.JourneyTheme.ORIGINAL)
        renderer.networks=MapNetworks(detail)
        renderer.renderOverview(canvas,1440,1000,model,SafeContentInsets(70f,70f,70f,100f))
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(25,55,49) }
        canvas.drawRect(0f,940f,1440f,1000f,p)
        p.textSize=24f
        p.color=Color.WHITE
        canvas.drawText("여정 요약  ·  대략적인 위치와 이동 순서",32f,979f,p)
        p.textAlign=Paint.Align.RIGHT
        canvas.drawText("© OpenStreetMap contributors  ·  Natural Earth",1408f,979f,p)
        return bitmap
    }
}
