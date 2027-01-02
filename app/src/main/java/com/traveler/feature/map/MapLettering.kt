package com.traveler.feature.map

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.common.geo.WorldPoint
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.renderer.TravelViewportCalculator
import kotlin.math.*

/** Public place names use an outlined typeface. Diary stops use the same halo as public names.
 * The same layout is projected through the active map camera on Canvas and OpenGL. */
internal class MapLettering(context: Context, private val style: JourneyTheme) {
    companion object { const val MAX_LABELS = 12 }
    private val app = context.applicationContext
    private val window by lazy { Localities.load(app).Window() }
    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val stamp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val names = LinkedHashSet<String>()
    internal val visibleNames: Set<String> get() = names
    private val retained = HashSet<String>()
    private val aliases = HashSet<String>()
    // Per renderer. Only world Y is independent of the viewport and the wrap reference.
    private val latitudes = DoubleArray(1024) { Double.NaN }
    private val worldY = DoubleArray(latitudes.size)
    private fun mercatorY(lat: Double): Double {
        val slot = lat.hashCode() and (latitudes.size - 1)
        if (latitudes[slot] != lat) {
            worldY[slot] = WebMercator.project(lat, 0.0).y
            latitudes[slot] = lat
        }
        return worldY[slot]
    }
    private val occupied = ArrayList<RectF>()
    private val point = FloatArray(2)
    private val route=ScreenRouteIndex()
    private val signs=SignWindow()
    private val closeSigns=SignWindow()
    private val localWindow by lazy { Localities.load(app).Window() }
    // Half the shorter ground dimension at the vehicle, in latitude degrees.
    // Perspective frustum bounds also contain the horizon and are much larger.
    var groundRadius: Double? = null
    var sourceFootprint: SourceFootprint? = null
    private var lastSource: DiaryBox? = null
    var lineOfSight:((GeoPoint)->Boolean)?=null
    private data class Caption(val text:String,val bitmap:Bitmap,val rect:RectF,val x:Float,val y:Float,
        val anchor: GeoPoint, val kind: Kind, val born: Double)
    var opacity = 1f
        private set
    private var lastClock = Double.NaN
    private var lastScale = 0.0
    private var previous=ArrayList<Caption>(10)
    private var batch=ArrayList<Caption>(10)
    private var lastWidth=0
    private var lastHeight=0
    private var lastProgress=0f
    private var lastVisits: Any?=null
    private val boxes = RectF()
    private data class Label(val text: String, val kind: Kind)
    private data class Metrics(val name: String, val width: Int, val height: Int)
    // Bounds are cheap to retain even when a dense city has hundreds of overlapping
    // candidates. Rejected placements must never evict a visible bitmap.
    private val bounds = android.util.LruCache<Label, Metrics>(512)
    private val sprites = object : android.util.LruCache<Label, Bitmap>(1536) {
        override fun sizeOf(key: Label, value: Bitmap) = max(1,value.allocationByteCount/1024)
    }
    internal val rasterizedCount: Int get() = sprites.putCount()
    var detail: com.traveler.feature.map.environment.GeoDetail?=null
    private enum class Kind { STOP, CAPITAL, TOWN, PEAK, STREET, WATER, FLOATING }
    private val pixel = style == JourneyTheme.PIXEL
    private val face = if (pixel) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        else Typeface.create(if (style == JourneyTheme.SCROLL) "serif" else "sans-serif", Typeface.BOLD)

    private fun configure(kind: Kind) {
        ink.typeface = face
        ink.textSize = when (kind) {
            Kind.STOP -> 13.6f
            Kind.CAPITAL -> 15f
            Kind.STREET -> 11.5f
            else -> 12.9f
        }
        ink.letterSpacing = if (kind == Kind.STOP) .012f else .02f
        ink.style = Paint.Style.FILL
    }

    private fun measure(key: Label): Metrics {
        bounds[key]?.let { return it }
        configure(key.kind)
        val stop = key.kind == Kind.STOP
        val name = TextUtils.ellipsize(key.text, ink, if (stop) 146f else 117f, TextUtils.TruncateAt.END).toString()
        val width = ceil(ink.measureText(name)).toInt() + if (stop) 14 else 21
        return Metrics(name, width, if (stop) 24 else 23).also { bounds.put(key, it) }
    }

    private fun image(key: Label): Bitmap {
        sprites[key]?.let { return it }
        val kind = key.kind
        val (name, w, h) = measure(key)
        configure(kind)
        val stop = kind == Kind.STOP
        val big = kind == Kind.CAPITAL
        val peak = kind == Kind.PEAK
        val dark = style.hud or -0x1000000
        val ivory = 0xfffff8e4.toInt()
        val gold = 0xffffce75.toInt()
        val b = Bitmap.createBitmap(w*3,h*3,Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(3f,3f)
        val y = h*.5f
        val base = y-(ink.ascent()+ink.descent())*.5f
        ink.strokeJoin = Paint.Join.ROUND
        ink.strokeCap = Paint.Cap.ROUND
        if (stop) {
            ink.style = Paint.Style.STROKE
            ink.color = ivory
            ink.strokeWidth = 3.6f
            c.drawText(name,7f,base,ink)
            ink.style = Paint.Style.FILL
            ink.color = dark
            c.drawText(name,7f,base,ink)
        } else if (kind == Kind.STREET && (name.endsWith("번 도로") ||
                (name.length <= 9 && name.any { it.isDigit() } && name.none { it.isLowerCase() }))) {
            // Neutral route badge. Never infer a national highway class from a bare number.
            val radius = if (pixel) 0f else 4f
            ink.color = ivory
            c.drawRoundRect(2f,2f,w-2f,h-2f,radius,radius,ink)
            ink.style = Paint.Style.STROKE
            ink.color = dark
            ink.strokeWidth = 1.25f
            c.drawRoundRect(3f,3f,w-3f,h-3f,radius,radius,ink)
            ink.style = Paint.Style.FILL
            c.drawText(name,(w-ink.measureText(name))*.5f,base,ink)
        } else {
            val outline = if (peak) 0xfffcf1d3.toInt() else ivory
            ink.style = Paint.Style.STROKE
            ink.color = outline
            ink.strokeWidth = if (big) 3.8f else 3.25f
            c.drawText(name,if (kind == Kind.WATER || kind == Kind.STREET) 10f else 15f,base,ink)
            ink.style = Paint.Style.FILL
            ink.color = if (kind==Kind.WATER) {
                if (style==JourneyTheme.SCROLL) 0xff225b65.toInt() else 0xff114e70.toInt()
            } else dark
            c.drawText(name,if (kind == Kind.WATER || kind == Kind.STREET) 10f else 15f,base,ink)
            if (peak) {
                val triangle = Path().apply {
                    moveTo(7f,y-5);lineTo(12f,y+3);lineTo(2f,y+3);close()
                }
                ink.color = ivory
                ink.style = Paint.Style.STROKE
                ink.strokeWidth = 2.8f
                c.drawPath(triangle,ink)
                ink.style = Paint.Style.FILL
                ink.color = dark
                c.drawPath(triangle,ink)
            } else if(kind!=Kind.STREET && kind!=Kind.WATER && kind!=Kind.FLOATING) {
                ink.color = ivory
                c.drawCircle(7f,y,if (big) 6f else 4.6f,ink)
                ink.color = dark
                c.drawCircle(7f,y,if (big) 4.55f else 3.1f,ink)
                ink.color = if (big) gold else ivory
                c.drawCircle(7f,y,if (big) 2.45f else 1.25f,ink)
            }
        }
        sprites.put(key,b)
        return b
    }

    fun flat(c: Canvas, view: TravelViewportCalculator, model: TravelMapRenderModel,
             state: TravelPlaybackState?, film: Boolean, symbols: Boolean, diary: DiaryJourney? = null) {
        val x = view.viewportMinX+view.spanX*.5
        val center = WebMercator.unproject(WorldPoint(x-floor(x),view.viewportMinY+view.spanY*.5))
        val latRadius = view.spanY*185*cos(Math.toRadians(center.latitude))*(1+min(2.0,view.spanY*4))
        layout(view.width,view.height,model,state,center,latRadius,view.spanX*182,film,symbols,
            { p, xy ->
                view.toScreenAtY(mercatorY(p.latitude), WebMercator.unwrapLongitude(view.referenceLng,p.longitude),xy)
                true
            }, { b, box -> stamp.alpha = (opacity*255).roundToInt(); c.drawBitmap(b,null,box,stamp) }, diary)
    }

    fun layout(w: Int, h: Int, model: TravelMapRenderModel, state: TravelPlaybackState?,
               center: GeoPoint, latRadius: Double, lonRadius: Double, film: Boolean, symbols: Boolean,
               project: (GeoPoint,FloatArray)->Boolean, draw: (Bitmap,RectF)->Unit, diary: DiaryJourney? = null) {
        // Hysteresis only within a prominence band, never displace a more important city.
        // A previous offset may be stale after controls appear, hide or change height.
        val source = sourceFootprint?.project(w, h, film)
        if (source != lastSource) previous.clear()
        lastSource = source
        val progress=state?.progress ?: -1f
        if (lastWidth!=w || lastHeight!=h || model.visits!==lastVisits ||
            progress<lastProgress || progress-lastProgress>.055f) {
            previous.clear()
            names.clear()
        }
        lastProgress=progress; lastWidth=w; lastHeight=h; lastVisits=model.visits
        aliases.clear()
        retained.clear()
        retained.addAll(names)
        names.clear()
        if (state?.isTitleCardActive == true || state?.isEndCardActive == true ||
            state?.isRecordingGap==true || state?.currentVisit?.placeName=="Private place" || min(w,h)<100) { previous.clear(); return }
        val u = min(w,h)/360f
        val wide = w>h*1.4f
        val top = if (film) 54f else if (state==null) 26f else if (wide) 78f else 94f
        val bottom = when {
            film -> 85f
            state == null -> 42f
            source != null && sourceFootprint?.controlsHidden == true -> 18f
            wide -> 85f
            else -> min(150f,h/u*.32f)
        }
        val ground = groundRadius ?: min(latRadius, lonRadius * cos(Math.toRadians(center.latitude)))
        val clock = state?.animationTimeSeconds ?: Double.NaN
        val contiguous = previous.isNotEmpty() && clock-lastClock in 0.0..0.55 &&
            ground / lastScale in .72..1.4 && state != null && state.activePhoto == null && !state.isOverflight
        if (!contiguous && state != null) {
            previous.clear()
            retained.clear()
        }
        lastClock = clock
        lastScale = ground
        val orient = state != null && !state.isOverflight && state.activePhoto == null && ground < 3.0
        val maxNames = if (wide) (if (orient) MAX_LABELS else 10) else if (orient) 8 else 7
        occupied.clear()
        val pins = if (state == null && !film) diary?.obstacles(w,h).orEmpty() else emptyList()
        val privateStop = state?.currentVisit?.placeName=="Private place"
        if (state?.activePhoto != null) {
            // Keep the outer margins available for regional context while the photograph is visible.
            occupied += RectF(w*.13f,h*.15f,w*.87f,h*.84f)
        }
        fun visible(p: GeoPoint): Boolean = project(p,point) &&
            point[0] in 0f..w.toFloat() && point[1] in 0f..h.toFloat()
        var vehicle: RectF? = null
        if (state!=null && visible(state.currentPosition)) {
            val x=point[0]; val y=point[1]
            vehicle = RectF(x-34*u,y-34*u,x+34*u,y+30*u)
            occupied.add(vehicle)
        }
        val points = state?.currentSegment?.simplifiedPoints
        route.reset(w,h)
        if (points!=null) for (p in points) {
            if (project(p,point)) route.add(point[0],point[1]) else route.gap()
        }
        var self:RectF?=null
        fun fits(l: Float,t: Float,r: Float,b: Float, tight: Boolean, checkSource: Boolean = true): Boolean {
            if (l<6*u || t<top*u || r>w-6*u || b>h-bottom*u) return false
            // In a narrow gap the other sprite already provides a halo. Relax only the
            // extra vertical padding, never the control, actual sprite or route clearance.
            val pad = if (tight) 0f else 3*u
            boxes.set(l-4*u,t-pad,r+4*u,b+pad)
            if (checkSource && source?.intersects(boxes.left, boxes.top, boxes.right, boxes.bottom) == true) return false
            for (i in occupied.indices) {
                val other = occupied[i]
                if (other!==self && RectF.intersects(other,boxes)) return false
            }
            if (tight) boxes.set(l-4*u,t-3*u,r+4*u,b+3*u)
            return !route.intersects(boxes.left,boxes.top,boxes.right,boxes.bottom)
        }
        fun free(l: Float,t: Float,r: Float,b: Float) = fits(l,t,r,b,false)
        fun place(text: String,kind: Kind,x: Float,y: Float,anchor:GeoPoint): Boolean {
            if (text in names || text.isBlank()) return false
            val stop=kind==Kind.STOP
            var label = Label(text, kind)
            val metrics = measure(label)
            val width = metrics.width * u
            val height = metrics.height * u
            val left = when {
                stop -> (x-width/2).coerceIn(6*u,max(6*u,w-width-6*u))
                kind == Kind.WATER || kind == Kind.STREET -> x-width/2
                else -> x-7*u
            }
            val edge = if (stop) y-(if (symbols || state!=null) 42 else 11)*u-height else y-height*.5f
            fun adjacent(l: Float, t: Float): Boolean {
                if (source == null || !source.intersects(l-4*u,t-3*u,l+width+4*u,t+height+3*u)) return false
                // The control must be the reason this candidate failed. Otherwise an
                // off-screen stop can displace an already visible public place name.
                if (stop && !fits(l,t,l+width,t+height,tight=false,checkSource=false)) return false
                if (source.nearbyCaption(l,t,width,height,w.toFloat(),u) { a,b,c,d ->
                    pins.none { it.intersects(a-4*u,b-3*u,c+4*u,d+3*u) } && free(a,b,c,d)
                }) return true
                // A second destination can fit between the previous flag and the button.
                val shelf = source.top - height - u
                return stop && abs(shelf-t) <= 54*u &&
                    pins.none { it.intersects(l-4*u,shelf-3*u,l+width+4*u,shelf+height+3*u) } &&
                    fits(l,shelf,l+width,shelf+height,true)
            }
            fun stopAt(l: Float, t: Float) = free(l,t,l+width,t+height) || adjacent(l,t)
            val shifted = when {
                pins.isNotEmpty() -> {
                    if (adjacent(left,edge)) true else {
                        diaryCaption(x,y,width,height,w.toFloat(),u,stop,symbols,pins,::free) ?: return false
                        false
                    }
                }
                stop -> {
                    val side = (if (state!=null) 41f else if (symbols) 23f else 10f)*u
                    val mid = y-height*.5f-(if (symbols) 16f else 0f)*u
                    // A route can force a destination to a shoulder. Check the button
                    // again there, not just at the initial position above the anchor.
                    // With no large pin, try the actual stop first. Keep the high slot as
                    // a fallback for the vehicle, route and playback controls.
                    val close = state?.currentSegment != null && !symbols && !state.isOverflight &&
                        free(left,y-12*u-height,left+width,y-12*u)
                    if (!close && !stopAt(left,edge) && !stopAt(left,y+(if (state!=null) 38 else 11)*u) &&
                        !stopAt(x+side,mid) && !stopAt(x-side-width,mid)) return false
                    false
                }
                free(left,edge,left+width,edge+height) -> false
                adjacent(left,edge) -> true
                state?.isOverflight != true && alternateLabel(x,y,width,height,u,::free) -> true
                orient && (kind==Kind.TOWN || kind==Kind.CAPITAL) &&
                    vehicle?.contains(x,y)==true && besideVehicle(vehicle,x,y,width,height,u,::free) -> true
                else -> return false
            }
            // Do not move a town dot or peak symbol to a false coordinate.
            if (shifted && (kind==Kind.TOWN || kind==Kind.CAPITAL || kind==Kind.PEAK)) {
                label = Label(text, Kind.FLOATING)
            }
            if (lineOfSight?.invoke(anchor)==false) return false
            val rect=RectF(boxes)
            occupied += rect
            val old = previous.firstOrNull { it.text == text && it.anchor == anchor }
            val born = old?.born ?: if (contiguous) clock else clock - .2
            batch.add(Caption(text,image(label),rect,x,y,anchor,kind,born))
            names.add(text)
            // Split a bilingual caption once, not for every town considered later.
            val divider = text.indexOf(" · ")
            if (divider >= 0) {
                aliases.add(text.substring(0,divider))
                aliases.add(text.substring(divider+3))
            }
            return true
        }
        // Reserve landmark silhouettes before placing the surrounding towns.
        for (v in model.visits) {
            if (occupied.size>=28) break
            if (!visible(v.location)) continue
            val x=point[0];val y=point[1]
            occupied += RectF(x-15*u,y-(if (symbols) 36 else 5)*u,x+15*u,y+6*u)
        }
        for (v in model.visits) {
            if (privateStop || names.size>=min(4,maxNames-2)) break
            if (v.hasAutomaticPlaceLabel) continue
            val text=v.publicCaption() ?: model.regionalNames?.stops?.get(v.id) ?: continue
            if (text=="Private place" || text=="Stop" || !visible(v.location)) continue
            place(text,Kind.STOP,point[0],point[1],v.location)
        }
        // Reproject the same geographic anchors first. Never keep a bitmap at its old
        // screen coordinates. A route, occlusion, the information control or a photo wins.
        // Leave room for new major centres and for at least two context signs.
        if (contiguous && orient) {
            for (old in previous) {
                if (names.size >= maxNames - 3) break
                if (old.kind != Kind.TOWN && old.kind != Kind.CAPITAL && old.kind != Kind.PEAK) continue
                if (!visible(old.anchor)) continue
                val x = point[0]
                val y = point[1]
                if (y < (top-8)*u || y > h-(bottom-8)*u ||
                    abs(x-old.x) > 72*u || abs(y-old.y) > 72*u) continue
                place(old.text, old.kind, x, y, old.anchor)
            }
        }
        // Reserve context even when all the high zoom tile anchors lie offscreen.
        // Deliberately prefer only one of each type before filling the other slots.
        val prepared=model.regionalNames
        if (prepared!=null && state!=null && !state.isOverflight && names.size<maxNames-2) {
            // Query around the road surface, not the distant edge of the skyward frustum.
            // Town and water anchors remain real projected coordinates even when zooming.
            val span = if (orient) min(max(latRadius,lonRadius), ground*1.6) else max(latRadius,lonRadius)
            val candidates=signs.around(prepared,center,span,span)
            var occupiedKinds=0
            var waterCount=0
            val before=names.size
            val lake=signs.lakeAnchor
            if (orient && lake!=null && visible(lake.point) &&
                place(lake.name,Kind.WATER,point[0],point[1],lake.point)) waterCount++
            for (sign in candidates) {
                if(names.size>=maxNames-2 || names.size-before>=3) break
                val category=1 shl sign.kind
                val water=sign.kind==PlaceAtlas.LAKE || sign.kind==PlaceAtlas.RIVER
                if((if (water) waterCount>=2 else occupiedKinds and category!=0) ||
                    sign.name in names || !visible(sign.point)) continue
                val kind=when(sign.kind) {
                    PlaceAtlas.LAKE,PlaceAtlas.RIVER -> Kind.WATER
                    PlaceAtlas.LANDMARK -> Kind.FLOATING
                    else -> Kind.STREET
                }
                if(place(sign.name,kind,point[0],point[1],sign.point)) {
                    occupiedKinds=occupiedKinds or category
                    if (water) waterCount++
                }
            }
            // The regional pass intentionally omits roads. Query only a small cached
            // neighbourhood instead of loading every road in a whole province.
            if (orient && span > .25 && ground <= .75 && occupiedKinds and (1 shl PlaceAtlas.ROAD)==0 &&
                names.size<maxNames-2) {
                for (sign in closeSigns.around(prepared,center,.18,.18)) {
                    if (sign.kind==PlaceAtlas.ROAD && visible(sign.point) &&
                        place(sign.name,Kind.STREET,point[0],point[1],sign.point)) break
                }
            }
        }
        // The regional index fills offline gaps. Reserve at most two slots for
        // nearby streets and waterways, and avoid repeating translated town names.
        if (!privateStop && state?.isOverflight != true && (max(latRadius,lonRadius)<.35 || (orient && ground < .14))) {
            var streetNames=0
            var towns=0
            for (item in detail?.names().orEmpty()) {
                if (names.size>=maxNames-2 || (towns>=2 && streetNames>=2)) break
                val town=item.layer=="place"
                if ((town && towns>=2) || (!town && streetNames>=2)) continue
                if (abs(item.point.latitude-center.latitude)>latRadius ||
                    abs(Math.IEEEremainder(item.point.longitude-center.longitude,360.0))>lonRadius ||
                    !visible(item.point)) continue
                val kind=when(item.layer) {
                    "place" -> Kind.TOWN
                    "water_name" -> Kind.WATER
                    "mountain_peak" -> Kind.PEAK
                    "poi" -> Kind.FLOATING
                    else -> Kind.STREET
                }
                if(place(item.text,kind,point[0],point[1],item.point)) {
                    if (town) towns++ else streetNames++
                }
            }
        }
        // Respect major cities first. Fill sparse projected views from a separate
        // high-resolution window, never let distant high-ranked towns evict every local one.
        fun towns(nearby: List<Localities.Place>) {
            visitTowns(nearby, retained) { place ->
                if (names.size>=maxNames) return
                if (place.text in names || place.text in aliases || !visible(place.point)) return@visitTowns
                val x=point[0];val y=point[1]
                if (x<6*u || x>w-6*u || y<(top-8)*u || y>h-(bottom-8)*u) return@visitTowns
                if (occupied.any { it.contains(x,y) } && !(orient && vehicle?.contains(x,y)==true) && pins.none {
                        it.intersects(x-12*u,y-12*u,x+12*u,y+12*u) }) return@visitTowns
                val kind=if (place.peak) Kind.PEAK else if (place.rank>=165) Kind.CAPITAL else Kind.TOWN
                place(place.text,kind,x,y,place.point)
            }
        }
        towns(window.around(center,latRadius,lonRadius))
        // A retained name can cross the old sparse-view threshold. Fill the remaining
        // slots even then, so the local layer never switches on and off as a group.
        if (orient && names.size < maxNames && max(latRadius,lonRadius)>=.6) {
            val dy = (ground * 1.25).coerceIn(.08, .56)
            val dx = min(.58, dy / cos(Math.toRadians(center.latitude)).coerceAtLeast(.04))
            towns(localWindow.around(center,dy,dx))
        }
        // Reserve the full greedy set first. Reusing an offset can never evict a later name.
        for (item in batch) {
            val rect=item.rect
            val old=previous.firstOrNull { it.text==item.text && it.bitmap===item.bitmap }
            if (old!=null && abs(old.x-item.x)<36*u && abs(old.y-item.y)<36*u) {
                val l=old.rect.left+(item.x-old.x)
                val t=old.rect.top+(item.y-old.y)
                val r=l+rect.width(); val b=t+rect.height()
                self=rect
                if ((abs(l-rect.left)>.02f || abs(t-rect.top)>.02f) &&
                    pins.none { it.intersects(l,t,r,b) } && free(l+4*u,t+3*u,r-4*u,b-3*u)) rect.set(boxes)
                self=null
            }
            boxes.set(rect); boxes.inset(4*u,3*u)
            opacity = if (contiguous && item.born.isFinite()) {
                val age = ((clock-item.born)/.18).coerceIn(0.0,1.0).toFloat()
                val margin = min(min(boxes.left,w-boxes.right)-6*u,min(boxes.top-top*u,h-bottom*u-boxes.bottom))
                val edge = (margin / (9*u)).coerceIn(0f,1f)
                .32f + .68f * min(age*age*(3-2*age), .55f+.45f*edge)
            } else 1f
            draw(item.bitmap,boxes)
        }
        val tmp=previous; previous=batch; batch=tmp; batch.clear()
    }
}
