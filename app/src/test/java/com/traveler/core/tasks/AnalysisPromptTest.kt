package com.traveler.core.tasks

import org.junit.Test
import org.junit.Assert.*

class AnalysisPromptTest {
    @Test fun completedBackfillStaysDismissed() {
        assertTrue(showAnalysisPrompt(null, false))
        assertFalse(showAnalysisPrompt(null, true))
        val done = TravelTask(kind = REANALYZE, label = "batch", status = "DONE")
        assertFalse(showAnalysisPrompt(done, false))
        assertFalse(done.copy(kind = "VIDEO").finishedAnalysis)
        for (s in listOf("QUEUED","RUNNING","FAILED","CANCELLED","INTERRUPTED"))
            assertTrue(showAnalysisPrompt(done.copy(status = s), true))
    }
}
