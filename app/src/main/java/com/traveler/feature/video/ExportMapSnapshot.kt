package com.traveler.feature.video

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import com.traveler.feature.map.renderer.TravelMapRenderModel

/** Freeze the allowed local cache before encoding, so live eviction/downloads cannot
 * change the map halfway through a video. No route-wide requests to public tile servers. */
object ExportMapSnapshot {
    suspend fun create(context: Context, onProgress: (Float)->Unit) = create(context,null,onProgress=onProgress)

    internal suspend fun create(context: Context, model: TravelMapRenderModel?, pinnedKeys:MutableSet<String>?=null, onProgress: (Float)->Unit): File {
        val area = model?.let { FilmTileArea(it) }
        val dir=File(TravelVideoExporter.getExportTempDir(context),"maps_${java.util.UUID.randomUUID()}").apply { mkdirs() }
        try {
            val source=File(context.cacheDir,"street_maps_v1")
            // Link immutable, user-pinned tiles into the export snapshot. A later
            // removal releases only the original directory entry, never this export.
            val pinned=com.traveler.feature.map.environment.RoutePack.folder(context)
            for (tile in pinned.listFiles().orEmpty()) {
                currentCoroutineContext().ensureActive()
                if (area?.contains(tile.name)==false || tile.extension!="mvt" || tile.length() !in 1L..3_145_728L) continue
                val target=File(dir,tile.name)
                try { java.nio.file.Files.createLink(target.toPath(),tile.toPath()) }
                catch (_:Exception) {
                    if (tile.isFile) tile.copyTo(target)
                }
                if(target.isFile) pinnedKeys?.add(tile.name)
            }
            val files=source.listFiles().orEmpty().filter { (it.extension=="png" && it.length()<=1_048_576) || (it.extension=="mvt" && it.length()<=3_145_728) }
                .filter { area?.contains(it.name) != false }.sortedByDescending { it.lastModified() }
            val bytes=LongArray(2)
            for((index,file) in files.withIndex()) {
                currentCoroutineContext().ensureActive()
                val indexOfType = if (file.extension=="mvt") 1 else 0
                if(bytes[indexOfType]+file.length()>(if (indexOfType==1) 64L else 96L)*1024*1024) continue
                // A concurrent eviction may remove a source file. A partial copy is never retained.
                val target=File(dir,file.name)
                if (target.exists()) continue
                try { file.copyTo(target);bytes[indexOfType]+=target.length() } catch(e:java.io.IOException) { target.delete();if(file.exists()) throw e }
                onProgress((index+1f)/maxOf(1,files.size))
            }
            return dir
        } catch(e:Exception) { clear(dir);throw e }
    }
    fun clear(directory: File) { directory.listFiles().orEmpty().filter { it.isFile }.forEach { it.delete() };directory.delete() }
}
