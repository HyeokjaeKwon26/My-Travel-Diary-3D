package com.traveler.core.tasks

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID

class FilmCommitTest {
    @org.junit.Test fun oldMaskedJobsCannotRetryAsFullRouteMovies() {
        val task=TravelTask(kind="VIDEO",label="test",trips=listOf("sample"))
        check(!task.legacyProtectedMovie)
        check(!task.copy(options=mapOf("privacy" to "false")).legacyProtectedMovie)
        check(task.copy(options=mapOf("privacy" to "true")).legacyProtectedMovie)
    }

    @Test fun fiveInterruptionPointsPreserveOneOutputAndDetectCorruption() {
        val dir = Files.createTempDirectory("film-commit").toFile()
        try {
            val bytes = ByteArray(16389) { it.toByte() }
            for (cut in 1..5) {
                val id = UUID.randomUUID().toString()
                fun op(privacy: String = "true") = FilmCommit(dir,id,"trip",mapOf("privacy" to privacy)) { it.length() > 0 }
                val src = File(dir,"temp").apply { writeBytes(bytes) }
                val thrown = runCatching { op().publish(src) { if (it == cut) error("interrupted") } }.exceptionOrNull()
                assertEquals("interrupted", thrown?.message)
                val out = op().recover() ?: op().publish(src)
                assertEquals(out, op().recover())
                assertArrayEquals(bytes,out.readBytes())
                assertEquals(cut,dir.resolve("finished_videos").listFiles()!!.size)
                assertTrue(runCatching { op("false").recover() }.isFailure)
                out.writeBytes(bytes.copyOf().also { it[30]=0 })
                assertTrue(runCatching { op().recover() }.isFailure)
            }
        } finally { dir.deleteRecursively() }
    }
}
