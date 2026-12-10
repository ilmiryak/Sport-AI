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
    fun hidesOldEventsThatStillCarryLiveStatusWithoutTurningThemIntoResults() {
        val now = java.time.Instant.parse("2026-12-10T12:00:00Z")
        fun event(status: String, start: String) = SportEvent(
            id = "test",
            sport = "Футбол",
            league = "Test League",
            name = "Home — Away",
            startTime = start,
            status = status,
            homeName = "Home",
            awayName = "Away",
            homeScore = null,
            awayScore = null,
            source = "Test"
        )

        assertTrue(MatchStatus.isStaleInProgress(event("LIVE", "2026-12-08T23:00:00Z"), now))
        assertTrue(MatchStatus.isStaleInProgress(event("live · set 2", "2026-12-09T01:00:00Z"), now))
        assertFalse(MatchStatus.isStaleInProgress(event("LIVE", "2026-12-10T10:00:00Z"), now))
        assertFalse(MatchStatus.isStaleInProgress(event("Scheduled", "2026-12-08T23:00:00Z"), now))
        assertFalse(MatchStatus.isStaleInProgress(event("LIVE", "not-a-date"), now))
        assertFalse(MatchStatus.isCompleted("Футбол", "LIVE"))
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
    @Test
    fun recognizesKhlOvertimeShootoutAndIntermissionAsLiveNotCompleted() {
        val now = java.time.Instant.parse("2026-12-10T12:00:00Z")
        fun event(status: String) = SportEvent(
            id = "khl-live",
            sport = "Хоккей",
            league = "КХЛ",
            name = "Home — Away",
            startTime = "2026-12-10T01:00:00Z",
            status = status,
            homeName = "Home",
            awayName = "Away",
            homeScore = "2",
            awayScore = "2",
            source = "SportStatsAPI"
        )

        listOf("Over Time", "Overtime", "Shootout", "Penalty Shootout", "Intermission").forEach { status ->
            assertTrue("$status should be recognized as stale in-progress", MatchStatus.isStaleInProgress(event(status), now))
            assertFalse("$status must not be treated as a final result", MatchStatus.isCompleted("Хоккей", status))
        }
    }

}
