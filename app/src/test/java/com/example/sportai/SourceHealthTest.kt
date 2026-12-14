package com.example.sportai

import org.junit.Assert.*
import org.junit.Test

class SourceHealthTest {
    @Test fun distinguishesEventAccessFromOddsAuthorization() {
        val messages = feedIssues("SPORT MASTER AI Backend: Лента «Футбол» · HTTP 403.\nESPN Scoreboard: NHL: HTTP 429.")
        assertEquals(2,messages.size)
        assertTrue(messages[0].contains("Сервер событий · HTTP 403"))
        assertFalse(messages[0].contains("ключ"))
        assertTrue(messages[1].contains("ESPN · HTTP 429"))
        val text = describeDataHealth("""{"archive":"empty","archiveEnabled":false,"odds":{"state":"failed",
          "checkedAt":"2026-12-14T16:00:03.000Z","errors":["http_401","http_401","http_401"]}}""")
        assertTrue(text.contains("API-Sport.ru"))
        assertEquals(1,Regex("HTTP 401").findAll(text).count())
        assertTrue(text.contains("D1 · пуст"))
        assertFalse(text.contains("403"))
    }

    @Test fun neverEchoRawErrorBodies() {
        assertTrue(feedIssues(null).isEmpty())
        val issues = feedIssues("ESPN: private HTTP 403 HTTP 403")
        assertEquals(1,issues.size)
        assertFalse(issues.single().contains("private"))
        val summary = describeDataHealth("""{"odds":{"state":"failed","errors":["private","http_403","http_429"],"checkedAt":"private"}}""")
        assertTrue(summary.contains("403") && summary.contains("429"))
        assertFalse(summary.contains("private"))
    }

    @Test fun pendingRefreshDoesNotReusePreviousFailure() {
        val pending = describeDataHealth("""{"odds":{"state":"no_result","errors":["http_401"]}}""")
        assertFalse(pending.contains("401"))
        assertTrue(pending.contains("ещё не получен"))
        assertTrue(describeDataHealth("""{"odds":{"state":"stale"}}""").contains("устарели"))
        assertTrue(describeDataHealth("""{"odds":{"state":"not_configured"}}""").contains("не настроен"))
    }
}
