package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TennisPredictionCalculatorTest {
    private fun event(
        id: String, date: String, home: String, away: String,
        homeScore: String?, awayScore: String?, status: String = "completed",
        sport: String = "Теннис"
    ) = SportEvent(
        id, sport, "Тестовый турнир", "$home — $away", date, status,
        home, away, homeScore, awayScore, "test"
    )

    @Test
    fun requiresThreeEarlierMatchesForEachPlayer() {
        val history = listOf(
            event("1", "2026-01-01T10:00:00Z", "Alpha", "Beta", "2", "0"),
            event("2", "2026-01-02T10:00:00Z", "Alpha", "Gamma", "2", "1"),
            event("3", "2026-01-03T10:00:00Z", "Delta", "Omega", "2", "0"),
            event("4", "2026-01-04T10:00:00Z", "Delta", "Sigma", "2", "1")
        )
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", null, null, "scheduled")
        val result = TennisPredictionCalculator.predict(target, history)
        assertNull(result.prediction)
        assertEquals(2, result.homeSampleSize)
        assertEquals(2, result.awaySampleSize)
    }

    @Test
    fun strongerPriorResultsProduceHigherEloAndWinProbability() {
        val history = mutableListOf<SportEvent>()
        repeat(3) { index ->
            val day = (index + 1).toString().padStart(2, '0')
            history += event("a$index", "2026-01-${day}T10:00:00Z", "Alpha", "Rival $index", "2", "0")
            // Delta loses each prior match, so Alpha should have the higher rating.
            history += event("d$index", "2026-01-${day}T11:00:00Z", "Opponent $index", "Delta", "2", "0")
        }
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", null, null, "scheduled")
        val prediction = TennisPredictionCalculator.predict(target, history).prediction!!
        assertTrue(prediction.homeRating > prediction.awayRating)
        assertTrue(prediction.homeWinPercent > 50.0)
        assertEquals(100.0, prediction.homeWinPercent + prediction.awayWinPercent, 0.000001)
    }

    @Test
    fun futureMatchesAndTargetResultDoNotChangePrediction() {
        val history = mutableListOf<SportEvent>()
        repeat(3) { index ->
            val day = (index + 1).toString().padStart(2, '0')
            history += event("a$index", "2026-01-${day}T10:00:00Z", "Alpha", "Rival $index", "2", "0")
            history += event("d$index", "2026-01-${day}T11:00:00Z", "Delta", "Opponent $index", "2", "0")
        }
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", null, null, "scheduled")
        history += event("future", "2026-01-06T10:00:00Z", "Delta", "Alpha", "2", "0")
        history += target.copy(homeScore = "0", awayScore = "2", status = "completed")
        val baseline = TennisPredictionCalculator.predict(target, history.filterNot { it.id == "future" || it.id == "target" })
        val withFuture = TennisPredictionCalculator.predict(target, history)
        assertEquals(baseline.prediction!!.homeWinPercent, withFuture.prediction!!.homeWinPercent, 0.000001)
    }

    @Test
    fun ignoresEqualScoresAndNonCompletedMatches() {
        val history = listOf(
            event("1", "2026-01-01T10:00:00Z", "Alpha", "Beta", "1", "1"),
            event("2", "2026-01-02T10:00:00Z", "Alpha", "Gamma", "2", "0", "in progress"),
            event("3", "2026-01-03T10:00:00Z", "Delta", "Omega", "2", "0"),
            event("4", "2026-01-04T10:00:00Z", "Delta", "Sigma", "2", "1")
        )
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", null, null, "scheduled")
        val result = TennisPredictionCalculator.predict(target, history)
        assertNull(result.prediction)
        assertEquals(0, result.homeSampleSize)
        assertEquals(2, result.awaySampleSize)
    }

    @Test
    fun rejectsOtherSports() {
        val target = event("target", "2026-01-05T10:00:00Z", "Alpha", "Delta", null, null, "scheduled", "Футбол")
        val result = TennisPredictionCalculator.predict(target, emptyList())
        assertNull(result.prediction)
        assertEquals(0, result.homeSampleSize)
        assertEquals(0, result.awaySampleSize)
    }
}
