package com.traveler.core.media

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assume.assumeTrue

/** Reuse only the image inference across exact locations in the SAME model region.
 * Never count geographical guesses as independent visual recognition. */
class LandmarkChallengeAndroidTest {
    @Test fun nearbyUnrelatedPhotosStayUnlabelled() = runBlocking<Unit> {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(c.filesDir,"qa90")
        val data = File(root,"index.tsv")
        assumeTrue(data.isFile && data.readLines().size==36)
        val rows = data.readLines().map { it.split('\t') }
        val places = rows.take(28).map { GeoPoint(it[1].toDouble(),it[2].toDouble()) }
        val out = mutableListOf<String>()
        for ((region,points) in places.groupBy { RegionModel.suggested(it) }) {
            check(region.installed(c))
            val controls = rows.drop(28).mapIndexed { i, row ->
                val path=File(root,row[0]+".jpg")
                MediaItem("test-$i",Uri.fromFile(path).toString(),path.name,"image/jpeg",
                    i * 100000L,location=points.first(),locationConfidence=LocationConfidenceLevel.GPS_EXACT)
            }
            for (photo in PhotoVisualAnalyzer(c,false).analyze(controls)) {
                val features=checkNotNull(photo.visualFeatures)
                check(features.subjectModel==region.slug && features.labelsComputed)
                val raw=features.regionalLabel?.let { Recognition(it,features.regionalScore) }
                for (point in points) {
                    val guess=LandmarkEvidence.resolve(raw,point,true,features)
                    out.add("${region.slug}\t${photo.id}\t${places.indexOf(point)}\t${guess?.name ?: "-"}")
                }
            }
        }
        File(c.cacheDir,"negative-sites.tsv").writeText(out.joinToString("\n"))
        check(out.size==224)
        check(out.all { it.endsWith("\t-") }) { out.filterNot { it.endsWith("\t-") }.take(10).toString() }
    }
}
