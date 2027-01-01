package com.traveler.feature.map

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.environment.*
import com.traveler.feature.video.ExportMapSnapshot
import com.traveler.core.common.geo.GeoPoint
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assume.assumeTrue

/** ADB supplies only public XYZ tiles on an isolated test emulator. */
class PrecisionMapAndroidTest {
    @Test fun prepareHarbor() = runBlocking {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("publicTiles")=="isolated")
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=RoutePack.folder(app)
        require(File(folder,".pilot").isFile)
        val input=folder.listFiles().orEmpty().filter { it.extension=="mvt" }
        check(input.size==43)
        val cache=File(app.cacheDir,"street_maps_v1").apply { mkdirs() }
        val keys=input.map { f ->
            val parts=f.nameWithoutExtension.split("-").map(String::toInt)
            val key=GeoDetail.Key(parts[0],parts[1],parts[2])
            check(key.name==f.name)
            check(!File(cache,f.name).exists())
            check(f.renameTo(File(cache,f.name)))
            key
        }
        val start=System.nanoTime()
        check(RoutePack.prepare(app,keys) { _,_-> }==keys.size)
        val elapsed=System.nanoTime()-start
        keys.forEach { check(File(cache,it.name).delete()) }
        val pinned=mutableSetOf<String>()
        val snapshot=ExportMapSnapshot.create(app,null,pinned) {}
        try {
            check(pinned.size==keys.size)
            for(k in keys) check(File(snapshot,k.name).readBytes().contentEquals(File(folder,k.name).readBytes()))
        } finally { ExportMapSnapshot.clear(snapshot) }
        val p=GeoPoint(40.68925,-74.0445)
        val key=RoutePack.key(p,13)
        val raw=File(folder,key.name).readBytes()
        val raster=RasterShelf(RasterShelf.folder(app))
        val stored=checkNotNull(raster.get(raw,mutableListOf()))
        val reference=VectorInk.draw(raw,JourneyTheme.ORIGINAL)
        check(stored.sameAs(reference))
        reference.recycle();stored.recycle()
        check(raster.get(raw+byteArrayOf(1),mutableListOf())==null)
        var roads=0
        VectorInk.lines(raw) { _,_,_,_,_-> roads++ }
        check(roads>0)
        val sea=RoutePack.key(GeoPoint(40.695,-74.032),13)
        val bytes=File(folder,sea.name).readBytes()
        for(theme in JourneyTheme.entries.filter { it.streets && !it.imagery }) {
            val map=VectorInk.draw(bytes,theme)
            val pt=com.traveler.core.common.geo.WebMercator.project(GeoPoint(40.695,-74.032))
            check(map.getPixel(((pt.x*8192-sea.x)*384).toInt(),((pt.y*8192-sea.y)*384).toInt())==theme.water)
            map.recycle()
        }
        File(app.getExternalFilesDir(null),"map-proof.txt").writeText("preparedNs=$elapsed files=${pinned.size} edges=$roads")
        Unit
    }
}
