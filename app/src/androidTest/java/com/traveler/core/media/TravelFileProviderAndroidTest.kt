package com.traveler.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** Keep simulated SAF inputs and destinations inside an existing, narrow provider root. */
internal fun fixtureDir(context: Context) = File(context.cacheDir, "exports/test-fixtures").apply { mkdirs() }

class TravelFileProviderAndroidTest {
    private val c get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun legacy(path: String) = Uri.parse("content://${c.packageName}.fileprovider/app_files/$path")

    @Test fun narrowedRootsRetainOldMediaAndVideoUris() {
        val token = UUID.randomUUID().toString()
        val photos = TripMediaFiles.directory(c, token).apply { mkdirs() }
        val files = listOf(
            File(photos, "${TripMediaFiles.hash(token)}.jpg"),
            File(c.filesDir, "finished_videos/$token.mp4"),
            File(c.cacheDir, "exports/$token.mp4"),
            File(c.cacheDir, "exports/exhibitions/$token/여행-사진전.html"),
            File(c.cacheDir, "app_updates/$token.apk")
        )
        try {
            for ((i, file) in files.withIndex()) {
                file.parentFile!!.mkdirs()
                file.writeText(token)
                val current = Uri.parse(TripMediaFiles.uri(c,file))
                assertNotEquals("app_files", current.pathSegments.first())
                val variants = if (i < 2) listOf(current, legacy(file.relativeTo(c.filesDir).invariantSeparatorsPath)) else listOf(current)
                for (uri in variants) {
                    assertEquals(token, c.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
                    c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
                        assertTrue(it.moveToFirst())
                        assertEquals(file.name, it.getString(0))
                    }
                    assertNotNull(c.contentResolver.getType(uri))
                }
                if (i < 2) {
                    assertTrue(runCatching { c.contentResolver.openOutputStream(variants.last(), "wt")?.close() }.isFailure)
                    assertEquals(token, file.readText())
                }
            }
        } finally {
            files.forEach { it.delete() }
            files[3].parentFile!!.delete()
            photos.delete()
        }
    }

    @Test fun privatePathsHaveNoUriAndLegacyPathsCannotEscape() {
        val file = File.createTempFile("private-", ".json", c.filesDir)
        try {
            file.writeText("private")
            for (path in listOf(file, File(c.filesDir, "travel-tasks.json"), File(c.filesDir,"trip_memories/private.json"),
                    File(c.cacheDir, "library-v12/index"))) {
                assertTrue(runCatching { TripMediaFiles.uri(c, path) }.isFailure)
            }
            for (path in listOf(file.name, "trip_media/../${file.name}", "trip_media/%2e%2e/${file.name}",
                    "finished_videos/%2e%2e%2f${file.name}")) {
                val uri = legacy(path)
                assertTrue(runCatching { c.contentResolver.openInputStream(uri)?.close() }.isFailure)
                assertTrue(runCatching { c.contentResolver.query(uri, null, null, null, null)?.close() }.isFailure)
            }
            assertEquals("private",file.readText())
        } finally { file.delete() }
    }
}
