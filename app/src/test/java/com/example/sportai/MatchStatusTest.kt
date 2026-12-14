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


    @Test fun missingScoresAreNotDraws() {
        val event = SportEvent("a","Футбол","Test","A — B","2026-12-16T01:00:00Z",
            "Scheduled","A","B","0","0","Test")
        for (status in listOf("Scheduled","NS","upcoming","Not Started","В расписании")) {
            assertTrue(MatchStatus.isScheduled(status))
            assertTrue(scoreText(event.copy(status=status)) == "—")
        }
        assertTrue(scoreText(event.copy(status="FT")) == "0 : 0")
        assertTrue(scoreText(event.copy(status="LIVE", awayScore=null)) == "—")
        assertTrue(scoreText(event.copy(status="FT", homeScore="2")) == "2 : 0")
        assertTrue(startLabel("invalid") == "—")
        assertTrue(startLabel(event.startTime).matches(Regex("""\d{2}\.\d{2} \d{2}:\d{2}""")))
    }

    @Test fun respectsTennisCancellationAndPeriodCodes() {
        assertTrue(MatchStatus.isUnavailable("upcoming · Cancelled"))
        assertFalse(MatchStatus.isScheduled("upcoming · Cancelled"))
        assertFalse(MatchStatus.isCompleted("Теннис","completed · Cancelled"))
        assertTrue(MatchStatus.isLive("P1"))
        assertTrue(MatchStatus.isLive("2H"))
        assertFalse(MatchStatus.isLive("NS"))
    }

    @Test fun groupsOnlyEspnAccessDenials() {
        val text = summarizeEspnErrors((1..6).map { "League $it: HTTP 403." } + "Other: HTTP 502.")
        assertTrue(text.contains("6"))
        assertTrue(text.contains("HTTP 502"))
        assertTrue(Regex("HTTP 403").findAll(text).count() == 1)
    }
}
