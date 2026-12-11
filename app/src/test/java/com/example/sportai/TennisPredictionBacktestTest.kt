package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TennisPredictionBacktestTest {
    private fun event(
        id: String, date: String, home: String, away: String,
        homeScore: String?, awayScore: String?, status: String = "completed"
    ) = SportEvent(
        id = id,
        sport = "Теннис",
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

    private fun priorHistory(): List<SportEvent> {
        val history = mutableListOf<SportEvent>()
        repeat(3) { index ->
            val day = (index + 1).toString().padStart(2, '0')
            history += event("a$index", "2026-01-${day}T10:00:00Z", "Alpha", "Rival $index", "2", "0")
            history += event("d$index", "2026-01-${day}T11:00:00Z", "Opponent $index", "Delta", "2", "0")
        }
        return history
    }

    @Test
    fun evaluatesCompletedTargetUsingOnlyEarlierHistory() {
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", "2", "0")
        val summary = TennisPredictionBacktest.evaluate(priorHistory() + target)
        assertEquals(7, summary.completedCandidates)
        assertEquals(1, summary.evaluatedMatches)
        assertEquals(6, summary.skippedMatches)
        assertEquals(1, summary.correctPredictions)
        assertEquals(100.0, summary.accuracyPercent!!, 0.000001)
        assertTrue(summary.brierScore!! in 0.0..1.0)
        assertEquals(0.25, summary.baselineBrierScore!!, 0.000001)
        assertTrue(summary.brierScore!! < summary.baselineBrierScore!!)
    }

    @Test
    fun duplicateProviderRowsForSameMatchAreCountedOnce() {
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", "2", "0")
        // Same instant expressed with another UTC offset and reversed players.
        val duplicate = event("duplicate", "2026-01-05T12:00:00+02:00", "Delta", "Alpha", "0", "2")
        val summary = TennisPredictionBacktest.evaluate(priorHistory() + target + duplicate)
        assertEquals(7, summary.completedCandidates)
        assertEquals(1, summary.evaluatedMatches)
        assertEquals(6, summary.skippedMatches)
        assertEquals(1, summary.correctPredictions)
    }

    @Test
    fun skipsMatchesWithoutEnoughPriorHistory() {
        val target = event("target", "2026-01-02T10:00:00Z", "Alpha", "Delta", "2", "0")
        val summary = TennisPredictionBacktest.evaluate(listOf(
            event("one", "2026-01-01T10:00:00Z", "Alpha", "Beta", "2", "0"),
            target
        ))
        assertEquals(2, summary.completedCandidates)
        assertEquals(0, summary.evaluatedMatches)
        assertEquals(2, summary.skippedMatches)
        assertNull(summary.accuracyPercent)
        assertNull(summary.brierScore)
        assertNull(summary.baselineBrierScore)
    }

    @Test
    fun futureResultsDoNotChangeEarlierBacktestPrediction() {
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", "2", "0")
        val future = event("future", "2026-01-06T10:00:00Z", "Future Player A", "Future Player B", "2", "0")
        val baseline = TennisPredictionBacktest.evaluate(priorHistory() + target)
        val withFuture = TennisPredictionBacktest.evaluate(priorHistory() + target + future)
        assertEquals(baseline.accuracyPercent!!, withFuture.accuracyPercent!!, 0.000001)
        assertEquals(baseline.brierScore!!, withFuture.brierScore!!, 0.000001)
        assertEquals(baseline.evaluatedMatches, withFuture.evaluatedMatches)
        assertEquals(baseline.skippedMatches + 1, withFuture.skippedMatches)
    }

    @Test
    fun ignoresOtherSportsAndInvalidScores() {
        val football = SportEvent(
            id = "football", sport = "Футбол", league = "Test", name = "A — B",
            startTime = "2026-01-05T10:00:00Z", status = "FT",
            homeName = "A", awayName = "B", homeScore = "2", awayScore = "0", source = "test"
        )
        val invalid = event("invalid", "2026-01-05T11:00:00Z", "Alpha", "Delta", "1", "1")
        val summary = TennisPredictionBacktest.evaluate(listOf(football, invalid))
        assertEquals(0, summary.completedCandidates)
        assertEquals(0, summary.evaluatedMatches)
        assertNull(summary.brierScore)
    }
}
