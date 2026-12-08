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
        awayScore: String?
    ) = SportEvent(
        id = id,
        sport = "Футбол",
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
            event("4", "2026-01-04", "Scheduled", "Alpha", "Epsilon", null, null)
        )

        val result = MatchStatistics.summarize("Alpha", events)

        assertEquals(3, result.matches)
        assertEquals(1, result.wins)
        assertEquals(1, result.draws)
        assertEquals(1, result.losses)
        assertEquals(100.0 / 3.0, result.winRate, 0.001)
    }

    @Test
    fun returnsZeroRatesWhenNoCompletedMatchesExist() {
        val events = listOf(
            event("1", "2026-01-01", "In Progress", "Alpha", "Beta", "1", "0")
        )

        val result = MatchStatistics.summarize("Alpha", events)

        assertEquals(0, result.matches)
        assertEquals(0.0, result.winRate, 0.0)
        assertEquals(0.0, result.drawRate, 0.0)
        assertEquals(0.0, result.lossRate, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveLimit() {
        MatchStatistics.summarize("Alpha", emptyList(), 0)
    }
}
