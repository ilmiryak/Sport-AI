package com.example.sportai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsDataRepositoryTest {
    private class FakeSource(override val sourceName: String, private val result: FeedResult) : SportsDataSource {
        var invalidatedSport: String? = null
        override suspend fun load(sport: String): FeedResult = result
        override fun invalidateCache(sport: String) { invalidatedSport = sport }
    }

    private fun event(id: String, date: String) = SportEvent(id, "Футбол", "Test", "Home - Away", date, "Scheduled", "Home", "Away", null, null, "Test")

    @Test fun mergesProvidersAndRemovesDuplicateIds() = runBlocking {
        val a = FakeSource("Provider A", FeedResult(listOf(event("1", "2026-12-10"), event("2", "2026-12-12")), "Provider A", "10:00"))
        val b = FakeSource("Provider B", FeedResult(listOf(event("1", "2026-12-10"), event("3", "2026-12-11")), "Provider B", "10:01"))
        val result = SportsDataRepository(listOf(a, b)).load("Футбол")
        assertEquals(listOf("1", "3", "2"), result.events.map { it.id })
        assertEquals("Provider A + Provider B", result.source)
        assertNull(result.message)
    }

    @Test fun keepsAvailableEventsWhenOneProviderFails() = runBlocking {
        val a = FakeSource("Working", FeedResult(listOf(event("1", "2026-12-10")), "Working", "10:00"))
        val b = FakeSource("Unavailable", FeedResult(emptyList(), "Unavailable", "—", "Network error"))
        val result = SportsDataRepository(listOf(a, b)).load("Футбол")
        assertEquals(1, result.events.size)
        assertEquals("Unavailable: Network error", result.message)
    }

    @Test fun keepsSuccessfulProviderTimestampWhenBackendFails() = runBlocking {
        val espn = FakeSource("ESPN", FeedResult(listOf(event("1", "2026-12-10")), "ESPN", "2026-12-10T12:00:00Z"))
        val backend = FakeSource("Backend", FeedResult(emptyList(), "Backend", "—", "HTTP 503"))
        val result = SportsDataRepository(listOf(espn, backend)).load("Футбол")
        assertEquals("2026-12-10T12:00:00Z", result.updatedAt)
        assertEquals(1, result.events.size)
        assertEquals("Backend: HTTP 503", result.message)
    }

    @Test fun deduplicatesSameMatchWhenTimestampOffsetsDiffer() = runBlocking {
        val firstEvent = event("espn-1", "2026-12-10T18:00:00Z")
        val secondEvent = event("backend-2", "2026-12-10T20:00:00+02:00")
        val a = FakeSource("ESPN", FeedResult(listOf(firstEvent), "ESPN", "10:00"))
        val b = FakeSource("Backend", FeedResult(listOf(secondEvent), "Backend", "10:01"))
        val result = SportsDataRepository(listOf(a, b)).load("Футбол")
        assertEquals(1, result.events.size)
        assertEquals("espn-1", result.events.single().id)
    }

    @Test fun keepsBetBoomOddsWhenMergingDuplicateFromBackend() = runBlocking {
        val espnEvent = event("espn-1", "2026-12-10T18:00:00Z")
        val backendEvent = event("backend-2", "2026-12-10T18:00:00Z").copy(
            betBoomOddsJson = """{"isBettingActive":true,"markets":{}}""",
            tennisGamesScore = "6-4, 3-2"
        )
        val espn = FakeSource("ESPN", FeedResult(listOf(espnEvent), "ESPN", "10:00"))
        val backend = FakeSource("Backend", FeedResult(listOf(backendEvent), "Backend", "10:01"))

        val result = SportsDataRepository(listOf(espn, backend)).load("Футбол")

        assertEquals(1, result.events.size)
        assertEquals("espn-1", result.events.single().id)
        assertEquals(backendEvent.betBoomOddsJson, result.events.single().betBoomOddsJson)
        assertEquals("6-4, 3-2", result.events.single().tennisGamesScore)
    }

    @Test fun doesNotTransferSideSpecificOddsWhenProvidersReverseParticipants() = runBlocking {
        val espnEvent = event("espn-1", "2026-12-10T18:00:00Z")
        val reversedBackendEvent = espnEvent.copy(
            id = "backend-2",
            homeName = "Away",
            awayName = "Home",
            betBoomOddsJson = """{"isBettingActive":true,"markets":{}}"""
        )
        val espn = FakeSource("ESPN", FeedResult(listOf(espnEvent), "ESPN", "10:00"))
        val backend = FakeSource("Backend", FeedResult(listOf(reversedBackendEvent), "Backend", "10:01"))

        val result = SportsDataRepository(listOf(espn, backend)).load("Футбол")

        assertEquals(1, result.events.size)
        assertNull(result.events.single().betBoomOddsJson)
    }

    @Test fun invalidatesAllSourcesForSelectedSport() {
        val a = FakeSource("A", FeedResult(emptyList(), "A", "—"))
        val b = FakeSource("B", FeedResult(emptyList(), "B", "—"))
        SportsDataRepository(listOf(a, b)).invalidateCache("Хоккей")
        assertEquals("Хоккей", a.invalidatedSport)
        assertEquals("Хоккей", b.invalidatedSport)
    }
    @Test fun removesCrossProviderDuplicatesEvenWhenProviderIdsDiffer() = runBlocking {
        val first = FakeSource("ESPN", FeedResult(listOf(event("espn-1", "2026-12-10T18:00:00Z")), "ESPN", "10:00"))
        val second = FakeSource("Backend", FeedResult(listOf(event("sportapi-99", "2026-12-10T18:00:00Z")), "Backend", "10:01"))
        val result = SportsDataRepository(listOf(first, second)).load("Футбол")
        assertEquals(1, result.events.size)
        assertEquals("espn-1", result.events.single().id)
    }
}
