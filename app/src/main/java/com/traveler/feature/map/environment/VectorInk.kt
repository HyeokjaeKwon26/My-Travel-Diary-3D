package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.feature.map.JourneyTheme
import kotlin.math.*

/** Bounded Mapbox vector tile reader. No text, addresses, tracking IDs or external styles. */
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
                        val key: Int, val values: List<String>)
    private val order = listOf("landcover","landuse","park","water","waterway","building","transportation")

    private fun layer(r: Reader): Layer? {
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
                    values.add(if (value.p < value.end && value.number() == 10) value.text() else "")
                }
                40 -> extent = r.number()
                else -> r.skip(tag)
            }
        }
        if (name !in order || extent !in 256..65536) return null
        return Layer(name,extent,features,keys.indexOf("class"),values)
    }

    fun draw(bytes: ByteArray, theme: JourneyTheme): Bitmap {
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
        val pixel = theme == JourneyTheme.PIXEL
        val pen = Paint().apply {
            isAntiAlias = !pixel
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val bitmap = Bitmap.createBitmap(384,384,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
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
        var budget = 420000
        for (layer in layers.sortedBy { order.indexOf(it.name) }) {
            val scale = 384f / layer.size
            for (feature in layer.features) {
                var kind = ""
                var type = 0
                var geom: Reader? = null
                while (feature.p < feature.end) {
                    when (val tag = feature.number()) {
                        18 -> {
                            val tags = feature.sub()
                            while (tags.p < tags.end) {
                                val key = tags.number()
                                val value = tags.number()
                                if (key == layer.key) kind = layer.values.getOrNull(value).orEmpty()
                            }
                        }
                        24 -> type = feature.number()
                        34 -> geom = feature.sub()
                        else -> feature.skip(tag)
                    }
                }
                val stream = geom ?: continue
                if (type != 2 && type != 3) continue
                if (layer.name == "transportation" && kind in listOf("ferry","aerialway","path","track")) continue
                path.rewind()
                path.fillType = Path.FillType.EVEN_ODD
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
                            val px = if (pixel) round(x*scale/2)*2 else x*scale
                            val py = if (pixel) round(y*scale/2)*2 else y*scale
                            if (word and 7 == 1) path.moveTo(px,py) else path.lineTo(px,py)
                        }
                        7 -> { check(count == 1); path.close() }
                        else -> error("geometry command")
                    }
                }
                when (layer.name) {
                    "water" -> fill(theme.water,245)
                    "waterway" -> line(theme.water,if (kind == "river") 2.7f else 1.1f,220)
                    "building" -> {
                        if (theme == JourneyTheme.MINI || theme == JourneyTheme.REALM) {
                            canvas.save(); canvas.translate(1f,1.5f); fill(ink,130); canvas.restore()
                        }
                        fill(roof,185)
                        line(ink,.65f,155)
                    }
                    "transportation" -> {
                        val major = kind == "motorway" || kind == "trunk" || kind == "primary"
                        val w = if (major) 3.2f else if (kind == "secondary" || kind == "tertiary") 2f else 1.1f
                        line(ink,w+1.25f,if (major) 196 else 112)
                        line(if (kind == "rail") ink else mix(paper,Color.WHITE,160),w,230)
                    }
                    else -> if (type == 3) when (kind) {
                        "wood","forest","grass","park","meadow","scrub" -> fill(green,136)
                        "residential","industrial","commercial","railway" -> fill(mix(paper,ink,52),165)
                        "sand","farmland","agriculture" -> fill(mix(paper,0xffc3a264.toInt(),155),130)
                        "ice","glacier","snow" -> fill(Color.WHITE,174)
                        else -> if (layer.name == "park") fill(green,75)
                    }
                }
            }
        }
        return bitmap
    }
}
