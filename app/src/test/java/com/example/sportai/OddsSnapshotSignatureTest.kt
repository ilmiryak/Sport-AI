package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OddsSnapshotSignatureTest {
    private fun odds(
        factor: Double = 1.8,
        updatedAt: Long? = 1_000L,
        suspended: Boolean = false
    ) = BetBoomOdds(
        updatedAt = updatedAt,
        isBettingActive = true,
        markets = listOf(
            BetBoomOddsMarket(
                key = "match_result",
                label = "Исход матча",
                status = null,
                suspended = suspended,
                selections = listOf(
                    BetBoomOddsSelection("П1", factor, emptyList()),
                    BetBoomOddsSelection("П2", 2.1, emptyList())
                )
            )
        )
    )

    @Test
    fun providerTimestampDoesNotCreateANewLineSignature() {
        assertEquals(
            oddsSnapshotSignature(odds(updatedAt = 1_000L)),
            oddsSnapshotSignature(odds(updatedAt = 9_000L))
        )
    }

    @Test
    fun changedPriceCreatesANewLineSignature() {
        assertNotEquals(
            oddsSnapshotSignature(odds(factor = 1.8)),
            oddsSnapshotSignature(odds(factor = 1.9))
        )
    }

    @Test
    fun marketSuspensionChangesTheSignature() {
        assertNotEquals(
            oddsSnapshotSignature(odds(suspended = false)),
            oddsSnapshotSignature(odds(suspended = true))
        )
    }

    @Test
    fun selectionAndLineOrderDoNotChangeTheSignature() {
        val first = odds().copy(
            markets = listOf(
                odds().markets.single().copy(
                    selections = listOf(
                        BetBoomOddsSelection(
                            "Тотал",
                            null,
                            listOf(BetBoomOddsLine(2.5, 1.9), BetBoomOddsLine(1.5, 1.7))
                        ),
                        BetBoomOddsSelection("П1", 1.8, emptyList())
                    )
                )
            )
        )
        val reordered = first.copy(
            markets = listOf(
                first.markets.single().copy(
                    selections = first.markets.single().selections.reversed().map { selection ->
                        selection.copy(lines = selection.lines.reversed())
                    }
                )
            )
        )

        assertEquals(oddsSnapshotSignature(first), oddsSnapshotSignature(reordered))
    }

    @Test
    fun olderProviderSnapshotIsRejectedWhenBothTimestampsAreKnown() {
        assertTrue(isOddsSnapshotOlderThanLatest(1_999L, 2_000L))
        assertFalse(isOddsSnapshotOlderThanLatest(2_000L, 2_000L))
        assertFalse(isOddsSnapshotOlderThanLatest(2_001L, 2_000L))
    }

    @Test
    fun missingProviderTimestampKeepsCompatibilityWithExistingFeeds() {
        assertFalse(isOddsSnapshotOlderThanLatest(null, 2_000L))
        assertFalse(isOddsSnapshotOlderThanLatest(1_000L, null))
        assertFalse(isOddsSnapshotOlderThanLatest(null, null))
    }

    @Test
    fun missingTimestampOnLatestSnapshotDoesNotEraseKnownProviderWatermark() {
        val watermark = latestKnownOddsProviderTimestamp(2_000L, null, 1_500L)
        assertEquals(2_000L, watermark)
        assertTrue(isOddsSnapshotOlderThanLatest(1_999L, watermark))
    }

    @Test
    fun noUsablePricesProducesNoSignature() {
        val noPrices = BetBoomOdds(
            updatedAt = 1_000L,
            isBettingActive = true,
            markets = listOf(
                BetBoomOddsMarket(
                    key = "empty",
                    label = "Пустой рынок",
                    status = null,
                    suspended = false,
                    selections = listOf(BetBoomOddsSelection("П1", null, emptyList()))
                )
            )
        )
        assertNull(oddsSnapshotSignature(noPrices))
    }

    @Test
    fun signatureIsSha256Hex() {
        val signature = oddsSnapshotSignature(odds())
        assertNotNull(signature)
        assertEquals(64, signature!!.length)
    }
}
