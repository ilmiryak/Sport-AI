package com.example.sportai

import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class FootballEloTest {
    @Test fun archiveMatchesIndependentPythonReplay() {
        val reports = File("src/main/assets/football-elo.txt").bufferedReader().use { FootballElo.evaluate(it) }
        val all = reports.single { it.league == "all" }
        assertEquals(24, all.seasons)
        assertEquals(8602, all.games)
        assertEquals(7423, all.tested)
        assertEquals(1.0313429160779, all.oldLoss, 1e-10)
        assertEquals(0.6190194467736427, all.oldBrier, 1e-10)
        assertEquals(1.079023150237373, all.referenceLoss, 1e-10)
        assertEquals(0.6532020797117654, all.referenceBrier, 1e-10)
        assertEquals(7, reports.size)
        assertEquals(all.tested,reports.drop(1).filterNot { it.league == "validation" }.sumOf { it.tested })
        assertEquals(1.0138120351730282, all.loss, 1e-10)
        assertEquals(0.6065511142647216, all.brier, 1e-10)
        val validation = reports.single { it.league == "validation" }
        assertEquals(2692, validation.tested)
        assertEquals(1401, validation.hits)
        assertEquals(1346, validation.oldHits)
        assertEquals(1.0035030795043554, validation.loss, 1e-10)
        assertEquals(0.5997303259116099, validation.brier, 1e-10)
        assertEquals(1.0249260084645895, validation.oldLoss, 1e-10)
        assertEquals(0.614611077345367, validation.oldBrier, 1e-10)
    }

    private val now = Instant.parse("2026-10-10T12:00:00Z").toEpochMilli()
    private val target = SportEvent("target","Футбол","Italian Serie A","A - B",
        "2026-10-10T19:00:00Z","Scheduled","A","B",null,null,"SportAPI.ai")
    private val games = (1..5).flatMap { day ->
        listOf("A","B").map { club ->
            target.copy(id=club+day,homeName=club,awayName="Other"+club+day,
                startTime="2026-10-0${day}T12:00:00Z",status="FT",
                homeScore=if (club=="A") "2" else "0",awayScore="1")
        }
    }

    @Test fun eligibilityAndLeakage() {
        fun predict(rows: List<SportEvent>) = FootballElo.upcoming(target,rows,now)
        val result = requireNotNull(predict(games))
        assertEquals(1.0,result.probabilities.sum(),1e-12)
        assertTrue(result.probabilities[0] > result.probabilities[2])
        assertEquals(result,predict(games.reversed()+games))
        val partial = games.dropLast(1)
        assertNull(predict(partial))
        val last = games.last()
        for (invalid in listOf(last.copy(source="ESPN"), last.copy(league="Other"),
            last.copy(status="LIVE"),last.copy(status="AET"),last.copy(homeScore=null),
            last.copy(startTime="2026-10-10T09:00:00Z"),last.copy(startTime="2026-10-11T09:00:00Z"),
            last.copy(startTime="2026-06-30T12:00:00Z"))) {
            assertNull(predict(partial+invalid))
        }
        assertNull(predict(games+last.copy(homeScore="3")))
        assertNull(FootballElo.upcoming(target.copy(status="FT"),games,now))
    }

    @Test fun ambiguousLeagueNameIsProviderScoped() {
        fun predict(source: String): FootballElo.Estimate? {
            fun adapt(e: SportEvent) = e.copy(league="Premier League", source=source)
            return FootballElo.upcoming(adapt(target),games.map { adapt(it) },now)
        }
        assertNotNull(predict("SportAPI.ai"))
        assertNull(predict("Other"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectIncompleteSeason() {
        FootballElo.evaluate(("2023-24|en|" + (1..20).joinToString("|")).reader())
    }
}
