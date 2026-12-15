package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchPredictionCalculatorTest {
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
            val day = (1 + index).toString().padStart(2, '0')
            events += event("home-$index", "2026-12-" + day + "T12:00:00Z", "Home", "H Opponent $index", "2", "1", sport = sport)
            events += event("away-$index", "2026-12-" + day + "T13:00:00Z", "A Opponent $index", "Away", "0", "2", sport = sport)
        }
        return events
    }

    private fun target(sport: String = "Футбол") =
        event("target", "2026-12-10T18:00:00Z", "Home", "Away", null, null, "NS", sport)

    @Test
    fun footballEstimateProducesThreeWayProbabilitiesAndMarkets() {
        val assessment = MatchPredictionCalculator.predict(target(), history())
        val prediction = assessment.prediction
        assertNotNull(prediction)
        assertEquals(100.0, prediction!!.homeWinPercent + prediction.drawPercent + prediction.awayWinPercent, 0.0001)
        assertEquals(2.5, prediction.totalLine, 0.0)
        assertTrue(prediction.overPercent in 0.0..100.0)
        assertTrue(prediction.homeMinusOnePointFivePercent in 0.0..100.0)
        assertEquals(5, assessment.homeSampleSize)
        assertEquals(5, assessment.awaySampleSize)
    }

    @Test
    fun duplicateProviderRowsDoNotInflateTeamHistory() {
        val base = history()
        val duplicate = event(
            "duplicate-home-4", "2026-12-05T14:00:00+02:00",
            "H Opponent 4", "Home", "1", "2"
        )
        val assessment = MatchPredictionCalculator.predict(target(), base + duplicate)
        assertNotNull(assessment.prediction)
        assertEquals(5, assessment.homeSampleSize)
        assertEquals(5, assessment.awaySampleSize)
    }

    @Test
    fun hockeyEstimateIsTwoWayAndUsesHockeyTotal() {
        val assessment = MatchPredictionCalculator.predict(target("Хоккей"), history("Хоккей"))
        val prediction = assessment.prediction
        assertNotNull(prediction)
        assertEquals(100.0, prediction!!.homeWinPercent + prediction.awayWinPercent, 0.0001)
        assertEquals(0.0, prediction.drawPercent, 0.0)
        assertEquals(5.5, prediction.totalLine, 0.0)
    }

    @Test
    fun insufficientHistoryDoesNotProduceAnEstimate() {
        val assessment = MatchPredictionCalculator.predict(target(), history().take(8))
        assertNull(assessment.prediction)
        assertEquals(4, assessment.homeSampleSize)
        assertEquals(4, assessment.awaySampleSize)
    }

    @Test
    fun onlyCompletedMatchesBeforeKickoffAreIncluded() {
        val events = history() + listOf(
            event("after", "2026-12-11T12:00:00Z", "Home", "Later", "9", "0"),
            event("live", "2026-12-09T12:00:00Z", "Away", "Live opponent", "9", "0", status = "LIVE"),
            event("bad", "2026-12-09T12:00:00Z", "Away", "Bad score", "x", "0")
        )
        val assessment = MatchPredictionCalculator.predict(target(), events)
        assertEquals(5, assessment.homeSampleSize)
        assertEquals(5, assessment.awaySampleSize)
    }

    @Test
    fun tennisIsNotGivenAGoalBasedPrediction() {
        val assessment = MatchPredictionCalculator.predict(target("Теннис"), history("Теннис"))
        assertNull(assessment.prediction)
    }

    @Test fun excludesOtherLeaguesSourcesAndExtraTimeFromFootballHistory() {
        val expected = MatchPredictionCalculator.predict(target(),history())
        val contaminated = history().map {
            it.copy(id = "foreign-" + it.id, league = "Other", homeScore = "9", awayScore = "0")
        } + history().map {
            it.copy(id = "source-" + it.id, source = "Other", homeScore = "9", awayScore = "0")
        } + history().map { it.copy(id = "cup-" + it.id, status = "AET", homeScore = "9") }
        assertEquals(expected,MatchPredictionCalculator.predict(target(),history()+contaminated))
        assertNull(MatchPredictionCalculator.predict(target(),contaminated).prediction)
    }

    @Test fun invalidDuplicateDoesNotHideValidScoreAndMissingIdentityGivesNoForecast() {
        val valid = history()
        val invalid = valid.first().copy(homeScore="-1")
        assertEquals(MatchPredictionCalculator.predict(target(),valid),
            MatchPredictionCalculator.predict(target(),listOf(invalid)+valid))
        for (invalidTarget in listOf(target().copy(source=""),target().copy(league=""),
            target().copy(awayName="Home"))) {
            assertNull(MatchPredictionCalculator.predict(invalidTarget,valid).prediction)
        }
    }

    @Test fun hockeyHistoryKeepsOvertimeButDoesNotBorrowOtherLeagues() {
        val base = history("Хоккей").map { it.copy(status="AOT") }
        val expected = MatchPredictionCalculator.predict(target("Хоккей"),base)
        assertNotNull(expected.prediction)
        assertEquals(expected,MatchPredictionCalculator.predict(target("Хоккей"),
            base + base.map { it.copy(id="other-"+it.id, league="Other",homeScore="12") }))
    }
}
