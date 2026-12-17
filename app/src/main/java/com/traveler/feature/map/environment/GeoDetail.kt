package com.traveler.feature.map.environment

import android.graphics.*
import android.util.LruCache
import com.traveler.BuildConfig
import com.traveler.feature.map.JourneyTheme
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import kotlin.math.*

/** Separate, optional geometry layer. Only the foreground viewport can initiate a request.
 * Export reads an immutable local snapshot. Local disk work never waits for a network transfer. */
internal class GeoDetail(private val directory: File, private val live: Boolean, private val theme: JourneyTheme,
                         scope: CoroutineScope, private val changed: () -> Unit) {
    data class Key(val z: Int, val x: Int, val y: Int) {
        fun parent() = Key(z-1,x shr 1,y shr 1)
        val name get() = "$z-$x-$y.mvt"
    }
    private class Ink(val image: Bitmap, val arrived: Long = android.os.SystemClock.uptimeMillis())
    private val cache = LruCache<Key,Ink>(48)
    @Volatile private var upcoming=emptyList<Key>()
    private val disk = Channel<Unit>(Channel.CONFLATED)
    private val remote = Channel<Unit>(Channel.CONFLATED)
    private val frozen = if (live) null else directory.list()?.filter { it.endsWith(".mvt") }?.toSet().orEmpty()
    @Volatile private var visible = emptyList<Key>()
    @Volatile private var enabled = false
    @Volatile var revision = 0L
        private set
    private val filter = Paint(if (theme == JourneyTheme.PIXEL) 0 else Paint.FILTER_BITMAP_FLAG)
    private var template: String? = null

    init {
        if (live) {
            scope.launch {
                for (signal in disk) {
                    val keys = visible
                    var dirty = false
                    for (key in (keys+upcoming).distinct()) {
                        if (keys !== visible || !isActive) break
                        var k = key
                        var found=false
                        while (k.z >= max(6,key.z-4)) {
                            if (cache.get(k)!=null) found=true
                            else if (read(k)) { found=true;dirty=true }
                            k=k.parent()
                        }
                        if (!found && key.z<14) for (dx in 0..1) for (dy in 0..1) {
                            val child=Key(key.z+1,key.x*2+dx,key.y*2+dy)
                            if (cache.get(child)==null && read(child)) dirty=true
                        }
                    }
                    if (dirty) publish()
                }
            }
            scope.launch {
                var retry = 0L
                for (signal in remote) {
                    val keys = visible
                    for (key in keys) {
                        if (!enabled || !isActive || System.currentTimeMillis() < retry) break
                        if (key !in visible) continue
                        val file = File(directory,key.name)
                        if (file.isFile && System.currentTimeMillis()-file.lastModified() < 7L*86400000) continue
                        try {
                            val base = template ?: directoryUrl().also { template=it }
                            if (!enabled || key !in visible) continue
                            val data = get(base.replace("{z}",key.z.toString()).replace("{x}",key.x.toString())
                                .replace("{y}",key.y.toString()), LIMIT)
                            if (!enabled || !isActive || data.isEmpty()) continue
                            val ink = VectorInk.draw(data,theme)
                            val tmp = File.createTempFile("geo", ".tmp",directory)
                            try {
                                tmp.writeBytes(data)
                                java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                            } finally { tmp.delete() }
                            cache.put(key,Ink(ink))
                            publish()
                            trim()
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) {
                            template=null
                            retry=System.currentTimeMillis()+120000
                        }
                    }
                }
            }
        }
    }

    @Synchronized private fun publish() { revision++; changed() }

    private fun directoryUrl(): String {
        val root = "https://tiles.openfreemap.org/planet"
        val template = JSONObject(String(get(root,262144),Charsets.UTF_8)).getJSONArray("tiles").getString(0)
        val suffix = "/{z}/{x}/{y}.pbf"
        require(template.startsWith("$root/") && template.endsWith(suffix))
        val revision = template.removePrefix("$root/").removeSuffix(suffix)
        require(revision.matches(Regex("[A-Za-z0-9_-]{1,96}")))
        return template
    }

    private fun get(url: String, max: Int): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            check(enabled)
            connection.instanceFollowRedirects=false
            connection.setRequestProperty("User-Agent","MyTravelDiary/${BuildConfig.VERSION_NAME} (+https://github.com/HyeokjaeKwon26/My-Travel-Diary)")
            connection.connectTimeout=4500
            connection.readTimeout=6500
            if (connection.responseCode == 204) return ByteArray(0)
            check(connection.responseCode == 200)
            val source = connection.inputStream.buffered()
            source.mark(2)
            val compressed = source.read()==31 && source.read()==139
            source.reset()
            return (if (compressed) GZIPInputStream(source) else source).use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(enabled && output.size()+n <= max)
                    output.write(buffer,0,n)
                }
                output.toByteArray()
            }
        } finally {connection.disconnect() }
    }

    private fun read(key: Key): Boolean {
        if (frozen != null && key.name !in frozen) return false
        val file = File(directory,key.name)
        if (file.length() !in 1L..LIMIT.toLong()) return false
        return try {
            cache.put(key,Ink(VectorInk.draw(file.readBytes(),theme)))
            true
        } catch (_: Exception) { false }
    }

    private fun trim() {
        val files = directory.listFiles().orEmpty().filter { it.extension=="mvt" }.sortedBy { it.lastModified() }
        var size=files.sumOf { it.length() }
        for (file in files) {
            if (size <= 64L*1024*1024) break
            size -= file.length()
            file.delete()
        }
    }

    fun allow(active: Boolean) {
        if (!live || active==enabled) return
        enabled=active
        if (active) remote.trySend(Unit)
    }

    // Warming never feeds the HTTP channel.
    fun warm(keys:List<Key>) {
        if (!live || keys==upcoming) return
        upcoming=keys
        disk.trySend(Unit)
    }

    fun viewport(keys: List<Key>) {
        if (!live || keys==visible) return
        visible=keys
        disk.trySend(Unit)
        if (enabled) remote.trySend(Unit)
    }

    /** Draw the best available ancestor once per patch. Pin the whole export to its snapshot. */
    fun draw(c: Canvas, left: Double, top: Double, span: Double, height: Double,
             invalidate: (() -> Unit)? = null): Boolean {
        if ((live && cache.size()==0) || frozen?.isEmpty()==true || span<=0 || height<=0) return false
        val detail=DetailZoom.at(max(span,height),max(c.width,c.height))
        val zoom=detail.level
        if(detail.strength<=0f) return false
        val n=1 shl zoom
        val w=c.width / (span*n)
        val h=c.height / (height*n)
        val now = android.os.SystemClock.uptimeMillis()
        var painted = false
        var fading = false
        fun lookup(key: Key): Ink? {
            cache.get(key)?.let { return it }
            if (live || !read(key)) return null
            return cache.get(key)
        }
        for (j in max(0,floor(top*n).toInt()) until min(n,ceil((top+height)*n).toInt())) {
            for (i in floor(left*n).toInt() until ceil((left+span)*n).toInt()) {
                val key = Key(zoom,Math.floorMod(i,n),j)
                val x=(i-left*n)*w
                val y=(j-top*n)*h
                val target = RectF(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat())
                val exact = lookup(key)
                // 3D dissolves the entire atlas. Live Canvas can also fade individual arrivals.
                val arrival = if (exact==null) 0f else if (invalidate==null || !live) 1f
                    else DetailZoom.smooth((now-exact.arrived)/380.0)
                var mix=arrival
                if (arrival < 1f || detail.mix<1f) {
                    fading = fading || exact!=null && arrival<1f
                    filter.alpha=(255*detail.strength*(1f-arrival)).roundToInt()
                    var ancestor = key.parent()
                    var found = false
                    while (ancestor.z >= max(6,zoom-4)) {
                        val ink = lookup(ancestor)?.image
                        if (ink != null) {
                            // Never fade to a missing parent. Carry the closest available
                            // ancestor across consecutive missing levels.
                            mix=arrival*detail.mix
                            filter.alpha=(255*detail.strength*(1f-mix*mix)).roundToInt()
                            val step=ink.width shr (zoom-ancestor.z)
                            val sx=(key.x*step)%ink.width
                            val sy=(key.y*step)%ink.height
                            c.drawBitmap(ink,Rect(sx,sy,sx+step,sy+step),target,filter)
                            painted=true
                            found=true
                            break
                        }
                        ancestor=ancestor.parent()
                    }
                    if (!found && zoom<14 && arrival<1f) {
                        for (dx in 0..1) for (dy in 0..1) {
                            val child=lookup(Key(zoom+1,key.x*2+dx,key.y*2+dy))?.image ?: continue
                            val ax=x+dx*w/2
                            val ay=y+dy*h/2
                            c.drawBitmap(child,null,RectF(ax.toFloat(),ay.toFloat(),
                                (ax+w/2).toFloat(),(ay+h/2).toFloat()),filter)
                            painted=true
                        }
                    }
                }
                if (exact != null) {
                    filter.alpha=(255*mix*detail.strength).roundToInt()
                    c.drawBitmap(exact.image,null,target,filter)
                    painted=true
                }
            }
        }
        if (fading) invalidate?.invoke()
        return painted
    }

    companion object {
        const val LIMIT = 3_145_728
    }
}
