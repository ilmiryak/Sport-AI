package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BetJournalTest {
    private fun bet(
        status: BetStatus,
        odds: Double = 2.5,
        stake: Double = 100.0,
        sport: String = "Футбол",
        market: String = "Исход"
    ) = BetRecord(
        eventId = "event-1",
        eventStartTime = "2026-12-11T18:00:00Z",
        sport = sport,
        league = "Test League",
        homeName = "Home",
        awayName = "Away",
        market = market,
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
    fun groupsSettledPerformanceBySportAndMarket() {
        val bets = listOf(
            bet(BetStatus.WON, odds = 2.0, stake = 100.0),
            bet(BetStatus.LOST, odds = 2.0, stake = 50.0),
            bet(BetStatus.VOID, stake = 25.0),
            bet(BetStatus.OPEN, stake = 500.0),
            bet(BetStatus.WON, odds = 3.0, stake = 50.0, sport = "Хоккей", market = "Тотал")
        )

        val result = calculateJournalMarketPerformance(bets)

        assertEquals(2, result.size)
        val football = result[0]
        assertEquals("Футбол", football.sport)
        assertEquals("Исход", football.market)
        assertEquals(3, football.settledBets)
        assertEquals(1, football.wins)
        assertEquals(1, football.losses)
        assertEquals(1, football.voids)
        assertEquals(150.0, football.turnover, 0.0001)
        assertEquals(50.0, football.profit, 0.0001)
        assertEquals(33.3333, football.roiPercent, 0.001)

        val hockey = result[1]
        assertEquals("Хоккей", hockey.sport)
        assertEquals("Тотал", hockey.market)
        assertEquals(1, hockey.settledBets)
        assertEquals(50.0, hockey.turnover, 0.0001)
        assertEquals(100.0, hockey.profit, 0.0001)
        assertEquals(200.0, hockey.roiPercent, 0.0001)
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
