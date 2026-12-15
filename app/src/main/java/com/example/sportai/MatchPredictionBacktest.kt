package com.example.sportai

import java.time.Instant

data class MatchBacktestSummary(
    val sport: String,
    val completedCandidates: Int,
    val evaluatedMatches: Int,
    val skippedMatches: Int,
    val correctPredictions: Int,
    val accuracyPercent: Double?,
    /** Multiclass Brier score; lower is better. */
    val outcomeBrierScore: Double?,
    /** Binary Brier scores for total and home -1.5; lower is better. */
    val totalsBrierScore: Double?,
    val handicapBrierScore: Double?
)

/**
 * Walk-forward backtest over events already saved on this device.
 *
 * Every historical target is predicted using only completed events strictly
 * earlier than its kickoff. This is not a full external archive: coverage is
 * limited to matches the app has previously received and stored.
 */
object MatchPredictionBacktest {
    fun evaluate(events: List<SportEvent>, sport: String): MatchBacktestSummary {
        val normalizedSport = sport.trim()
        val isFootball = normalizedSport.equals("Футбол", true) || normalizedSport.equals("football", true)
        val isHockey = normalizedSport.equals("Хоккей", true) || normalizedSport.equals("hockey", true)
        if (!isFootball && !isHockey) {
            return emptySummary(normalizedSport, 0)
        }

        val candidates = events.asSequence()
            .filter { it.sport.equals(normalizedSport, ignoreCase = true) }
            .filter { MatchStatus.isCompleted(it) && !MatchStatus.isUnavailable(it) }
            .filter { it.homeScore?.toIntOrNull() != null && it.awayScore?.toIntOrNull() != null }
            .filter {
                val home = it.homeScore!!.toInt()
                val away = it.awayScore!!.toInt()
                home >= 0 && away >= 0 && (!isHockey || home != away)
            }
            .filter { it.homeName.isNotBlank() && it.awayName.isNotBlank() && !it.homeName.equals(it.awayName, true) }
            .filter { it.league.isNotBlank() && it.source.isNotBlank() }
            .filter { !isFootball || it.status.equals("FT", true) }
            .filter { runCatching { Instant.parse(it.startTime) }.isSuccess }
            // Count a fixture once within a league; keep the selected source on the target.
            .distinctBy { event ->
                val time = Instant.parse(event.startTime)
                val players = listOf(event.homeName.trim().lowercase(), event.awayName.trim().lowercase()).sorted()
                "${event.league}|$time|${players[0]}|${players[1]}"
            }
            .sortedBy { Instant.parse(it.startTime) }
            .toList()

        var evaluated = 0
        var correct = 0
        var outcomeBrierTotal = 0.0
        var totalsBrierTotal = 0.0
        var handicapBrierTotal = 0.0

        candidates.forEach { target ->
            val prediction = MatchPredictionCalculator.predict(target, events).prediction ?: return@forEach
            val homeScore = target.homeScore!!.toInt()
            val awayScore = target.awayScore!!.toInt()

            val actualHome = homeScore > awayScore
            val actualDraw = homeScore == awayScore
            val actualAway = homeScore < awayScore

            val probabilities = if (isHockey) {
                listOf(prediction.homeWinPercent / 100.0, prediction.awayWinPercent / 100.0)
            } else {
                listOf(
                    prediction.homeWinPercent / 100.0,
                    prediction.drawPercent / 100.0,
                    prediction.awayWinPercent / 100.0
                )
            }
            val actual = if (isHockey) {
                listOf(if (actualHome) 1.0 else 0.0, if (actualAway) 1.0 else 0.0)
            } else {
                listOf(
                    if (actualHome) 1.0 else 0.0,
                    if (actualDraw) 1.0 else 0.0,
                    if (actualAway) 1.0 else 0.0
                )
            }

            if (probabilities.indices.maxByOrNull { probabilities[it] } ==
                actual.indices.maxByOrNull { actual[it] }) {
                correct++
            }
            outcomeBrierTotal += probabilities.indices.sumOf { index ->
                val difference = probabilities[index] - actual[index]
                difference * difference
            }

            val actualOver = if (homeScore + awayScore > prediction.totalLine) 1.0 else 0.0
            val overProbability = prediction.overPercent / 100.0
            totalsBrierTotal += (overProbability - actualOver) * (overProbability - actualOver)

            val actualHomeMinusOnePointFive = if (homeScore - awayScore > 1.5) 1.0 else 0.0
            val handicapProbability = prediction.homeMinusOnePointFivePercent / 100.0
            handicapBrierTotal += (handicapProbability - actualHomeMinusOnePointFive) *
                (handicapProbability - actualHomeMinusOnePointFive)
            evaluated++
        }

        return MatchBacktestSummary(
            sport = normalizedSport,
            completedCandidates = candidates.size,
            evaluatedMatches = evaluated,
            skippedMatches = candidates.size - evaluated,
            correctPredictions = correct,
            accuracyPercent = if (evaluated > 0) correct.toDouble() / evaluated * 100.0 else null,
            outcomeBrierScore = if (evaluated > 0) outcomeBrierTotal / evaluated else null,
            totalsBrierScore = if (evaluated > 0) totalsBrierTotal / evaluated else null,
            handicapBrierScore = if (evaluated > 0) handicapBrierTotal / evaluated else null
        )
    }

    private fun emptySummary(sport: String, candidates: Int) = MatchBacktestSummary(
        sport = sport,
        completedCandidates = candidates,
        evaluatedMatches = 0,
        skippedMatches = candidates,
        correctPredictions = 0,
        accuracyPercent = null,
        outcomeBrierScore = null,
        totalsBrierScore = null,
        handicapBrierScore = null
    )
}
