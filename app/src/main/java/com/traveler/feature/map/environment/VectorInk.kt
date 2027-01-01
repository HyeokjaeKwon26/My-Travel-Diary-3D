package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.feature.map.JourneyTheme
import kotlin.math.*

/** The cartographic hierarchy is independent of feature order in the downloaded tile. */
internal object DaylightInk {
    // An inland water feature covers only its polygon. Clearing its whole tile
    // hides the terrain beneath one tile but not the neighbouring tiles.
    fun coastal(kind: String) = kind == "ocean" || kind == "sea"

    // Widths are in 384 px tile coordinates. Layered strokes stay below the journey ribbon.
    enum class Road(val core: Float, val casing: Float, val color: Int, val rim: Int) {
        TRAIL(.74f,0f,0xffb4aa90.toInt(),0),
        ACCESS(.95f,.55f,0xfffaf8ef.toInt(),0xffcecac0.toInt()),
        LOCAL(1.42f,.78f,0xfffffdf6.toInt(),0xffc8c4b7.toInt()),
        RAIL(.92f,.76f,0xffa39e94.toInt(),0xffefebe3.toInt()),
        TERTIARY(1.86f,1.02f,0xfffff9e5.toInt(),0xffc9bea3.toInt()),
        SECONDARY(2.14f,1.34f,0xfff5dfad.toInt(),0xfffffcf0.toInt()),
        PRIMARY(2.58f,1.56f,0xffefcf92.toInt(),0xfffffbec.toInt()),
        TRUNK(2.94f,1.66f,0xffedc786.toInt(),0xfffffbec.toInt()),
        MOTORWAY(3.34f,1.84f,0xffe9bc79.toInt(),0xfffffae9.toInt())
    }
    fun road(kind: String): Road? = when (kind) {
        "motorway" -> Road.MOTORWAY
        "trunk" -> Road.TRUNK
        "primary" -> Road.PRIMARY
        "secondary" -> Road.SECONDARY
        "tertiary" -> Road.TERTIARY
        "rail","transit" -> Road.RAIL
        "minor","residential","unclassified","living_street" -> Road.LOCAL
        "service","busway","raceway" -> Road.ACCESS
        "track","path","pedestrian" -> Road.TRAIL
        else -> null
    }

    // OpenMapTiles brunnel. Tunnels are muted, bridges sit over ground features.
    fun level(value: String): Int = when (value) { "tunnel" -> 0; "bridge" -> 2; else -> 1 }

    fun cover(layer: String, kind: String): Int {
        if (layer == "park") return 0xffa4c99b.toInt()
        return when (kind) {
            "wood","forest" -> 0xffa6c69d.toInt()
            "grass","grassland","meadow","recreation_ground","golf_course","pitch" -> 0xffcce0b6.toInt()
            "park","garden","village_green","allotments" -> 0xffb7d5a8.toInt()
            "scrub","heath","fell" -> 0xffbdd0a4.toInt()
            "wetland","marsh" -> 0xffadd0be.toInt()
            "farmland","agriculture","farmyard" -> 0xffe7e2bf.toInt()
            "orchard","vineyard" -> 0xffced8ac.toInt()
            "sand","beach","dune" -> 0xffefdeb5.toInt()
            "rock","bare_rock","scree","quarry" -> 0xffd4cfc2.toInt()
            "ice","glacier","snow" -> 0xfff3f7f6.toInt()
            "residential","neighbourhood" -> 0xffe1ded4.toInt()
            "industrial","railway","port" -> 0xffd6d1c8.toInt()
            "commercial","retail","construction" -> 0xffded6ca.toInt()
            "school","university","hospital" -> 0xffe8dace.toInt()
            "cemetery" -> 0xffc7d8bc.toInt()
            else -> 0
        }
    }
}

/** Decode public geometry and a bounded set of geographic names. No house numbers,
 * business listings, raw OSM IDs or remote styles are retained. */
internal object VectorInk {
    private class Reader(val data: ByteArray, var p: Int = 0, val end: Int = data.size) {
        fun number(): Int {
            var v = 0
            for (k in 0..28 step 7) {
                check(p < end)
                val b = data[p++].toInt()
                v = v or ((b and 127) shl k)
                if (b >= 0) return v
            }
            error("varint")
        }
        fun delta(): Int {
            val n = number()
            return (n ushr 1) xor -(n and 1)
        }
        fun sub(): Reader {
            val n = number()
            require(n in 0..(end-p))
            val child = Reader(data,p,p+n)
            p += n
            return child
        }
        fun text(): String {
            val r = sub()
            return if (r.end-r.p <= 128) String(data,r.p,r.end-r.p,Charsets.UTF_8) else ""
        }
        fun skip(tag: Int) {
            when (tag and 7) {
                0 -> { var count = 0; do { check(++count <= 10 && p < end) } while (data[p++] < 0) }
                1 -> p += 8
                2 -> sub()
                5 -> p += 4
                else -> error("invalid wire type")
            }
            require(p <= end)
        }
    }

    private class Layer(val name: String, val size: Int, val features: List<Reader>,
                        val key: Int, val values: List<String>, val keys:List<String>)
    private val sights=setOf("park","attraction","viewpoint","museum","monument","castle","stadium","airport","zoo","dam","national_park")
    private val order = listOf("landcover","landuse","park","water","waterway","building","transportation","water_name","transportation_name","place","poi","mountain_peak")

    private fun layer(r: Reader, numbers:Boolean=false): Layer? {
        var name = ""
        var extent = 4096
        val features = ArrayList<Reader>()
        val keys = ArrayList<String>()
        val values = ArrayList<String>()
        while (r.p < r.end) {
            when (val tag = r.number()) {
                10 -> { name = r.text(); if (name !in order) return null }
                18 -> { check(features.size < 40000); features.add(r.sub()) }
                26 -> { check(keys.size < 2048); keys.add(r.text()) }
                34 -> {
                    val value = r.sub()
                    check(values.size < 65536)
                    val code=if(value.p<value.end)value.number() else 0
                    values.add(when {
                        code==10 -> value.text()
                        numbers && code==48 && value.end-value.p<=4 -> value.delta().toString()
                        numbers && code in setOf(32,40,56) -> {
                            // Only small numeric road tags matter. Skip unrelated 64-bit IDs.
                            if(value.end-value.p<=4)value.number().toString()
                            else if(value.end-value.p==10 && value.data[value.p].toInt()==-1)"-1" else ""
                        }
                        else -> ""
                    })
                }
                40 -> extent = r.number()
                else -> r.skip(tag)
            }
        }
        if (name !in order || extent !in 256..65536) return null
        return Layer(name,extent,features,keys.indexOf("class"),values,keys)
    }

    /** Route hints use the exact transportation geometry that feeds the renderer.
     * Decode no labels, roofs or bitmaps. Never link adjacent MoveTo contours. */
    fun lines(data:ByteArray, emit:(String,Double,Double,Double,Double)->Unit) =
        network(data) { kind,x,y,u,v,_,_ -> emit(kind,x,y,u,v) }

    fun network(data:ByteArray, emit:(String,Double,Double,Double,Double,String,Int)->Unit) {
        require(data.size in 1..GeoDetail.LIMIT)
        val r=Reader(data)
        var budget=420000
        var layerCount=0
        while (r.p<r.end) {
            val tag=r.number()
            if (tag!=26) { r.skip(tag);continue }
            check(++layerCount<=32)
            val layer=layer(r.sub(),true) ?: continue
            if(layer.name!="transportation" || layer.key<0)continue
            val extent=layer.size.toDouble()
            val height=layer.keys.indexOf("layer")
            val subtype=layer.keys.indexOf("subclass")
            val structure=layer.keys.indexOf("brunnel")
            val way=layer.keys.indexOf("oneway")
            for (feature in layer.features) {
                var kind=""
                var level=""
                var brunnel=""
                var detail=""
                var direction=0
                var type=0
                var geometry:Reader?=null
                while(feature.p<feature.end) {
                    when(val field=feature.number()) {
                        18 -> {
                            val tags=feature.sub()
                            while(tags.p<tags.end) {
                                val k=tags.number()
                                val v=tags.number()
                                val text=layer.values.getOrNull(v).orEmpty()
                                when(k) {
                                    layer.key -> kind=text
                                    subtype -> detail=text
                                    height -> level=if(text=="0")"" else text
                                    structure -> brunnel=text
                                    way -> direction=when(text) {
                                        "1","yes","true" -> 1
                                        "-1","reverse" -> -1
                                        else -> 0
                                    }
                                }
                            }
                        }
                        24 -> type=feature.number()
                        34 -> geometry=feature.sub()
                        else -> feature.skip(field)
                    }
                }
                if(type!=2 || kind.isEmpty())continue
                if(kind=="path" && detail=="cycleway")kind=detail
                if((kind=="transit" || kind=="rail") && (detail=="subway" || detail=="light_rail"))kind=detail
                val stream=geometry ?: continue
                var x=0;var y=0
                var moved=false
                while(stream.p<stream.end) {
                    val word=stream.number()
                    val op=word and 7
                    val count=word ushr 3
                    require(count in 1..budget && (op==1 || (op==2 && moved)))
                    budget-=count
                    repeat(count) {
                        val u=x+stream.delta()
                        val v=y+stream.delta()
                        require(u in -layer.size..2*layer.size && v in -layer.size..2*layer.size)
                        if(op==2)emit(kind,x/extent,y/extent,u/extent,v/extent,brunnel+level,direction)
                        x=u;y=v;moved=true
                    }
                }
            }
        }
    }
    data class Anchor(val x:Float,val y:Float,val text:String,val kind:String)
    fun draw(bytes: ByteArray, theme: JourneyTheme, anchors:MutableList<Anchor>?=null): Bitmap {
        require(bytes.size in 1..3_145_728)
        val r = Reader(bytes)
        val layers = ArrayList<Layer>()
        while (r.p < r.end) {
            val tag = r.number()
            if (tag == 26) {
                check(layers.size < 32)
                layer(r.sub())?.let { layers.add(it) }
            } else r.skip(tag)
        }
        val pen = Paint().apply {
            isAntiAlias = true
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val bitmap = Bitmap.createBitmap(384,384,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // A coastline is a complete land/sea mask, not translucent paint over a
        // different shoreline. Keep transparent interiors on non-coastal line tiles.
        val hybrid = theme == JourneyTheme.HYBRID
        if (!hybrid && layers.any { it.name=="water" && it.features.isNotEmpty() &&
                it.values.any(DaylightInk::coastal) })
            canvas.drawColor(theme.land)
        val path = Path()
        val ink = theme.ink
        val paper = theme.land
        val green = mix(paper, 0xff327b52.toInt(), if (theme == JourneyTheme.SCROLL) 119 else 190)
        val roof = when (theme) {
            JourneyTheme.SCROLL -> 0xff694738.toInt()
            JourneyTheme.MINI -> 0xffb75735.toInt()
            JourneyTheme.PIXEL -> 0xff854455.toInt()
            JourneyTheme.ATLAS -> 0xff877a64.toInt()
            else -> 0xff91583b.toInt()
        }
        fun fill(color: Int, alpha: Int) {
            pen.style = Paint.Style.FILL
            pen.color = color
            pen.alpha = alpha
            canvas.drawPath(path,pen)
        }
        fun line(color: Int, w: Float, alpha: Int) {
            pen.style = Paint.Style.STROKE
            pen.color = color
            pen.strokeWidth = w
            pen.alpha = alpha
            canvas.drawPath(path,pen)
        }
        val daylight = !theme.styled
        val ladders = DaylightInk.Road.entries
        // At most one path per road class and level. Appending contours avoids a
        // second decode and thousands of individual Canvas calls per urban tile.
        val roads = arrayOfNulls<Path>(ladders.size*3)
        fun drawRoads() {
            fun stroke(geometry: Path, color: Int, width: Float, alpha: Int) {
                pen.style = Paint.Style.STROKE
                pen.color = color
                pen.alpha = alpha
                pen.strokeWidth = width
                canvas.drawPath(geometry,pen)
            }
            for (level in 0..2) {
                // Shared intersections must have continuous interiors. Complete the
                // casings at this elevation before drawing minor through major cores.
                for (road in ladders) {
                    val geometry = roads[level*ladders.size+road.ordinal] ?: continue
                    if (level==2) stroke(geometry,0xff716a5a.toInt(),road.core+road.casing+1.12f,112)
                    if (road.casing>0) stroke(geometry,if(daylight) road.rim else ink,road.core+road.casing,
                        if (level==0) 77 else if (road.ordinal<DaylightInk.Road.TERTIARY.ordinal) 148 else 240)
                }
                for (road in ladders) {
                    val geometry = roads[level*ladders.size+road.ordinal] ?: continue
                    val surface=when {
                        daylight -> road.color
                        road==DaylightInk.Road.RAIL -> ink
                        theme==JourneyTheme.REALM -> 0xfff2cd69.toInt()
                        theme==JourneyTheme.SCROLL -> mix(paper,ink,64)
                        else -> mix(paper,Color.WHITE,160)
                    }
                    stroke(geometry,surface,road.core,when {
                        level==0 -> 128
                        road==DaylightInk.Road.TRAIL -> 160
                        else -> 255
                    })
                }
            }
        }
        val footprint = RectF()
        var budget = 420000
        // Mapped tree stands and grass patches remain visible inside urban districts.
        val sorted = layers.sortedBy {
            when {
                daylight && it.name=="landuse" -> 0
                daylight && it.name=="landcover" -> 1
                else -> order.indexOf(it.name)
            }
        }
        for (layer in sorted) {
            val textLayer=layer.name=="place" || layer.name=="mountain_peak" || layer.name=="poi" || layer.name.endsWith("_name")
            if (textLayer && anchors==null) continue
            val refKey=layer.keys.indexOf("ref")
            val localKey=layer.keys.indexOf("name")
            val koreanKey=layer.keys.indexOf("name:ko")
            val brunnelKey=if (layer.name=="transportation") layer.keys.indexOf("brunnel") else -1
            val scale = 384f / layer.size
            for (feature in layer.features) {
                var kind = ""
                var brunnel=""
                var ref=""
                var local=""
                var korean=""
                var type = 0
                var geom: Reader? = null
                while (feature.p < feature.end) {
                    when (val tag = feature.number()) {
                        18 -> {
                            val tags = feature.sub()
                            while (tags.p < tags.end) {
                                val key = tags.number()
                                val value = tags.number()
                                val word=layer.values.getOrNull(value).orEmpty()
                                if (key == layer.key) kind=word
                                if (key == refKey) ref=word
                                if (key == localKey) local=word
                                if (key == brunnelKey) brunnel=word
                                if (key == koreanKey) korean=word
                            }
                        }
                        24 -> type = feature.number()
                        34 -> geom = feature.sub()
                        else -> feature.skip(tag)
                    }
                }
                val stream = geom ?: continue
                if (textLayer) {
                    val output=anchors ?: continue
                    if (output.size>=64 || type !in 1..2) continue
                    if (layer.name=="transportation_name" &&
                        kind !in listOf("motorway","primary","trunk","secondary","tertiary")) continue
                    if(layer.name=="poi" && kind !in sights) continue
                    if(layer.name=="transportation_name" && ref.isNotBlank() && ref.length<=14) {
                        local=if(local.isBlank() || local==ref) ref else "$ref · $local"
                    }
                    val title=when {
                        korean.isBlank() -> local
                        local.isBlank() || local==korean || (local.length+korean.length)>22 -> korean
                        else -> "$korean · $local"
                    }
                    if (title.isBlank() || title.length>48 || title.any { it.isISOControl() || it in '\u202a'..'\u202e' }) continue
                    // Anchor on a real feature vertex, in this tile only.
                    var x=0;var y=0;var best=Double.POSITIVE_INFINITY
                    var point:Anchor?=null
                    while (stream.p<stream.end) {
                        val cmd=stream.number()
                        val count=cmd ushr 3
                        check(count in 1..budget)
                        budget-=count
                        if (cmd and 7 == 7) continue
                        check(cmd and 7 in 1..2)
                        repeat(count) {
                            x+=stream.delta();y+=stream.delta()
                            if (x in 0 until layer.size && y in 0 until layer.size) {
                                val dx=x.toDouble()/layer.size-.5;val dy=y.toDouble()/layer.size-.5
                                val dist=dx*dx+dy*dy
                                if (dist<best) {
                                    best=dist
                                    point=Anchor(x.toFloat()/layer.size,y.toFloat()/layer.size,title,layer.name)
                                }
                            }
                        }
                    }
                    point?.let { output.add(it) }
                    continue
                }
                if (type != 2 && type != 3) continue
                val route = if (layer.name != "transportation") null else {
                    val road = DaylightInk.road(kind) ?: continue
                    if (type==2) {
                        val slot = DaylightInk.level(brunnel)*ladders.size+road.ordinal
                        roads[slot] ?: Path().also { roads[slot] = it }
                    } else null
                }
                val shape = route ?: path
                if (route == null) {
                    path.rewind()
                    path.fillType = Path.FillType.EVEN_ODD
                }
                var x = 0
                var y = 0
                while (stream.p < stream.end) {
                    val word = stream.number()
                    val count = word ushr 3
                    check(count in 1..budget)
                    budget -= count
                    when (word and 7) {
                        1,2 -> repeat(count) {
                            x += stream.delta()
                            y += stream.delta()
                            require(x in -layer.size..2*layer.size && y in -layer.size..2*layer.size)
                            val px = x*scale
                            val py = y*scale
                            if (word and 7 == 1) shape.moveTo(px,py) else shape.lineTo(px,py)
                        }
                        7 -> { check(count == 1); shape.close() }
                        else -> error("geometry command")
                    }
                }
                if (route != null) continue
                if (daylight) {
                    when (layer.name) {
                        "water" -> if (type==3) fill(theme.water,if (hybrid) 45 else 255)
                        "waterway" -> if (type==3) fill(theme.water,if (hybrid) 45 else 255) else {
                            val width = when (kind) {
                                "river" -> 2.55f
                                "canal" -> 1.7f
                                "stream" -> 1.05f
                                else -> .78f
                            }
                            line(theme.water,width,241)
                        }
                        "building" -> if (type==3) {
                            // The roof and its shadow share the supplied polygon and all its
                            // courtyards. Never stroke an artificial edge introduced by clipping.
                            path.computeBounds(footprint,false)
                            val clipped = footprint.left==0f || footprint.top==0f ||
                                footprint.right==384f || footprint.bottom==384f
                            val readable = !clipped && min(footprint.width(),footprint.height())>=2.4f
                            if (readable) {
                                canvas.save()
                                canvas.translate(.66f,1.04f)
                                fill(0xff665c50.toInt(),65)
                                canvas.restore()
                            }
                            fill(when (kind) {
                                "industrial","warehouse" -> 0xffc7c3bb.toInt()
                                "commercial","retail" -> 0xffd5c2ae.toInt()
                                else -> 0xffd5cabe.toInt()
                            },255)
                            if (readable) line(0xff908679.toInt(),.62f,150)
                        }
                        "transportation" -> if (type==3) fill(0xfff4f0e4.toInt(),if (hybrid) 46 else 227)
                        else -> if (type==3) {
                            val color = DaylightInk.cover(layer.name,kind)
                            if (color!=0) fill(color,when {
                                hybrid -> if (layer.name=="park") 18 else 32
                                layer.name=="park" -> 78
                                else -> 255
                            })
                        }
                    }
                    continue
                }
                when (layer.name) {
                    "water" -> fill(theme.water,255)
                    "waterway" -> line(theme.water,if (kind == "river") 2.7f else 1.1f,220)
                    "building" -> {
                        if (theme == JourneyTheme.MINI || theme == JourneyTheme.REALM) {
                            canvas.save(); canvas.translate(1f,1.5f); fill(ink,130); canvas.restore()
                        }
                        fill(roof,185)
                        line(ink,.65f,155)
                    }
                    "transportation" -> if(type==3) fill(paper,220)
                    else -> if (type == 3) when (kind) {
                        "wood","forest","grass","park","meadow","scrub" -> fill(green,84)
                        "residential","industrial","commercial","railway" -> fill(mix(paper,ink,52),165)
                        "sand","farmland","agriculture" -> fill(mix(paper,0xffc3a264.toInt(),155),130)
                        "ice","glacier","snow" -> fill(Color.WHITE,174)
                        else -> if (layer.name == "park") fill(green,44)
                    }
                }
            }
        }
        drawRoads()
        return bitmap
    }
}
