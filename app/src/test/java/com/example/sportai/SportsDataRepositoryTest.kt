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

    @Test fun backendMatchWinsDeduplicationWhenTimestampsHaveDifferentOffsets() = runBlocking {
        val backendEvent = event("backend-2", "2026-12-10T20:00:00+02:00")
        val espnEvent = event("espn-1", "2026-12-10T18:00:00Z")
        val backend = FakeSource("Backend", FeedResult(listOf(backendEvent), "Backend", "10:01"))
        val espn = FakeSource("ESPN", FeedResult(listOf(espnEvent), "ESPN", "10:00"))
        val result = SportsDataRepository(listOf(backend, espn)).load("Футбол")
        assertEquals(1, result.events.size)
        assertEquals("backend-2", result.events.single().id)
    }

    @Test fun invalidatesAllSourcesForSelectedSport() {
        val a = FakeSource("A", FeedResult(emptyList(), "A", "—"))
        val b = FakeSource("B", FeedResult(emptyList(), "B", "—"))
        SportsDataRepository(listOf(a, b)).invalidateCache("Хоккей")
        assertEquals("Хоккей", a.invalidatedSport)
        assertEquals("Хоккей", b.invalidatedSport)
    }
    @Test fun backendEventWinsCrossProviderDeduplicationEvenWhenProviderIdsDiffer() = runBlocking {
        val backend = FakeSource("Backend", FeedResult(listOf(event("sportapi-99", "2026-12-10T18:00:00Z")), "Backend", "10:01"))
        val espn = FakeSource("ESPN", FeedResult(listOf(event("espn-1", "2026-12-10T18:00:00Z")), "ESPN", "10:00"))
        val result = SportsDataRepository(listOf(backend, espn)).load("Футбол")
        assertEquals(1, result.events.size)
        assertEquals("sportapi-99", result.events.single().id)
    }
}
