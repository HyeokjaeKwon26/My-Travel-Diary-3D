package com.traveler.core.media

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AnalysisJournalTest {
    @Test fun resumeAfterProcessDeathAndChangedInputs() {
        val f=File.createTempFile("photo-journal-",".pending")
        val k="a".repeat(64)
        val changed="b".repeat(64)
        try {
            AnalysisJournal(f).use { it.record(k,"{}") }
            f.appendText("\n$changed\t{")
            AnalysisJournal(f).use {
                assertEquals("{}",it.find(k))
                assertNull(it.find(changed))
                it.record(changed,"{ }")
            }
            AnalysisJournal(f).use {
                assertEquals("{}",it.find(k))
                assertEquals("{ }",it.find(changed))
            }
        } finally { f.delete() }
    }
}
