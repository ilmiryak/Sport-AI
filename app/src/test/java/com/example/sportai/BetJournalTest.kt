package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BetJournalTest {
    private fun bet(
        status: BetStatus,
        odds: Double = 2.5,
        stake: Double = 100.0
    ) = BetRecord(
        eventId = "event-1",
        eventStartTime = "2026-12-11T18:00:00Z",
        sport = "Футбол",
        league = "Test League",
        homeName = "Home",
        awayName = "Away",
        market = "Исход",
        selection = "П1",
        odds = odds,
        stake = stake,
        status = status
    )

    @Test
    fun winningBetReturnsNetProfitNotPayout() {
        assertEquals(150.0, bet(BetStatus.WON).profitOrNull()!!, 0.0001)
    }

    @Test
    fun losingBetReturnsNegativeStake() {
        assertEquals(-100.0, bet(BetStatus.LOST).profitOrNull()!!, 0.0001)
    }

    @Test
    fun voidBetHasZeroProfitAndIsExcludedFromRoiTurnover() {
        assertEquals(0.0, bet(BetStatus.VOID).profitOrNull()!!, 0.0001)
        val bets = listOf(bet(BetStatus.WON), bet(BetStatus.VOID))
        assertEquals(150.0, calculateJournalProfit(bets), 0.0001)
        assertEquals(150.0, calculateJournalRoiPercent(bets), 0.0001)
    }

    @Test
    fun openBetDoesNotAffectProfitOrRoi() {
        val open = bet(BetStatus.OPEN, odds = 3.0, stake = 500.0)
        assertNull(open.profitOrNull())
        assertEquals(0.0, calculateJournalProfit(listOf(open)), 0.0001)
        assertEquals(0.0, calculateJournalRoiPercent(listOf(open)), 0.0001)
    }

    @Test
    fun roiUsesSettledWinningAndLosingStake() {
        val bets = listOf(
            bet(BetStatus.WON, odds = 2.0, stake = 100.0),
            bet(BetStatus.LOST, odds = 2.0, stake = 50.0)
        )
        assertEquals(33.3333, calculateJournalRoiPercent(bets), 0.001)
    }
}
