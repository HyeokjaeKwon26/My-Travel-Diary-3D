package com.traveler.feature.map.threed

import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.video.CameraRail
import com.traveler.feature.video.FilmShot
import kotlin.math.*

/**
 * Plan in Earth coordinates, not longitude, so a flight across the date line has no cut.
 * Store scalar channels and shared atlas runs only. Texture memory stays independent of duration.
 */
internal class FilmFlight(
    scene: SceneGeometry, width: Int, height: Int, private val fps: Int, count: Int,
    stateAt: (Float) -> TravelPlaybackState, shotAt: (TravelPlaybackState,Float) -> FilmShot,
    check: (Int) -> Unit
) {
    private val channels = Array(9) { DoubleArray(count) }
    private val runs = arrayOfNulls<Run>(count)
    internal class Run(val window: OfflineMapDrape.Window, val start: Int, val level: Int) {
        var length = 0
        fun plan(): StreetTilePlan = with(window) {
            // Four independently bounded quadrants preserve street resolution on the
            // oblique view. Never send this union to a network-backed session.
            val tiles = LinkedHashSet<StreetTile>()
            val half = span*.5
            for (dx in 0..1) for (dy in 0..1) {
                val left = x + half*dx
                val top = y + half*dy
                tiles += StreetTilePlan.film(MapFootprint(left,top,left+half,top+half),level).tiles
            }
            StreetTilePlan(tiles.toList(),level)
        }
    }
    init {
        val aspect = width.toDouble()/height
        for (i in 0 until count) {
            if (i % 32 == 0) check(i)
            val seconds = i.toFloat()/fps
            val state = stateAt(seconds)
            val frame = scene.camera.frame(state,width,height)
            val shot = shotAt(state,seconds)
            val p = frame.focus
            channels[0][i] = p.x
            channels[1][i] = p.y
            channels[2][i] = p.z
            channels[3][i] = p.length()
            channels[4][i] = ln(frame.distance*com.traveler.feature.video.journeyFraming(state))
            val lead = if (state.currentSegment == null || state.isRecordingGap) Vec3(0.0,0.0,0.0)
                else scene.motion(state).cameraForward * (.075*sin(PI*shot.phase))
            channels[5][i] = lead.x
            channels[6][i] = lead.y
            channels[7][i] = lead.z
            channels[8][i] = shot.media.toDouble()
        }
        val sx = CameraRail.smooth(channels[0],fps)
        val sy = CameraRail.smooth(channels[1],fps)
        val sz = CameraRail.smooth(channels[2],fps)
        channels[4] = CameraRail.zoom(channels[4],fps)
        for (k in 5..8) channels[k] = CameraRail.smooth(channels[k],fps,.15)
        var active: Run? = null
        for (i in 0 until count) {
            if (i%128 == 0) check(count)
            val raw = xyz(i,0)
            val deviation = Vec3(sx[i],sy[i],sz[i])-raw
            val delta = deviation.length()
            val distance = exp(channels[4][i])
            val p = (raw + deviation*(CameraRail.correction(delta,.085*distance)/max(1e-14,delta))).unit()
            channels[0][i] = p.x
            channels[1][i] = p.y
            channels[2][i] = p.z
            channels[4][i] = distance
            val lat = Math.toDegrees(asin(p.y.coerceIn(-1.0,1.0)))
            if (distance>=.65 || (distance>=.1 && abs(lat)>=78)) { active=null; continue }
            val next = OfflineMapDrape.frameWindow(lat,Math.toDegrees(atan2(-p.z,p.x)),distance,aspect)
            val level = if (distance>=.1) -1 else floor(log2(14.0/next.span)).toInt().coerceIn(0,17)
            // Retain one coherent atlas until there is insufficient margin to pan or zoom.
            if (active==null || (active.level<0)!=(level<0) ||
                !active.window.containsCenter(next.x+next.span*.5,next.y+next.span*.5,next.span)) {
                active = Run(next,i,level)
            }
            active.length++
            runs[i] = active
        }
    }

    private fun xyz(i: Int,k: Int) = Vec3(channels[k][i],channels[k+1][i],channels[k+2][i])
    fun index(t: Float) = (t*fps).roundToInt().coerceIn(runs.indices)
    fun camera(i: Int) = JourneyFrame(xyz(i,0)*channels[3][i],channels[4][i])
    fun lead(i: Int) = xyz(i,5)
    fun framing(i: Int) = channels[8][i].toFloat()
    fun run(i: Int) = runs[i]
    fun next(run: Run) = runs.getOrNull(run.start + run.length)
    fun blend(i: Int): Float {
        val run = runs[i] ?: return 1f
        val duration = min(max(1,run.length-1),max(1,(.50*fps).roundToInt()))
        val t = ((i-run.start).toFloat()/duration).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }
}
