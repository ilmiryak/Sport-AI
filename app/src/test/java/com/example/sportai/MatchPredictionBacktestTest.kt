package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchPredictionBacktestTest {
    private fun event(
        id: String,
        date: String,
        home: String,
        away: String,
        homeScore: String?,
        awayScore: String?,
        status: String = "FT",
        sport: String = "Футбол"
    ) = SportEvent(
        id = id,
        sport = sport,
        league = "Test",
        name = "$home — $away",
        startTime = date,
        status = status,
        homeName = home,
        awayName = away,
        homeScore = homeScore,
        awayScore = awayScore,
        source = "test"
    )

    private fun history(sport: String = "Футбол"): List<SportEvent> {
        val events = mutableListOf<SportEvent>()
        repeat(5) { index ->
            val day = (index + 1).toString().padStart(2, '0')
            events += event("home-$index", "2026-12-" + day + "T12:00:00Z", "Home", "H Opponent $index", "2", "1", sport = sport)
            events += event("away-$index", "2026-12-" + day + "T13:00:00Z", "A Opponent $index", "Away", "0", "2", sport = sport)
        }
        return events
    }

    @Test
    fun evaluatesHistoricalTargetUsingOnlyEarlierCompletedMatches() {
        val target = event("target", "2026-12-10T18:00:00Z", "Home", "Away", "2", "1")
        val laterResults = listOf(
            event("future-home", "2026-12-11T12:00:00Z", "Home", "Future H", "0", "8"),
            event("future-away", "2026-12-11T13:00:00Z", "Future A", "Away", "8", "0")
        )
        val summary = MatchPredictionBacktest.evaluate(history() + target + laterResults, "Футбол")
        assertEquals(13, summary.completedCandidates)
        assertEquals(1, summary.evaluatedMatches)
        assertEquals(12, summary.skippedMatches)
        assertNotNull(summary.accuracyPercent)
        assertTrue(summary.outcomeBrierScore!! in 0.0..2.0)
        assertTrue(summary.totalsBrierScore!! in 0.0..1.0)
        assertTrue(summary.handicapBrierScore!! in 0.0..1.0)
    }

    @Test
    fun duplicateProviderRowsAreCountedOnceInBacktest() {
        val target = event("target", "2026-12-10T18:00:00Z", "Home", "Away", "2", "1")
        val duplicate = event(
            "duplicate-target", "2026-12-10T20:00:00+02:00",
            "Away", "Home", "1", "2"
        )
        val summary = MatchPredictionBacktest.evaluate(history() + target + duplicate, "Футбол")
        assertEquals(11, summary.completedCandidates)
        assertEquals(1, summary.evaluatedMatches)
        assertEquals(10, summary.skippedMatches)
    }

    @Test
    fun doesNotEvaluateWhenEitherTeamHasInsufficientHistory() {
        val target = event("target", "2026-12-10T18:00:00Z", "Home", "Away", "2", "1")
        val summary = MatchPredictionBacktest.evaluate(history().take(8) + target, "Футбол")
        assertEquals(0, summary.evaluatedMatches)
        assertNull(summary.accuracyPercent)
        assertEquals(summary.completedCandidates, summary.skippedMatches)
    }

    @Test
    fun hockeyBacktestUsesTwoWayWinnerProbabilities() {
        val target = event("target", "2026-12-10T18:00:00Z", "Home", "Away", "3", "2", sport = "Хоккей")
        val summary = MatchPredictionBacktest.evaluate(history("Хоккей") + target, "Хоккей")
        assertEquals(1, summary.evaluatedMatches)
        assertNotNull(summary.outcomeBrierScore)
    }

    @Test
    fun tennisIsNotIncludedInGoalModelBacktest() {
        val summary = MatchPredictionBacktest.evaluate(history("Теннис"), "Теннис")
        assertEquals(0, summary.evaluatedMatches)
        assertNull(summary.outcomeBrierScore)
    }

    @Test fun evaluatesIndependentLeaguesSeparatelyAndSkipsExtraTimeFootball() {
        val target = event("target","2026-12-10T18:00:00Z","Home","Away","2","1")
        val first = history()+target
        val second = first.map { it.copy(id="second-"+it.id, league="Other League") }
        val cup = target.copy(id="cup",status="AET",startTime="2026-12-11T18:00:00Z")
        val report = MatchPredictionBacktest.evaluate(first+second+cup,"Футбол")
        assertEquals(22,report.completedCandidates)
        assertEquals(2,report.evaluatedMatches)
    }
}
