package com.example.sportai

import java.time.Instant

data class TennisBacktestSummary(
    val completedCandidates: Int,
    val evaluatedMatches: Int,
    val skippedMatches: Int,
    val correctPredictions: Int,
    val accuracyPercent: Double?,
    /** Mean binary Brier score for the predicted home-player win probability; lower is better. */
    val brierScore: Double?,
    /** Mean binary Brier score for a naive 50/50 probability baseline. */
    val baselineBrierScore: Double?
)

/**
 * Walk-forward evaluation of the experimental tennis Elo model using only
 * completed local matches. The calculator excludes each target and every
 * match at or after its kickoff from the rating history.
 */
object TennisPredictionBacktest {
    fun evaluate(events: List<SportEvent>): TennisBacktestSummary {
        val candidates = events.asSequence()
            .filter { it.sport.equals("Теннис", ignoreCase = true) || it.sport.equals("tennis", ignoreCase = true) }
            .filter { MatchStatus.isCompleted(it) && !MatchStatus.isUnavailable(it) }
            .filter {
                val home = it.homeScore?.toIntOrNull()
                val away = it.awayScore?.toIntOrNull()
                home != null && away != null && home >= 0 && away >= 0 && home != away
            }
            .filter { it.homeName.isNotBlank() && it.awayName.isNotBlank() }
            .filter { runCatching { Instant.parse(it.startTime) }.isSuccess }
            // Providers can return the same match more than once. Count one
            // candidate per kickoff and unordered player pair, even if the
            // duplicate uses the opposite home/away orientation or UTC offset.
            .distinctBy { event ->
                val time = Instant.parse(event.startTime)
                val players = listOf(event.homeName.trim().lowercase(), event.awayName.trim().lowercase()).sorted()
                "$time|${players[0]}|${players[1]}"
            }
            .sortedBy { Instant.parse(it.startTime) }
            .toList()

        var evaluated = 0
        var correct = 0
        var brierTotal = 0.0
        var baselineBrierTotal = 0.0

        candidates.forEach { target ->
            val prediction = TennisPredictionCalculator.predict(target, events).prediction ?: return@forEach
            val actualHomeWin = target.homeScore!!.toInt() > target.awayScore!!.toInt()
            val predictedHomeWin = prediction.homeWinPercent >= prediction.awayWinPercent
            if (predictedHomeWin == actualHomeWin) correct++

            val probability = prediction.homeWinPercent / 100.0
            val actual = if (actualHomeWin) 1.0 else 0.0
            val error = probability - actual
            brierTotal += error * error
            val baselineError = 0.5 - actual
            baselineBrierTotal += baselineError * baselineError
            evaluated++
        }

        return TennisBacktestSummary(
            completedCandidates = candidates.size,
            evaluatedMatches = evaluated,
            skippedMatches = candidates.size - evaluated,
            correctPredictions = correct,
            accuracyPercent = if (evaluated > 0) correct.toDouble() / evaluated * 100.0 else null,
            brierScore = if (evaluated > 0) brierTotal / evaluated else null,
            baselineBrierScore = if (evaluated > 0) baselineBrierTotal / evaluated else null
        )
    }
}
