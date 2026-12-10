package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EspnTennisParserTest {
    @Test
    fun parsesGroupedTournamentMatches() {
        val payload = """
            {"events":[{"id":"865-2026","name":"Next Gen ATP Finals",
              "groupings":[{"grouping":{"displayName":"Men's Singles"},"competitions":[{
                "id":"187758","date":"2026-12-09T13:00Z",
                "status":{"type":{"shortDetail":"Wed, Dec 9"}},
                "competitors":[
                  {"homeAway":"away","order":2,"athlete":{"displayName":"Pierluigi Basile"},"score":"0"},
                  {"homeAway":"home","order":1,"athlete":{"displayName":"Moise Kouame"},"score":"0"}
                ]
              }]}]}]}
        """.trimIndent()
        val event = parseEspnTennisScoreboard(payload, "ATP").single()
        assertEquals("187758", event.id)
        assertEquals("Теннис", event.sport)
        assertEquals("Next Gen ATP Finals · Men's Singles", event.league)
        assertEquals("Moise Kouame", event.homeName)
        assertEquals("Pierluigi Basile", event.awayName)
        assertEquals("0", event.homeScore)
        assertEquals("2026-12-09T13:00Z", event.startTime)
    }

    @Test
    fun supportsFlatShapeAndMissingScores() {
        val payload = """
            {"events":[{"id":"event-2","name":"ATP event","competitions":[{
              "id":"match-2","competitors":[
                {"homeAway":"home","athlete":{"fullName":"Player One"}},
                {"homeAway":"away","athlete":{"fullName":"Player Two"}}
              ]
            }]}]}
        """.trimIndent()
        val event = parseEspnTennisScoreboard(payload, "ATP").single()
        assertEquals("Player One", event.homeName)
        assertEquals("Player Two", event.awayName)
        assertNull(event.homeScore)
        assertNull(event.awayScore)
    }
    @Test
    fun parsesEspnSetLinescoresAndTiebreaksWhenCompetitorScoreIsAbsent() {
        val payload = """
            {"events":[{"id":"tournament-1","name":"ATP Test",
              "groupings":[{"grouping":{"displayName":"Men's Singles"},"competitions":[{
                "id":"live-match-1","date":"2026-12-10T12:00Z",
                "status":{"type":{"shortDetail":"Set 2"}},
                "competitors":[
                  {"homeAway":"home","athlete":{"displayName":"Player One"},
                   "linescores":[{"value":6},{"value":7,"tiebreak":7}]},
                  {"homeAway":"away","athlete":{"displayName":"Player Two"},
                   "linescores":[{"value":4},{"value":6,"tiebreak":5}]}
                ]
              }]}]}]}
        """.trimIndent()

        val event = parseEspnTennisScoreboard(payload, "ATP").single()
        assertEquals("2", event.homeScore)
        assertEquals("0", event.awayScore)
        assertEquals("6-4, 7-6 (7-5)", event.tennisGamesScore)
    }

}
