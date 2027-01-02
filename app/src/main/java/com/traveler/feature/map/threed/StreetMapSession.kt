package com.traveler.feature.map.threed

import android.content.Context
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.GeoDetail
import android.graphics.*
import com.traveler.BuildConfig
import kotlinx.coroutines.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.*

/** Visible-screen requests only. Exports have no network worker and only read cache.
 * Bounded PNGs, one request at a time, validators, server TTL and backoff protect the
 * public tile service. No offline pack, route prefetch or background download. */
class StreetMapSession(context:Context,private val network:Boolean=false,
                       cacheDirectory:File=File(context.cacheDir,"street_maps_v1"),
                       private val connectionFactory:(StreetTile)->HttpURLConnection={ tile ->
                           URL("https://tile.openstreetmap.org/${tile.z}/${tile.x}/${tile.y}.png").openConnection() as HttpURLConnection
                       }, theme: JourneyTheme = JourneyTheme.ORIGINAL, internal val vectorOnly:Boolean=false, private val changed:()->Unit={}) {
    private val directory=cacheDirectory.apply { mkdirs() }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val lock=Any()
    private val bitmaps=LinkedHashMap<StreetTile,Bitmap>(32,.75f,true)
    private val checked=object:LinkedHashMap<StreetTile,Long>(64,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<StreetTile,Long>?)=size>4096
    }
    private val revision=AtomicLong(0)
    @Volatile private var wanted:StreetTilePlan?=null
    @Volatile private var active=network
    @Volatile private var closed=false
    @Volatile private var requestedTile:StreetTile?=null
    @Volatile private var cancelling:HttpURLConnection?=null
    @Volatile private var connection:HttpURLConnection?=null
    @Volatile var status="Reference map · loading street detail";private set
    @Volatile var detailCount=0;private set
    val version get()=revision.get()
    internal val geo = if ((vectorOnly || theme.styled) && theme.streets) GeoDetail(directory,network,theme,scope,
        if (directory==File(context.cacheDir,"street_maps_v1"))
            com.traveler.feature.map.environment.RoutePack.folder(context) else null,
        com.traveler.feature.map.environment.RasterShelf(com.traveler.feature.map.environment.RasterShelf.folder(context)),
        com.traveler.feature.map.environment.StreetLibrary(context.assets), OfflineMapDrape.screenFraction) {
        if (!closed) { revision.incrementAndGet(); changed() }
    } else null
    private val permissions = if (geo != null && network) context.getSharedPreferences("vector_detail",0) else null
    private val consent = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> updatePermission() }
    private fun updatePermission() { geo?.allow(!closed && active && permissions?.getBoolean("allow",false) == true) }
    init { permissions?.registerOnSharedPreferenceChangeListener(consent) }
    private val snapshot=if(network || vectorOnly)null else directory.listFiles()?.filter { it.extension=="png" }?.map { it.nameWithoutExtension }?.toSet().orEmpty()

    // A separate, conflated disk queue must never wait behind an HTTP timeout.
    // Only request() can change the network viewport. Warm-up is strictly read-only.
    private val diskQueue = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    @Volatile private var ahead: StreetTilePlan? = null
    private val arrivals = HashMap<StreetTile, Long>()
    private val missingUntil = LinkedHashMap<StreetTile, Long>()
    init { if (network && !vectorOnly) scope.launch {
        for (signal in diskQueue) {
            val visible = wanted
            val upcoming = ahead
            val keys = LinkedHashSet<StreetTile>()
            for (plan in listOfNotNull(visible, upcoming)) {
                keys.addAll(plan.tiles)
                for (tile in plan.tiles) for (depth in 1..3) if (tile.z >= depth)
                    keys.add(StreetTile(tile.z-depth, tile.x shr depth, tile.y shr depth))
            }
            var notify = false
            for (tile in keys) {
                if (closed || !isActive || visible !== wanted) break
                val now = android.os.SystemClock.uptimeMillis()
                if ((missingUntil[tile] ?: 0L)>now || synchronized(lock) { tile in bitmaps }) continue
                val file = File(directory,"${tile.key}.png")
                val image = if (file.isFile) decode(file) else null
                if (image == null) {
                    if (missingUntil.size >= 320) missingUntil.remove(missingUntil.keys.first())
                    missingUntil[tile] = now + 5000L
                    continue
                }
                val relevant = wanted?.tiles?.any { it.coveredBy(tile) } == true
                if (put(tile,image,onlyMissing=true,notify=false) && relevant) notify=true
            }
            if (notify && !closed) { revision.incrementAndGet(); changed() }
            if (!closed) updateStatus()
        }
    } }

    private fun StreetTile.coveredBy(other: StreetTile): Boolean {
        val levels = z-other.z
        return levels in 0..3 && (x shr levels) == other.x && (y shr levels) == other.y
    }

    fun prepareCached(plan: StreetTilePlan?) {
        if (!network || closed || ahead == plan) return
        if (vectorOnly) {
            ahead=plan
            geo?.warm(plan?.tiles.orEmpty().mapNotNull { t ->
                val d=(t.z-14).coerceAtLeast(0)
                if(t.z<6) null else GeoDetail.Key(t.z-d,t.x shr d,t.y shr d)
            }.distinct())
            return
        }
        ahead=plan
        if (plan!=null) diskQueue.trySend(Unit)
    }

    /** A tile arrival outside the viewport must not rebuild the entire 3D surface. */
    internal fun visibleContent(plan: StreetTilePlan): Set<StreetTile> = synchronized(lock) {
        buildSet {
            for (tile in plan.tiles) {
                var key = tile
                while (key.z>0 && key !in bitmaps) key=StreetTile(key.z-1,key.x/2,key.y/2)
                if (key in bitmaps) add(key)
                if (key != tile) for (x in 0..1) for (y in 0..1) {
                    val child=StreetTile(tile.z+1,2*tile.x+x,2*tile.y+y)
                    if (child in bitmaps) add(child)
                }
            }
        }
    }



    init { if(network && !vectorOnly) scope.launch {
        while(isActive) {
            val plan=wanted
            if(plan!=null && active) {
                for(tile in plan.tiles) {
                    if(closed || tile !in (wanted?.tiles ?: emptyList())) break
                    if((checked[tile] ?: 0)>System.currentTimeMillis() &&
                        (synchronized(lock) { tile in bitmaps } || !File(directory,"${tile.key}.png").isFile)) continue
                    // Parent detail is reused only when already cached; never download a zoom stack.
                    for (depth in 3 downTo 1) if(tile.z >= depth) {
                        val parent=StreetTile(tile.z-depth,tile.x shr depth,tile.y shr depth)
                        if(File(directory,"${parent.key}.png").isFile && synchronized(lock) { parent !in bitmaps }) load(parent,false)
                    }
                    load(tile,active)
                    delay(40)
                }
                updateStatus()
            }
            delay(350)
        }
    } }

    private fun cancelConnection() {
        val current=connection ?: return
        if(cancelling===current) return
        cancelling=current
        Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext,Runnable {
            runCatching { current.disconnect() }
        })
    }
    fun setActive(value:Boolean) {
        val enabled=network && value
        if(active==enabled) { updatePermission(); return }
        active=enabled
        updatePermission()
        if(!enabled) cancelConnection()
        diskQueue.trySend(Unit)
    }
    internal fun cached(plan: StreetTilePlan): StreetTilePlan {
        check(!network)
        val keys = snapshot ?: return StreetTilePlan(emptyList(), plan.zoom)
        if (keys.isEmpty()) return StreetTilePlan(emptyList(), plan.zoom)
        return StreetTilePlan(plan.tiles.filter { t ->
            (0..minOf(3,t.z)).any { d -> StreetTile(t.z-d,t.x shr d,t.y shr d).key in keys }
        },plan.zoom)
    }

    fun request(plan:StreetTilePlan) {
        if (closed || (network && wanted == plan)) return
        wanted=plan
        if (network && geo != null) {
            geo.viewport(plan.tiles.mapNotNull { t ->
                val d = (t.z-14).coerceAtLeast(0)
                if (t.z < 6) null else GeoDetail.Key(t.z-d,t.x shr d,t.y shr d)
            }.distinct())
        }
        if (vectorOnly) {
            status=if ((geo?.revision ?: 0L)>0L) "상세 벡터 지도" else "내장 지도"
            return
        }
        if (network) diskQueue.trySend(Unit)
        requestedTile?.let { if(it !in plan.tiles) cancelConnection() }
        if(!network) for(tile in plan.tiles) {
            for(depth in 3 downTo 1) if(tile.z>=depth) {
                val parent=StreetTile(tile.z-depth,tile.x shr depth,tile.y shr depth)
                if(snapshot?.contains(parent.key)==true && synchronized(lock) { parent !in bitmaps }) load(parent,false)
            }
            if(snapshot?.contains(tile.key)==true && synchronized(lock) { tile !in bitmaps }) load(tile,false)
        }
        // Live status is published by the IO worker; never wait on atlas painting here.
        if(!network) updateStatus()
    }
    private fun updateStatus() {
        if(closed) return
        val keys=wanted?.tiles.orEmpty()
        val count=synchronized(lock) { keys.count { it in bitmaps } }
        detailCount=count
        val text=when {
            keys.isEmpty() -> "Globe overview · north up"
            count==keys.size && count>0 -> "Street map · north up"
            count>0 -> "Street detail $count/${keys.size} · north up"
            !network -> "Reference map · street detail not cached"
            network && active -> "Loading street detail · playback continues"
            else -> "Reference map · street detail needs internet"
        }
        if(status!=text) { status=text;changed() }
    }

    private fun load(tile:StreetTile,fetch:Boolean) {
        val file=File(directory,"${tile.key}.png")
        val meta=File(directory,"${tile.key}.properties")
        val properties=Properties().apply { if(meta.isFile) runCatching { meta.inputStream().use { load(it) } } }
        val now=System.currentTimeMillis()
        val expiry=properties.getProperty("expires")?.toLongOrNull() ?: 0L
        if(file.isFile && synchronized(lock) { tile !in bitmaps }) decode(file)?.let { put(tile,it) }
        val cached=synchronized(lock) { tile in bitmaps }
        if(!fetch) return
        if(cached && expiry>now) { checked[tile]=expiry;return }
        if(!cached) properties.clear()
        if(!active || closed || now<blockedUntil || tile !in wanted?.tiles.orEmpty()) return
        checked[tile]=now+60_000
        try {
            val request=connectionFactory(tile)
            connection=request
            requestedTile=tile
            if(!active || closed || tile !in wanted?.tiles.orEmpty()) { checked.remove(tile);return }
            request.connectTimeout=5000;request.readTimeout=5000
            request.setRequestProperty("User-Agent","MyTravelDiary3D/${BuildConfig.VERSION_NAME} (+https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D)")
            properties.getProperty("etag")?.let { request.setRequestProperty("If-None-Match",it) }
            properties.getProperty("modified")?.let { request.setRequestProperty("If-Modified-Since",it) }
            val code=request.responseCode
            if(code==429 || code==403 || code==503) {
                checked[tile]=now+300_000
                blockedUntil=max(now+300_000,request.getHeaderField("Retry-After")?.toLongOrNull()?.let { now+it.coerceIn(0,86400)*1000 }
                    ?: request.getHeaderFieldDate("Retry-After",now+300_000))
                return
            }
            if(code!=200 && code!=304) return
            val directives=request.getHeaderField("Cache-Control").orEmpty().lowercase()
            val noStore=directives.split(',').any { it.trim()=="no-store" }
            val ttl=Regex("(?:^|,)\\s*max-age=(\\d+)").find(directives)?.groupValues?.get(1)?.toLongOrNull()
            val age=request.getHeaderField("Age")?.toLongOrNull()?.coerceAtLeast(0) ?: 0
            val expires=if(directives.split(',').any { it.trim()=="no-cache" }) now else
                ttl?.let { now+(it.coerceAtMost(31_536_000)-age).coerceAtLeast(0)*1000 } ?: request.getHeaderFieldDate("Expires",now+7*86400_000L)
            if(code==200) {
                if(request.contentLengthLong>1_048_576) return
                val data=request.inputStream.use { input ->
                    val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(output.size()<=1_048_576) {
                        val count=input.read(buffer)
                        if(count<0) break
                        output.write(buffer,0,count)
                    }
                    output.toByteArray()
                }
                if(data.size>1_048_576 || data.size<8) return
                val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeByteArray(data,0,data.size,options)
                if(options.outWidth!=256 || options.outHeight!=256) return
                val bitmap=BitmapFactory.decodeByteArray(data,0,data.size) ?: return
                if(closed) { bitmap.recycle();return }
                if(!noStore) {
                    val temp=File.createTempFile(tile.key,".tmp",directory)
                    try {
                        temp.writeBytes(data)
                        java.nio.file.Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    } finally { temp.delete() }
                }
                put(tile,bitmap)
                properties.clear()
            }
            if(noStore) { file.delete();meta.delete();checked[tile]=now+60_000;return }
            properties.setProperty("expires",expires.toString())
            request.getHeaderField("ETag")?.let { properties.setProperty("etag",it) }
            request.getHeaderField("Last-Modified")?.let { properties.setProperty("modified",it) }
            meta.outputStream().use { properties.store(it,null) }
            checked[tile]=max(expires,now+60_000)
            trimDisk()
        } catch(_:Exception) { /* Cached map and bundled geography remain visible. */ }
        finally {
            // A cancelled viewport request is not a server failure. Retrying a quick
            // revisit must not be suppressed by the ordinary one-minute error cooldown.
            val cancelled=(connection!=null && cancelling===connection) || !active
            connection?.disconnect();connection=null;requestedTile=null
            if(cancelled) checked.remove(tile)
            updateStatus()
        }
    }
    companion object { @Volatile private var blockedUntil=0L }
    private fun decode(file:File):Bitmap? = runCatching {
        if(file.length()>1_048_576) return@runCatching null
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeFile(file.path,bounds)
        if(bounds.outWidth!=256 || bounds.outHeight!=256) null else BitmapFactory.decodeFile(file.path)
    }.getOrNull()
    private fun put(tile:StreetTile,bitmap:Bitmap,onlyMissing:Boolean=false,notify:Boolean=true):Boolean {
        synchronized(lock) {
            if(closed || (onlyMissing && tile in bitmaps)) { bitmap.recycle(); return false }
            val prior=bitmaps.put(tile,bitmap)
            if (prior==null && network) arrivals[tile]=android.os.SystemClock.uptimeMillis()
            if (!network) prior?.recycle()
            while(bitmaps.size>96) {
                val visible=wanted?.tiles.orEmpty()
                val key=bitmaps.keys.firstOrNull { candidate -> visible.none { it.coveredBy(candidate) } } ?: bitmaps.keys.first()
                val removed=bitmaps.remove(key)
                arrivals.remove(key)
                if (!network) removed?.recycle()
            }
        }
        if(notify) { revision.incrementAndGet();changed() }
        return true
    }
    private fun trimDisk() {
        val files=directory.listFiles()?.filter { it.extension=="png" }?.sortedBy { it.lastModified() }.orEmpty()
        var bytes=files.sumOf { it.length() }
        for(f in files) {
            if(bytes<=96L*1024*1024) break
            bytes-=f.length();f.delete();File(directory,"${f.nameWithoutExtension}.properties").delete()
        }
    }

    fun paint(canvas:Canvas,window:OfflineMapDrape.Window,size:Int,plan:StreetTilePlan,fadeMs:Long=0): Boolean {
        val w=MapFootprint(window.x,window.y,window.x+window.span,window.y+window.span)
        val width=size
        val height=size
        synchronized(lock) {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val now = android.os.SystemClock.uptimeMillis()
            var fading = false
            fun draw(source: StreetTile, region: StreetTile, alpha: Int = 255) {
                val bitmap = bitmaps[source] ?: return
                val n=(1 shl region.z).toDouble()
                var x=region.x/n
                x+=round((w.left+w.right)/2-(x+.5/n))
                val left=((x-w.left)/(w.right-w.left)*width).toFloat()
                val top=((region.y/n-w.top)/(w.bottom-w.top)*height).toFloat()
                // Evaluate both sides in double precision. Adjacent cells must use
                // exactly the same boundary even across the world wrap.
                val right=((x+1/n-w.left)/(w.right-w.left)*width).toFloat()
                val bottom=(((region.y+1)/n-w.top)/(w.bottom-w.top)*height).toFloat()
                val dst=RectF(left,top,right,bottom)
                val factor=1 shl (region.z-source.z)
                paint.alpha=alpha
                if (factor==1) canvas.drawBitmap(bitmap,null,dst,paint)
                else {
                    // A distant parent can supply less than one texel per child.
                    // Let bilinear filtering sample both sides of the child cut.
                    val save=canvas.save()
                    canvas.clipRect(dst)
                    val dx=dst.width(); val dy=dst.height()
                    val l=left-(region.x-source.x*factor)*dx
                    val t=top-(region.y-source.y*factor)*dy
                    dst.set(l,t,l+dx*factor,t+dy*factor)
                    canvas.drawBitmap(bitmap,null,dst,paint)
                    canvas.restoreToCount(save)
                }
            }
            for (tile in plan.tiles) {
                val exact = tile in bitmaps
                val arrival = arrivals[tile]
                val alpha = if (!exact) 0 else if (fadeMs<=0 || arrival==null) 255
                    else (255*mixProgress(now-arrival, fadeMs)).roundToInt()
                if (alpha<255) {
                    var parent=tile
                    while(parent.z>0 && (network || tile.z-parent.z<3)) {
                        parent=StreetTile(parent.z-1,parent.x/2,parent.y/2)
                        if (parent in bitmaps) { draw(parent,tile); break }
                    }
                    // On zoom-out keep each available quadrant instead of flashing the plain map.
                    if (network && tile.z<17) for (dx in 0..1) for (dy in 0..1) {
                        val child=StreetTile(tile.z+1,2*tile.x+dx,2*tile.y+dy)
                        if (child in bitmaps) draw(child,child)
                    }
                    if (exact) fading=true
                }
                if (alpha>0) draw(tile,tile,alpha)
            }
            return fading
        }
    }

    @Synchronized fun close() { if (closed) return; closed=true;active=false;permissions?.unregisterOnSharedPreferenceChangeListener(consent);geo?.allow(false);cancelConnection();diskQueue.close();scope.cancel();synchronized(lock) { if(!network) bitmaps.values.forEach { it.recycle() };bitmaps.clear();arrivals.clear() } }
}
