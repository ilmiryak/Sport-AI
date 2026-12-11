package com.example.sportai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsDataRepositoryTest {
    private class FakeSource(override val sourceName: String, private val result: FeedResult, override val isPrimary: Boolean = false) : SportsDataSource {
        var invalidatedSport: String? = null
        var loadCount: Int = 0
        override suspend fun load(sport: String): FeedResult { loadCount++; return result }
        override fun invalidateCache(sport: String) { invalidatedSport = sport }
    }

    private fun event(id: String, date: String) = SportEvent(id, "Футбол", "Test", "Home - Away", date, "Scheduled", "Home", "Away", null, null, "Test")

    @Test fun returnsPrimaryFeedWithoutWaitingForFallbackWhenUpcomingEventsExist() = runBlocking {
        val primaryEvent = event("backend-1", "2026-12-11T12:00:00Z")
        val primary = FakeSource("SPORT MASTER AI Backend", FeedResult(listOf(primaryEvent), "Backend", "12:00"), isPrimary = true)
        val fallback = FakeSource("ESPN", FeedResult(listOf(event("espn-1", "2026-12-12T12:00:00Z")), "ESPN", "12:01"))

        val result = SportsDataRepository(listOf(primary, fallback)).load("Футбол")

        assertEquals(listOf("backend-1"), result.events.map { it.id })
        assertEquals(0, fallback.loadCount)
        assertEquals("Backend", result.source)
    }

    @Test fun loadsFallbackWhenPrimaryFeedHasOnlyCompletedEvents() = runBlocking {
        val completed = event("backend-old", "2026-12-09T12:00:00Z").copy(status = "FT")
        val primary = FakeSource("SPORT MASTER AI Backend", FeedResult(listOf(completed), "Backend", "12:00"), isPrimary = true)
        val fallbackEvent = event("espn-next", "2026-12-11T12:00:00Z")
        val fallback = FakeSource("ESPN", FeedResult(listOf(fallbackEvent), "ESPN", "12:01"))

        val result = SportsDataRepository(listOf(primary, fallback)).load("Футбол")

        assertEquals(setOf("backend-old", "espn-next"), result.events.map { it.id }.toSet())
        assertEquals(1, fallback.loadCount)
    }

    @Test fun sortsEventsByActualInstantAcrossDifferentOffsets() = runBlocking {
        // 12:00 at +05:00 is 07:00 UTC and must precede 08:00 UTC,
        // even though its local timestamp string sorts after the UTC string.
        val laterInstant = event("utc-08", "2026-12-11T08:00:00Z")
        val earlierInstant = event("offset-12", "2026-12-11T12:00:00+05:00")
        val source = FakeSource("Provider", FeedResult(listOf(laterInstant, earlierInstant), "Provider", "12:00"))

        val result = SportsDataRepository(listOf(source)).load("Футбол")

        assertEquals(listOf("offset-12", "utc-08"), result.events.map { it.id })
    }

    @Test fun sortsUnknownEventTimesAfterValidInstants() = runBlocking {
        val unknown = event("unknown", "not-a-date")
        val known = event("known", "2026-12-11T08:00:00Z")
        val source = FakeSource("Provider", FeedResult(listOf(unknown, known), "Provider", "12:00"))

        val result = SportsDataRepository(listOf(source)).load("Футбол")

        assertEquals(listOf("known", "unknown"), result.events.map { it.id })
    }

    @Test fun sortsLocalHistoryByActualInstantAndKeepsUnknownTimesLast() {
        val utc = event("utc", "2026-12-11T08:00:00Z")
        val offset = event("offset", "2026-12-11T12:00:00+05:00")
        val unknown = event("unknown", "not-a-date")

        val result = sortEventsByStartTime(listOf(utc, unknown, offset), descending = true)

        assertEquals(listOf("utc", "offset", "unknown"), result.map { it.id })
    }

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

    @Test fun duplicateMatchKeepsNewerProviderOddsSnapshot() = runBlocking {
        val firstOdds = """{"updatedAt":2000,"markets":{}}"""
        val olderOdds = """{"updatedAt":1000,"markets":{}}"""
        val firstEvent = event("provider-a", "2026-12-10T18:00:00Z").copy(betBoomOddsJson = firstOdds)
        val secondEvent = event("provider-b", "2026-12-10T18:00:00Z").copy(betBoomOddsJson = olderOdds)
        val first = FakeSource("Provider A", FeedResult(listOf(firstEvent), "Provider A", "10:00"))
        val second = FakeSource("Provider B", FeedResult(listOf(secondEvent), "Provider B", "10:01"))

        val result = SportsDataRepository(listOf(first, second)).load("Футбол")

        assertEquals(firstOdds, result.events.single().betBoomOddsJson)
    }

    @Test fun duplicateMatchAcceptsNewerProviderOddsSnapshot() = runBlocking {
        val olderOdds = """{"updatedAt":1000,"markets":{}}"""
        val newerOdds = """{"updatedAt":3000,"markets":{}}"""
        val firstEvent = event("provider-a", "2026-12-10T18:00:00Z").copy(betBoomOddsJson = olderOdds)
        val secondEvent = event("provider-b", "2026-12-10T18:00:00Z").copy(betBoomOddsJson = newerOdds)
        val first = FakeSource("Provider A", FeedResult(listOf(firstEvent), "Provider A", "10:00"))
        val second = FakeSource("Provider B", FeedResult(listOf(secondEvent), "Provider B", "10:01"))

        val result = SportsDataRepository(listOf(first, second)).load("Футбол")

        assertEquals(newerOdds, result.events.single().betBoomOddsJson)
    }

    @Test fun fillsBlankScoresFromAnotherProvider() = runBlocking {
        val incomplete = event("espn-1", "2026-12-10T18:00:00Z").copy(
            homeScore = "",
            awayScore = "",
            tennisGamesScore = ""
        )
        val complete = event("backend-2", "2026-12-10T18:00:00Z").copy(
            homeScore = "2",
            awayScore = "1",
            tennisGamesScore = "6-4, 3-6, 6-2"
        )
        val first = FakeSource("ESPN", FeedResult(listOf(incomplete), "ESPN", "10:00"))
        val second = FakeSource("Backend", FeedResult(listOf(complete), "Backend", "10:01"))

        val result = SportsDataRepository(listOf(first, second)).load("Футбол")

        assertEquals(1, result.events.size)
        assertEquals("2", result.events.single().homeScore)
        assertEquals("1", result.events.single().awayScore)
        assertEquals("6-4, 3-6, 6-2", result.events.single().tennisGamesScore)
    }

    @Test fun preservesExistingNonblankScoresWhenIncomingProviderIsBlank() = runBlocking {
        val complete = event("espn-1", "2026-12-10T18:00:00Z").copy(
            homeScore = "3",
            awayScore = "0",
            tennisGamesScore = "6-2, 6-4"
        )
        val incomplete = event("backend-2", "2026-12-10T18:00:00Z").copy(
            homeScore = "",
            awayScore = "",
            tennisGamesScore = ""
        )
        val first = FakeSource("ESPN", FeedResult(listOf(complete), "ESPN", "10:00"))
        val second = FakeSource("Backend", FeedResult(listOf(incomplete), "Backend", "10:01"))

        val result = SportsDataRepository(listOf(first, second)).load("Футбол")

        assertEquals("3", result.events.single().homeScore)
        assertEquals("0", result.events.single().awayScore)
        assertEquals("6-2, 6-4", result.events.single().tennisGamesScore)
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


    @Test fun swapsTeamScoresWhenDuplicateProviderReversesParticipants() = runBlocking {
        val firstEvent = event("espn-1", "2026-12-10T18:00:00Z")
        val reversedBackendEvent = firstEvent.copy(
            id = "backend-2",
            homeName = "Away",
            awayName = "Home",
            homeScore = "1",
            awayScore = "3",
            tennisGamesScore = "4-6, 2-6",
            betBoomOddsJson = """{"isBettingActive":true,"markets":{}}"""
        )
        val first = FakeSource("ESPN", FeedResult(listOf(firstEvent), "ESPN", "10:00"))
        val second = FakeSource("Backend", FeedResult(listOf(reversedBackendEvent), "Backend", "10:01"))

        val result = SportsDataRepository(listOf(first, second)).load("Футбол")

        assertEquals(1, result.events.size)
        assertEquals("Home", result.events.single().homeName)
        assertEquals("Away", result.events.single().awayName)
        assertEquals("3", result.events.single().homeScore)
        assertEquals("1", result.events.single().awayScore)
        assertNull(result.events.single().tennisGamesScore)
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
