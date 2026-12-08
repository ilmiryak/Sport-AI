package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackendSportsDataSourceTest {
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
