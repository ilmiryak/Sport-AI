package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Test

class PersistedEventMergeTest {
    private fun event(
        status: String,
        homeScore: String? = null,
        awayScore: String? = null,
        odds: String? = null,
        tennisScore: String? = null
    ) = SportEvent(
        id = "match-1",
        sport = "Футбол",
        league = "Test League",
        name = "Home — Away",
        startTime = "2026-12-10T18:00:00Z",
        status = status,
        homeName = "Home",
        awayName = "Away",
        homeScore = homeScore,
        awayScore = awayScore,
        source = "Test",
        betBoomOddsJson = odds,
        tennisGamesScore = tennisScore
    )

    @Test
    fun laterScheduledSnapshotDoesNotEraseSavedFinalResult() {
        val saved = event("FT", "2", "1")
        val incoming = event("В расписании")

        val merged = mergePersistedEvent(saved, incoming)

        assertEquals("FT", merged.status)
        assertEquals("2", merged.homeScore)
        assertEquals("1", merged.awayScore)
    }

    @Test
    fun regressedLiveSnapshotCannotOverwriteCompletedScore() {
        val saved = event("FT", "2", "1", odds = """{"markets":{"saved":true}}""")
        val incoming = event("LIVE", "1", "0", odds = """{"markets":{"live":true}}""")

        val merged = mergePersistedEvent(saved, incoming)

        assertEquals("FT", merged.status)
        assertEquals("2", merged.homeScore)
        assertEquals("1", merged.awayScore)
        assertEquals(saved.betBoomOddsJson, merged.betBoomOddsJson)
    }

    @Test
    fun missingOptionalFieldsDoNotErasePreviouslySavedDetails() {
        val saved = event(
            status = "LIVE",
            homeScore = "1",
            awayScore = "0",
            odds = """{"markets":{}}""",
            tennisScore = "6-4, 3-2"
        )
        val incoming = event(status = "LIVE", homeScore = "2")

        val merged = mergePersistedEvent(saved, incoming)

        assertEquals("2", merged.homeScore)
        assertEquals("0", merged.awayScore)
        assertEquals(saved.betBoomOddsJson, merged.betBoomOddsJson)
        assertEquals("6-4, 3-2", merged.tennisGamesScore)
    }

    @Test
    fun newerCompletedSnapshotCanUpdateFinalScore() {
        val saved = event("FT", "1", "0")
        val incoming = event("FT", "2", "0")

        val merged = mergePersistedEvent(saved, incoming)

        assertEquals("FT", merged.status)
        assertEquals("2", merged.homeScore)
        assertEquals("0", merged.awayScore)
    }

    @Test
    fun blankIncomingMetadataDoesNotEraseSavedMatchIdentity() {
        val saved = event("LIVE", homeScore = "1", awayScore = "0")
        val incoming = event("LIVE", homeScore = "2").copy(
            league = "",
            name = "",
            startTime = "",
            status = "",
            homeName = "",
            awayName = "",
            source = ""
        )

        val merged = mergePersistedEvent(saved, incoming)

        assertEquals(saved.league, merged.league)
        assertEquals(saved.name, merged.name)
        assertEquals(saved.startTime, merged.startTime)
        assertEquals(saved.status, merged.status)
        assertEquals(saved.homeName, merged.homeName)
        assertEquals(saved.awayName, merged.awayName)
        assertEquals(saved.source, merged.source)
        assertEquals("2", merged.homeScore)
    }

    @Test
    fun olderOddsSnapshotCannotReplaceNewerSavedOdds() {
        val savedOdds = """{"updatedAt":2000,"markets":{}}"""
        val olderOdds = """{"updatedAt":1000,"markets":{}}"""

        val merged = mergePersistedEvent(event("LIVE", odds = savedOdds), event("LIVE", odds = olderOdds))

        assertEquals(savedOdds, merged.betBoomOddsJson)
    }

    @Test
    fun newerOddsSnapshotReplacesOlderSavedOdds() {
        val savedOdds = """{"updatedAt":1000,"markets":{}}"""
        val newerOdds = """{"updatedAt":3000,"markets":{}}"""

        val merged = mergePersistedEvent(event("LIVE", odds = savedOdds), event("LIVE", odds = newerOdds))

        assertEquals(newerOdds, merged.betBoomOddsJson)
    }

    @Test
    fun untimestampedOddsCannotEraseKnownSavedTimestamp() {
        val savedOdds = """{"updatedAt":2000,"markets":{}}"""
        val untimestampedOdds = """{"markets":{}}"""

        val merged = mergePersistedEvent(event("LIVE", odds = savedOdds), event("LIVE", odds = untimestampedOdds))

        assertEquals(savedOdds, merged.betBoomOddsJson)
    }

    @Test
    fun firstSnapshotIsStoredUnchanged() {
        val incoming = event("FT", "3", "2")

        assertEquals(incoming, mergePersistedEvent(null, incoming))
    }
}
