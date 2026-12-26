package com.traveler.core.media

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * QA90 only. Copy the approved 13.0.0 PhotoQualityAndroidTest report (copies=1,
 * auditSites=1) to files/qa90/predictions.tsv beside index.tsv and the JPEGs.
 * This isolates evidence, selection and persistence. It cannot measure model accuracy
 * or inference speed. No models, account, user preferences or gallery access required.
 */
class ReplayPredictionAndroidTest {
    @Test fun fixedPredictionsAndSelection() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.filesDir, "qa90")
        val report = File(fixture, "predictions.tsv")
        val required = InstrumentationRegistry.getArguments().getString("requireReplay") == "true"
        if (!required) assumeTrue("Optional QA90 replay fixture missing", report.isFile)
        check(report.isFile) { "Missing qa90/predictions.tsv" }

        // Pin the first complete reference round, ignoring clock time and line endings.
        val lines = report.readLines().dropWhile { !it.removePrefix("\uFEFF").startsWith("run\t") }
            .drop(1).takeWhile { !it.startsWith("run\t") }.filter { it.isNotBlank() }
        assertEquals("Expected the approved QA90 v13 reference",
            "0706b344b3198971cccdad0f325404d0a84dfde7e57d3eee0fdbceb00ec78a0a",
            TripMediaFiles.hash(lines.joinToString("\n")))
        val table = lines.map { it.split('\t') }
        val raw = table.filter { it.first() == "raw" }.associateBy { it[1] }
        val photos = table.filter { it.first() == "photo" }
        val cuts = table.filter { it.first() == "cut" }.associate { it[1] to it[2].split(',') }
        val rows = File(fixture, "index.tsv").readLines().map { it.split('\t') }
        assertEquals(36, rows.size)
        assertEquals(photos.map { it[1] }, rows.map { it[0] })
        assertEquals(36, raw.size)
        checkNotNull(WorldPlaces.index) { "World gazetteer unavailable" }

        val id = "replay-" + UUID.randomUUID()
        val media = TripMediaFiles.directory(context, id)
        val snapshots = File(context.cacheDir, id)
        check(media.mkdir())
        try {
            // Match PhotoQualityAndroidTest's visit groups and stable IDs. The store
            // analyzes by sorted ID (p-10-0 before p-2-0), not by fixture order.
            val visits = rows.indices.chunked(4).mapIndexed { group, indices ->
                val t = 1700000000000L + group * 3600000L
                val stop = "stop-$group"
                val items = indices.map { i ->
                    val row = rows[i]
                    val item = MediaItem("p-$i-0", "content://fixture/$i/0", "img-$i-0.jpg", "image/jpeg",
                        t + (i % 4) * 420000L, TimestampConfidence.EXIF_EXACT,
                        location = GeoPoint(row[1].toDouble(), row[2].toDouble()),
                        locationConfidence = LocationConfidenceLevel.GPS_EXACT,
                        matchedVisitId = stop, isRepresentative = i == 0)
                    File(fixture, row[0] + ".jpg").copyTo(File(media, TripMediaFiles.name(item)))
                    item
                }
                TripDayItem.VisitItem(Visit(stop, location = items.first().location!!,
                    startTimestampEpochMs = t, endTimestampEpochMs = t + 2400000L), items)
            }
            val trip = Trip(id, "album", "2023-11-14", "2023-11-14", 0.0,
                days = listOf(TripDay(1, "2023-11-14", items = visits)))
            val plan = trip.landmarkPlan()
            val byId = photos.indices.associate { "p-$it-0" to photos[it] }
            val store = TripMemoryStore(snapshots) { items, _, _ ->
                assertEquals(byId.keys, items.map { it.id }.toSet())
                items.map { item ->
                    val photo = byId.getValue(item.id)
                    val local = TripMediaFiles.resolveMedia(context, id, item)
                    val value = replay(context, local, plan.getValue(item.id), photo, raw.getValue(photo[1])[2].toFloat())
                    item.copy(visualFeatures = value)
                }
            }
            store.prepare(trip, refresh = true)
            val result = checkNotNull(store.snapshot(id))
            assertEquals(byId.keys, result.photos.keys)
            var hits = 0
            var falsePositives = 0
            for ((i, photo) in photos.withIndex()) {
                val name = photo[1]
                val actual = checkNotNull(result.photos["p-$i-0"]?.features)
                assertEquals(name, photo[2], actual.subjectCandidate ?: "-")
                assertEquals(name, raw.getValue(name)[3].toFloat(), actual.subjectScore, 0f)
                assertEquals(name, photo[9].toBooleanStrict(), actual.geographicHint)
                assertEquals(name, photo[5].toInt(), actual.qualityScore)
                if (actual.subjectCandidate != null) {
                    if (i < 28) hits++ else falsePositives++
                }
            }
            assertEquals(24, hits)
            assertEquals(0, falsePositives)
            assertEquals(cuts.keys, result.selections.keys)
            for ((profile, expected) in cuts) {
                assertEquals(profile, expected, result.selections.getValue(profile).map { it.mediaId })
            }
            Log.i("QA90Replay", "v13 fixed inputs: $hits/28, $falsePositives/8 false positives, exact cuts 15/27/36")
        } finally {
            snapshots.deleteRecursively()
            media.deleteRecursively()
        }
        Unit
    }

    private fun replay(context: Context, item: MediaItem, region: RegionModel, photo: List<String>,
                       regionalScore: Float): PhotoVisualFeatures {
        val bitmap = checkNotNull(MediaBitmapDecoder.analysisPhoto(context, item)) { photo[1] }
        val pixels = IntArray(64 * 64)
        try {
            val small = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
            try { small.getPixels(pixels, 0, 64, 0, 0, 64, 64) }
            finally { if (small !== bitmap) small.recycle() }
        } finally { bitmap.recycle() }
        val optical = PhotoVisualMath.extract(pixels, 64, 64)
        assertEquals(photo[1], photo[7].toFloat(), optical.sharpness, 0f)
        assertEquals(photo[1], photo[8].toFloat(), optical.exposure, 0f)
        // The v13 report stores only total quality, not the aggregate portrait bonus.
        // Subtract the frozen v13 optical formula, never the code under test's quality score.
        val base = (minOf(1f, optical.sharpness / 900f) * 240 + optical.exposure * 120 +
            optical.composition * 60).toInt()
        val faces = photo[3].toInt()
        val bonus = photo[5].toInt() - base
        check(bonus in 0..75 && (faces > 0 || bonus == 0)) { photo[1] }
        val prediction = photo[10].takeUnless { it == "-" }?.let { Recognition(it, regionalScore) }
        val features = optical.copy(faceCount = faces, portraitBonus = bonus, category = photo[4],
            labels = photo[6].split(',').filter { it.isNotEmpty() }, labelsComputed = true,
            regionalLabel = prediction?.name, regionalScore = regionalScore, subjectModel = region.slug)
        val accepted = LandmarkEvidence.resolve(prediction, item.location,
            item.locationConfidence == LocationConfidenceLevel.GPS_EXACT, features)
        return features.copy(subjectCandidate = accepted?.name, subjectScore = accepted?.score ?: 0f,
            geographicHint = accepted != null && accepted != prediction)
    }
}
