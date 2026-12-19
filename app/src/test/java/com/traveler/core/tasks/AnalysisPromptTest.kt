package com.traveler.core.tasks

import org.junit.Test
import org.junit.Assert.*

class AnalysisPromptTest {
    @Test fun freshTripsCanQueueWhileSameTripIsNeverDuplicated() {
        val first=TravelTask(kind=INITIAL_CURATE,label="first",trips=listOf("a"))
        assertTrue(first.blocksAnalysis(first.copy(kind=SINGLE_ANALYSIS)))
        assertFalse(first.blocksAnalysis(first.copy(trips=listOf("b"))))
        assertTrue(first.blocksAnalysis(first.copy(kind=REANALYZE,trips=listOf("b","a"))))
        assertFalse(first.copy(status="DONE").blocksAnalysis(first))
        assertFalse(first.copy(status="DONE").finishedAnalysis)
    }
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
