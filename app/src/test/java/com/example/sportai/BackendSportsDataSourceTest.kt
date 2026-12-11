package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackendSportsDataSourceTest {
    @Test fun extractsUsefulBackendHttpErrorDetails() {
        assertEquals("storage_not_configured", backendHttpErrorDetail("""{"error":"storage_not_configured"}"""))
        assertEquals("Service temporarily unavailable", backendHttpErrorDetail("<html><body>Service temporarily unavailable</body></html>"))
        assertNull(backendHttpErrorDetail(""))
        assertNull(backendHttpErrorDetail("   "))
    }

    @Test fun parsesNormalizedBackendEvents() {
        val payload = """
            {
              "source": "SportAPI.ai",
              "updatedAt": "2026-12-08T12:00:00Z",
              "message": null,
              "events": [{
                "id": "sportapi-football-12",
                "sport": "Футбол",
                "league": "Premier League",
                "name": "Arsenal — Leeds",
                "startTime": "2026-12-08T19:00:00Z",
                "status": "FT",
                "homeName": "Arsenal",
                "awayName": "Leeds",
                "homeScore": "2",
                "awayScore": "1",
                "source": "SportAPI.ai"
              }]
            }
        """.trimIndent()
        val result = parseBackendFeed(payload, "Футбол")
        assertEquals("SportAPI.ai", result.source)
        assertEquals("Arsenal", result.events.single().homeName)
        assertEquals("2", result.events.single().homeScore)
        assertEquals("2026-12-08T12:00:00Z", result.updatedAt)
        assertNull(result.message)
    }

    @Test fun parsesBetBoomOddsAndArgumentLines() {
        val payload = """
            {
              "events": [{
                "id": "match-1",
                "homeName": "Arsenal",
                "awayName": "Leeds",
                "betBoomOdds": {
                  "updatedAt": 1796925600000,
                  "isBettingActive": true,
                  "markets": {
                    "match_result": {
                      "name": {"ru": "Исход матча"},
                      "status": "open",
                      "stakes": {
                        "home_win": {"name": {"ru": "П1"}, "factor": 1.85},
                        "draw": {"name": {"ru": "Ничья"}, "factor": 3.40}
                      },
                      "stakeKeys": ["home_win", "draw"]
                    },
                    "total_goals": {
                      "name": {"ru": "Тотал"},
                      "status": "suspended",
                      "hasArgument": true,
                      "stakes": {
                        "over": {
                          "name": {"ru": "Больше"},
                          "lines": [{"argument": 2.5, "factor": 1.95}]
                        }
                      },
                      "stakeKeys": ["over"]
                    }
                  }
                }
              }]
            }
        """.trimIndent()
        val event = parseBackendFeed(payload, "Футбол").events.single()
        val odds = parseBetBoomOdds(event.betBoomOddsJson)
        assertEquals(true, odds?.isBettingActive)
        assertEquals("Исход матча", odds?.markets?.first()?.label)
        assertEquals(1.85, odds?.markets?.first()?.selections?.first()?.factor ?: 0.0, 0.001)
        assertEquals(2.5, odds?.markets?.last()?.selections?.first()?.lines?.first()?.argument ?: 0.0, 0.001)
        assertEquals(true, odds?.markets?.firstOrNull { it.key == "total_goals" }?.suspended)
        val oddsUpdatedAt = odds?.updatedAt
        assertEquals(true, isBetBoomOddsFresh(oddsUpdatedAt, 1796925600000L))
        assertEquals(false, isBetBoomOddsFresh(oddsUpdatedAt, 1796925600000L + 3 * 60 * 60 * 1000L + 1L))
        assertEquals(false, isBetBoomOddsFresh(null, 1796925600000L))

        val closed = parseBetBoomOdds(
            """{"isBettingActive":false,"markets":{"match_result":{"status":"open","stakes":{},"stakeKeys":[]}}}"""
        )
        assertEquals(false, closed?.isBettingActive)
    }

    @Test fun appliesFeedLevelBetBoomTimestampToOdds() {
        val payload = """
            {
              "oddsUpdatedAt": "2026-12-10T11:06:56.657Z",
              "events": [{
                "id": "match-1",
                "homeName": "Seattle Kraken",
                "awayName": "Washington Capitals",
                "betBoomOdds": {
                  "isBettingActive": true,
                  "markets": {
                    "match_result": {
                      "name": {"ru": "Исход матча"},
                      "status": "open",
                      "stakes": {
                        "home_win": {"name": {"ru": "П1"}, "factor": 1.85}
                      },
                      "stakeKeys": ["home_win"]
                    }
                  }
                }
              }]
            }
        """.trimIndent()

        val event = parseBackendFeed(payload, "Хоккей").events.single()
        val odds = parseBetBoomOdds(event.betBoomOddsJson)

        assertEquals(1796900816657L, odds?.updatedAt)
        assertEquals(true, isBetBoomOddsFresh(odds?.updatedAt, 1796900816657L))
        assertEquals(true, odds?.isBettingActive)
    }

    @Test fun parsesOddsTimestampsWithColonTimezoneOffsets() {
        val utc = """{"oddsUpdatedAt":"2026-12-10T11:06:56.657Z","events":[{"id":"utc","homeName":"A","awayName":"B","betBoomOdds":{"markets":{}}}]}"""
        val plusFiveThirty = """{"oddsUpdatedAt":"2026-12-10T16:36:56.657+05:30","events":[{"id":"offset","homeName":"A","awayName":"B","betBoomOdds":{"markets":{}}}]}"""
        val plusTwo = """{"oddsUpdatedAt":"2026-12-10T13:06:56.657+02:00","events":[{"id":"offset-two","homeName":"A","awayName":"B","betBoomOdds":{"markets":{}}}]}"""

        val expected = 1796900816657L
        assertEquals(expected, parseBetBoomOdds(parseBackendFeed(utc, "Футбол").events.single().betBoomOddsJson)?.updatedAt)
        assertEquals(expected, parseBetBoomOdds(parseBackendFeed(plusFiveThirty, "Футбол").events.single().betBoomOddsJson)?.updatedAt)
        assertEquals(expected, parseBetBoomOdds(parseBackendFeed(plusTwo, "Футбол").events.single().betBoomOddsJson)?.updatedAt)
    }

    @Test fun ignoresMalformedFeedLevelOddsTimestamp() {
        val payload = """{"oddsUpdatedAt":"2026-12-10T11:06:56.657Z-extra","events":[{"id":"bad-time","homeName":"A","awayName":"B","betBoomOdds":{"markets":{}}}]}"""
        val event = parseBackendFeed(payload, "Футбол").events.single()
        assertNull(parseBetBoomOdds(event.betBoomOddsJson)?.updatedAt)
    }

    @Test fun parsesTennisSetAndPerSetGameScores() {
        val payload = """
            {"events":[{
              "id":"tennis-1",
              "sport":"Теннис",
              "homeName":"Player A",
              "awayName":"Player B",
              "homeScore":"1",
              "awayScore":"0",
              "tennisGamesScore":"6-4, 3-2"
            }]}
        """.trimIndent()
        val event = parseBackendFeed(payload, "Теннис").events.single()
        assertEquals("1", event.homeScore)
        assertEquals("0", event.awayScore)
        assertEquals("6-4, 3-2", event.tennisGamesScore)
    }

    @Test fun missingScoresRemainNullAndIncompleteRowsAreIgnored() {
        val payload = """
            {"events":[
              {"id":"1","sport":"Теннис","homeName":"Player A","awayName":"Player B"},
              {"id":"2","sport":"Теннис","homeName":"Only one player"}
            ]}
        """.trimIndent()
        val result = parseBackendFeed(payload, "Теннис")
        assertEquals(1, result.events.size)
        assertNull(result.events.single().homeScore)
        assertNull(result.events.single().awayScore)
    }
}
