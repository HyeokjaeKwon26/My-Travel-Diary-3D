package com.traveler.core.tasks

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ExportCopyTest {
    private val bytes = ByteArray(170003) { it.toByte() }

    @Test fun writesLastPartialBlock() = runBlocking {
        val out = ByteArrayOutputStream()
        copyExport(bytes.inputStream(), out, bytes.size.toLong())
        assertArrayEquals(bytes, out.toByteArray())
    }

    @Test fun cancellationBetweenBlocksAndOnFinalWritePreventsCommit() = runBlocking {
        for (last in listOf(false, true)) {
            val out = ByteArrayOutputStream()
            var published = false
            val job = launch {
                copyExport(bytes.inputStream(), out, bytes.size.toLong()) {
                    if (!last || it == 1f) cancel()
                }
                published = true
            }
            job.join()
            assertTrue(job.isCancelled)
            assertFalse(published)
            assertEquals(if (last) bytes.size else 65536, out.size())
        }
    }

    @Test fun refusesTruncatedInput() = runBlocking {
        val failure = runCatching {
            copyExport(bytes.inputStream(), ByteArrayOutputStream(), bytes.size + 1L)
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
    }
}
