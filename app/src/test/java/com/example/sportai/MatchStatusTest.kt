package com.example.sportai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchStatusTest {
    @Test
    fun recognizesFinalStatusesForEachProviderAndSport() {
        assertTrue(MatchStatus.isCompleted("Футбол", "FT"))
        assertTrue(MatchStatus.isCompleted("Футбол", "AET"))
        assertTrue(MatchStatus.isCompleted("Футбол", "PENS"))
        assertTrue(MatchStatus.isCompleted("Хоккей", "AOT"))
        assertTrue(MatchStatus.isCompleted("Хоккей", "AP"))
        assertTrue(MatchStatus.isCompleted("Хоккей", "final_overtime"))
        assertTrue(MatchStatus.isCompleted("Хоккей", "final_penalties"))
        assertTrue(MatchStatus.isCompleted("Хоккей", "Finished"))
        assertTrue(MatchStatus.isCompleted("Теннис", "completed"))
        assertTrue(MatchStatus.isCompleted("Теннис", "completed · retirement"))
        assertTrue(MatchStatus.isCompleted("Теннис", "Final"))
    }

    @Test
    fun identifiesCancelledAndUnavailableEventsSeparatelyFromCompletedResults() {
        listOf("Canceled", "Cancelled", "Postponed", "Abandoned", "No Contest", "canceled · weather")
            .forEach { status ->
                assertTrue("$status must be hidden from upcoming events", MatchStatus.isUnavailable(status))
                assertFalse("$status must not become a completed result", MatchStatus.isCompleted("Теннис", status))
            }
        listOf("Scheduled", "Live", "In Progress", "Completed").forEach { status ->
            assertFalse("$status must remain visible in the appropriate feed", MatchStatus.isUnavailable(status))
        }
    }

    @Test
    fun rejectsNonFinalAndUnknownStatuses() {
        listOf("Scheduled", "LIVE", "Postponed", "Cancelled", "Suspended", "Abandoned", "Unresolved", "awaiting_result", "unknown", "Not Started")
            .forEach { status ->
                assertFalse("$status must not be a result", MatchStatus.isCompleted("Футбол", status))
                assertFalse("$status must not be a result", MatchStatus.isCompleted("Хоккей", status))
                assertFalse("$status must not be a result", MatchStatus.isCompleted("Теннис", status))
            }
    }
}
