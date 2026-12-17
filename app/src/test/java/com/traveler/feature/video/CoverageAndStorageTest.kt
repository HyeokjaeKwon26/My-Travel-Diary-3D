package com.traveler.feature.video
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.video.ui.cacheCell
import com.traveler.feature.home.FinishedFilms
import org.junit.*
import java.io.File
import java.nio.file.Files

class CoverageAndStorageTest {
    @Test fun cellsWrapAtDateLineAndClampPoles() {
        Assert.assertEquals("10-512-512",cacheCell(GeoPoint(0.0,0.0),10))
        Assert.assertEquals("10-0-512",cacheCell(GeoPoint(0.0,180.0),10))
        Assert.assertEquals("10-512-0",cacheCell(GeoPoint(90.0,0.0),10))
        Assert.assertEquals("10-512-1023",cacheCell(GeoPoint(-90.0,0.0),10))
    }
    @Test fun oldVideosSurviveTaskEviction() {
        val dir=Files.createTempDirectory("finished-films-test").toFile()
        try {
            repeat(40){File(dir,"$it.mp4").writeText("fixture")}
            File(dir,"working.part").writeText("ignored")
            val videos=FinishedFilms.list(dir)
            Assert.assertEquals(40,videos.size)
            Assert.assertTrue(videos.any { it.name=="0.mp4" })
        } finally {dir.deleteRecursively()}
    }
}
