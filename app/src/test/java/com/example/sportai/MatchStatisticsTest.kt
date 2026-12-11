package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Test

class MatchStatisticsTest {
    private fun event(
        id: String,
        date: String,
        status: String,
        home: String,
        away: String,
        homeScore: String?,
        awayScore: String?,
        sport: String = "Футбол"
    ) = SportEvent(
        id = id,
        sport = sport,
        league = "Тестовая лига",
        name = "$home — $away",
        startTime = date,
        status = status,
        homeName = home,
        awayName = away,
        homeScore = homeScore,
        awayScore = awayScore,
        source = "test"
    )

    @Test
    fun summarizesOnlyCompletedMatchesAndCorrectTeamSide() {
        val events = listOf(
            event("1", "2026-01-01", "Final", "Alpha", "Beta", "2", "0"),
            event("2", "2026-01-02", "FT", "Gamma", "Alpha", "1", "1"),
            event("3", "2026-01-03", "Final/OT", "Alpha", "Delta", "0", "3"),
            event("4", "2026-01-04", "Scheduled", "Alpha", "Epsilon", null, null),
            event("5", "2026-01-05", "In Progress", "Alpha", "Zeta", "1", "0"),
            event("6", "2026-01-06", "Not Final", "Alpha", "Eta", "3", "0"),
            event("7", "2026-01-07", "Halftime", "Alpha", "Theta", "1", "1"),
            event("8", "2026-01-08", "AET", "Alpha", "Iota", "2", "1")
        )
        val result = MatchStatistics.summarize("Alpha", events)
        assertEquals(4, result.matches)
        assertEquals(2, result.wins)
        assertEquals(1, result.draws)
        assertEquals(1, result.losses)
        assertEquals(50.0, result.winRate, 0.001)
    }

    @Test
    fun usesActualInstantWhenSelectingMostRecentMatchesAcrossOffsets() {
        val events = listOf(
            event("utc-08", "2026-12-11T08:00:00Z", "Final", "Alpha", "Beta", "0", "1"),
            event("offset-12", "2026-12-11T12:00:00+05:00", "Final", "Alpha", "Gamma", "2", "0")
        )

        val result = MatchStatistics.summarize("Alpha", events, limit = 1)

        // 12:00 +05:00 is 07:00 UTC, so it is older than 08:00 UTC.
        assertEquals(1, result.matches)
        assertEquals(1, result.losses)
        assertEquals(0, result.wins)
    }

    @Test
    fun doesNotCountLiveOrMisleadingStatusesAsCompleted() {
        val events = listOf(
            event("1", "2026-01-01", "In Progress", "Alpha", "Beta", "1", "0"),
            event("2", "2026-01-02", "Not Final", "Alpha", "Gamma", "2", "0"),
            event("3", "2026-01-03", "Halftime", "Alpha", "Delta", "1", "1"),
            event("4", "2026-01-04", "Scheduled", "Alpha", "Epsilon", "0", "0")
        )
        assertEquals(0, MatchStatistics.summarize("Alpha", events).matches)
    }

    @Test
    fun returnsZeroRatesWhenNoCompletedMatchesExist() {
        val events = listOf(event("1", "2026-01-01", "In Progress", "Alpha", "Beta", "1", "0"))
        val result = MatchStatistics.summarize("Alpha", events)
        assertEquals(0, result.matches)
        assertEquals(0.0, result.winRate, 0.0)
        assertEquals(0.0, result.drawRate, 0.0)
        assertEquals(0.0, result.lossRate, 0.0)
    }

    @Test
    fun tennisDoesNotCountEqualScoresAsDraws() {
        val events = listOf(
            event("1", "2026-01-01", "Final", "Alpha", "Beta", "2", "0", "Теннис"),
            event("2", "2026-01-02", "Final", "Gamma", "Alpha", "2", "0", "Теннис"),
            event("3", "2026-01-03", "Final", "Alpha", "Delta", "1", "1", "Теннис")
        )
        val result = MatchStatistics.summarize("Alpha", events)
        assertEquals(2, result.matches)
        assertEquals(1, result.wins)
        assertEquals(0, result.draws)
        assertEquals(1, result.losses)
        assertEquals(50.0, result.winRate, 0.001)
        assertEquals(50.0, result.lossRate, 0.001)
    }

    @Test
    fun tennisInvalidEqualScoreDoesNotConsumeRecentMatchLimit() {
        val events = mutableListOf(
            event("tie", "2026-02-20", "Final", "Alpha", "Beta", "1", "1", "Теннис")
        )
        repeat(10) { index ->
            events += event(
                "valid-$index",
                "2026-02-${(19 - index).toString().padStart(2, '0')}",
                "Final",
                "Alpha",
                "Opponent $index",
                "2",
                "0",
                "Теннис"
            )
        }
        val result = MatchStatistics.summarize("Alpha", events, limit = 10)
        assertEquals(10, result.matches)
        assertEquals(10, result.wins)
    }

    @Test
    fun hockeyFinalAfterOvertimeIsCountedAsCompleted() {
        val events = listOf(
            event("1", "2026-01-01", "Final/OT", "Alpha", "Beta", "3", "2", "Хоккей"),
            event("2", "2026-01-02", "Final/SO", "Gamma", "Alpha", "1", "2", "Хоккей")
        )
        val result = MatchStatistics.summarize("Alpha", events)
        assertEquals(2, result.matches)
        assertEquals(2, result.wins)
        assertEquals(0, result.draws)
        assertEquals(0, result.losses)
    }

    @Test
    fun countsProviderSpecificFinalStatuses() {
        val events = listOf(
            event("football-pens", "2026-01-01", "PENS", "Alpha", "Beta", "4", "3", "Футбол"),
            event("hockey-aot", "2026-01-02", "AOT", "Alpha", "Gamma", "3", "2", "Хоккей"),
            event("khl-ot", "2026-01-03", "final_overtime", "Alpha", "Delta", "3", "2", "Хоккей"),
            event("tennis-completed", "2026-01-04", "completed · retirement", "Alpha", "Epsilon", "2", "0", "Теннис")
        )
        assertEquals(4, events.count { MatchStatus.isCompleted(it) })
        assertEquals(4, MatchStatistics.summarize("Alpha", events).matches)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveLimit() {
        MatchStatistics.summarize("Alpha", emptyList(), 0)
    }
}
