package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class MarketProbabilityCalculatorTest {
    @Test
    fun normalizesThreeWayResultProbabilitiesAndReportsOverround() {
        val market = BetBoomOddsMarket(
            key = "result",
            label = "Исход",
            status = "open",
            suspended = false,
            selections = listOf(
                BetBoomOddsSelection("П1", 2.0, emptyList()),
                BetBoomOddsSelection("X", 3.0, emptyList()),
                BetBoomOddsSelection("П2", 4.0, emptyList())
            )
        )

        val result = MarketProbabilityCalculator.calculate(market)
        assertEquals(3, result.selections.size)
        assertEquals(100.0, result.selections.sumOf { it.probabilityPercent }, 0.0001)
        assertEquals(46.1538, result.selections[0].probabilityPercent, 0.001)
        assertEquals(30.7692, result.selections[1].probabilityPercent, 0.001)
        assertEquals(23.0769, result.selections[2].probabilityPercent, 0.001)
        assertEquals(8.3333, result.overroundPercent!!, 0.001)
        assertTrue(result.lines.isEmpty())
    }

    @Test
    fun doesNotNormalizeAnIncompleteOutcomeSetOrReportItsMargin() {
        val market = BetBoomOddsMarket(
            key = "result",
            label = "Исход",
            status = "open",
            suspended = false,
            selections = listOf(
                BetBoomOddsSelection("П1", 2.0, emptyList()),
                BetBoomOddsSelection("X", null, emptyList()),
                BetBoomOddsSelection("П2", 4.0, emptyList())
            )
        )

        val result = MarketProbabilityCalculator.calculate(market)
        assertTrue(result.selections.isEmpty())
        assertNull(result.overroundPercent)
    }

    @Test
    fun pairsOverUnderByTheSameTotalLineAndReportsOverround() {
        val market = BetBoomOddsMarket(
            key = "total",
            label = "Тотал",
            status = "open",
            suspended = false,
            selections = listOf(
                BetBoomOddsSelection("Больше", null, listOf(BetBoomOddsLine(2.5, 1.8))),
                BetBoomOddsSelection("Меньше", null, listOf(BetBoomOddsLine(2.5, 2.0)))
            )
        )

        val line = MarketProbabilityCalculator.calculate(market).lines.single()
        assertEquals(2.5, line.argument, 0.0001)
        assertEquals(52.6316, line.firstProbabilityPercent, 0.001)
        assertEquals(47.3684, line.secondProbabilityPercent, 0.001)
        assertEquals(100.0, line.firstProbabilityPercent + line.secondProbabilityPercent, 0.0001)
        assertEquals(5.5556, line.overroundPercent, 0.001)
    }

    @Test
    fun pairsHandicapLinesWithOppositeArguments() {
        val market = BetBoomOddsMarket(
            key = "handicap_1",
            label = "Фора",
            status = "open",
            suspended = false,
            selections = listOf(
                BetBoomOddsSelection("Фора 1", null, listOf(BetBoomOddsLine(-1.5, 1.9))),
                BetBoomOddsSelection("Фора 2", null, listOf(BetBoomOddsLine(1.5, 1.9)))
            )
        )

        val line = MarketProbabilityCalculator.calculate(market).lines.single()
        assertEquals(-1.5, line.argument, 0.0001)
        assertEquals(50.0, line.firstProbabilityPercent, 0.0001)
        assertEquals(50.0, line.secondProbabilityPercent, 0.0001)
        assertEquals(5.2632, line.overroundPercent, 0.001)
    }

    @Test
    fun ignoresInvalidFactorsAndUnmatchedLines() {
        val market = BetBoomOddsMarket(
            key = "total",
            label = "Тотал",
            status = "open",
            suspended = false,
            selections = listOf(
                BetBoomOddsSelection(
                    "Больше",
                    0.0,
                    listOf(BetBoomOddsLine(2.5, 1.8), BetBoomOddsLine(3.5, Double.NaN))
                ),
                BetBoomOddsSelection("Меньше", null, listOf(BetBoomOddsLine(3.5, 2.0)))
            )
        )

        val result = MarketProbabilityCalculator.calculate(market)
        assertTrue(result.selections.isEmpty())
        assertTrue(result.lines.isEmpty())
    }

    @Test
    fun rejectsDecimalOddsAtOrBelowOne() {
        val market = BetBoomOddsMarket(
            key = "result",
            label = "Invalid decimal prices",
            status = "open",
            suspended = false,
            selections = listOf(
                BetBoomOddsSelection("П1", 1.0, emptyList()),
                BetBoomOddsSelection("П2", 0.5, emptyList())
            )
        )
        val result = MarketProbabilityCalculator.calculate(market)
        assertTrue(result.selections.isEmpty())
        assertNull(result.overroundPercent)
    }

    @Test
    fun parserRejectsInvalidDecimalOddsForSelectionsAndLines() {
        val raw = """
            {
              "updatedAt": 1000,
              "isBettingActive": true,
              "markets": {
                "total": {
                  "name": {"ru": "Тотал"},
                  "stakeKeys": ["over"],
                  "stakes": {
                    "over": {
                      "name": {"ru": "Больше"},
                      "factor": 0.5,
                      "lines": [{"argument": 2.5, "factor": 0.8}]
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val parsed = parseBetBoomOdds(raw)!!
        val selection = parsed.markets.single().selections.single()
        assertNull(selection.factor)
        assertTrue(selection.lines.isEmpty())
    }
}
