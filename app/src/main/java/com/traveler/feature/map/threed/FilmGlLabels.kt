package com.traveler.feature.map.threed

import android.graphics.*
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.common.geo.WorldPoint
import com.traveler.feature.map.renderer.PreparedBasemapPlace
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.video.FilmShot

/** The same MVP matrix as the terrain keeps text upright, including during camera turns. */
internal class FilmGlLabels(private val scene: SceneGeometry, cities: List<PreparedBasemapPlace>,
    private val theme: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL) {
    private data class Name(val text: String, val point: Vec3, val stop: Boolean)
    private val labels = buildList {
        for (visit in scene.model.visits) {
            val name = visit.placeName ?: continue
            if (name.isBlank() || name == "Private place" || name == "Stop") continue
            add(Name(name,EarthGeometry.position(visit.location,scene.surface(visit.location)),true))
        }
        for (city in cities.sortedBy { it.rank }) {
            if (city.rank > 4) continue
            val p = WebMercator.unproject(WorldPoint(city.wx.toDouble(),city.wy.toDouble()))
            add(Name(city.name,EarthGeometry.position(p),false))
        }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val serif = Typeface.create("serif",Typeface.NORMAL)
    private val occupied = ArrayList<RectF>()
    private var x = 0f
    private var y = 0f

    private fun project(p: Vec3, m: FloatArray, w: Int, h: Int): Boolean {
        val d = m[3]*p.x + m[7]*p.y + m[11]*p.z + m[15]
        if (d <= 0) return false
        val nx = (m[0]*p.x + m[4]*p.y + m[8]*p.z + m[12])/d
        val ny = (m[1]*p.x + m[5]*p.y + m[9]*p.z + m[13])/d
        if (nx !in -1.0..1.0 || ny !in -1.0..1.0) return false
        x = ((nx+1)*w*.5).toFloat()
        y = ((1-ny)*h*.5).toFloat()
        return true
    }

    fun draw(c: Canvas, matrix: FloatArray, eye: Vec3, state: TravelPlaybackState, shot: FilmShot) {
        if (shot.media >= .6f) return
        val w = c.width
        val h = c.height
        val u = minOf(w,h)/360f
        occupied.clear()
        val opacity = 1f - shot.media/.6f
        if (!state.isRecordingGap && project(scene.motion(state).position,matrix,w,h)) {
            occupied.add(RectF(x-31*u,y-30*u,x+31*u,y+30*u))
        }
        for ((name,p,stop) in labels) {
            if (occupied.size >= 10) break
            if (eye.dot(p) <= p.dot(p) || !project(p,matrix,w,h)) continue
            if (!stop && shot.title.contains(name,ignoreCase=true)) continue
            if (name == state.currentVisit?.placeName) continue
            paint.typeface = if (stop) serif else Typeface.DEFAULT
            paint.textSize = u * if (stop) 14f else 9.5f
            val half = paint.measureText(name)*.5f
            val cy = y - (if (stop && theme.styled) 51f else if (stop) 14f else 8f)*u
            val box = RectF(x-half-5*u,cy-10*u,x+half+5*u,cy+10*u)
            if (box.left < 12*u || box.right > w-12*u || box.top < 50*u ||
                box.bottom > h-90*u || occupied.any { RectF.intersects(it,box) }) continue
            occupied.add(box)
            val baseline = cy - (paint.ascent()+paint.descent())*.5f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f*u
            paint.color = if (theme.styled) theme.land else shot.light.land
            paint.alpha = (opacity*187).toInt()
            c.drawText(name,x,baseline,paint)
            paint.style = Paint.Style.FILL
            paint.color = if (theme.styled) theme.ink else shot.light.ink
            paint.alpha = (opacity * if (stop) 249 else 174).toInt()
            c.drawText(name,x,baseline,paint)
            c.drawCircle(x,y,u * if (stop) 2.6f else 1.25f,paint)
        }
    }
}
