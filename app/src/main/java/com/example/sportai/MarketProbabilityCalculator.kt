package com.example.sportai

import kotlin.math.abs

/** Probability inferred from bookmaker odds and normalized across the offered outcomes. */
data class SelectionProbability(
    val label: String,
    val factor: Double,
    val probabilityPercent: Double
)

/** A paired over/under or handicap line with the bookmaker margin normalized out. */
data class LineProbability(
    val argument: Double,
    val firstLabel: String,
    val firstFactor: Double,
    val firstProbabilityPercent: Double,
    val secondLabel: String,
    val secondFactor: Double,
    val secondProbabilityPercent: Double,
    val overroundPercent: Double
)

data class MarketProbabilitySummary(
    val selections: List<SelectionProbability>,
    val lines: List<LineProbability>,
    /** Proportional bookmaker overround, available only for a complete outcome set. */
    val overroundPercent: Double?
)

/**
 * Converts valid decimal bookmaker prices into normalized implied probabilities.
 *
 * Decimal odds must be finite and greater than 1.0. These are market-implied
 * estimates, not an independent SPORT MASTER AI prediction.
 */
object MarketProbabilityCalculator {
    private fun isValidDecimalOdds(factor: Double): Boolean = factor.isFinite() && factor > 1.0

    fun calculate(market: BetBoomOddsMarket): MarketProbabilitySummary {
        val validSelections = market.selections.filter { selection ->
            selection.factor?.let(::isValidDecimalOdds) == true
        }
        val inverseOdds = validSelections.map { 1.0 / it.factor!! }
        val total = inverseOdds.sum()
        val completeSelectionSet = validSelections.size >= 2 &&
            validSelections.size == market.selections.size && total > 0.0 && total.isFinite()
        val selections = if (completeSelectionSet) {
            validSelections.mapIndexed { index, selection ->
                SelectionProbability(
                    label = selection.label,
                    factor = selection.factor!!,
                    probabilityPercent = inverseOdds[index] / total * 100.0
                )
            }
        } else {
            emptyList()
        }

        val lines = if (market.selections.size == 2) {
            pairLines(market)
        } else {
            emptyList()
        }
        return MarketProbabilitySummary(
            selections = selections,
            lines = lines,
            overroundPercent = if (completeSelectionSet) (total - 1.0) * 100.0 else null
        )
    }

    private fun pairLines(market: BetBoomOddsMarket): List<LineProbability> {
        val first = market.selections[0]
        val second = market.selections[1]
        val firstLines = first.lines.filter { isValidDecimalOdds(it.factor) && it.argument.isFinite() }
        val secondLines = second.lines.filter { isValidDecimalOdds(it.factor) && it.argument.isFinite() }
        val isHandicap = market.key.startsWith("handicap", ignoreCase = true)

        return firstLines.mapNotNull { firstLine ->
            val secondLine = secondLines.firstOrNull { candidate ->
                val difference = if (isHandicap) {
                    firstLine.argument + candidate.argument
                } else {
                    firstLine.argument - candidate.argument
                }
                abs(difference) < 0.001
            } ?: return@mapNotNull null

            val firstImplied = 1.0 / firstLine.factor
            val secondImplied = 1.0 / secondLine.factor
            val sum = firstImplied + secondImplied
            if (!sum.isFinite() || sum <= 0.0) return@mapNotNull null

            LineProbability(
                argument = firstLine.argument,
                firstLabel = first.label,
                firstFactor = firstLine.factor,
                firstProbabilityPercent = firstImplied / sum * 100.0,
                secondLabel = second.label,
                secondFactor = secondLine.factor,
                secondProbabilityPercent = secondImplied / sum * 100.0,
                overroundPercent = (sum - 1.0) * 100.0
            )
        }.sortedBy { it.argument }
    }
}
