package com.example.sportai

import java.time.Instant
import kotlin.math.exp
import kotlin.math.pow

data class MatchPrediction(
    val expectedHomeGoals: Double,
    val expectedAwayGoals: Double,
    val homeWinPercent: Double,
    val drawPercent: Double,
    val awayWinPercent: Double,
    val totalLine: Double,
    val overPercent: Double,
    val homeMinusOnePointFivePercent: Double,
    val isHockey: Boolean
)

data class MatchPredictionAssessment(
    val prediction: MatchPrediction?,
    val homeSampleSize: Int,
    val awaySampleSize: Int
)

/**
 * Experimental score model based on each team's last completed, score-valid
 * matches before the target kickoff. It is not a calibrated forecast.
 * A separate walk-forward backtest exists, but it uses only locally stored
 * events and may have sparse, provider-biased coverage; it does not establish
 * a predictive edge.
 */
object MatchPredictionCalculator {
    private const val MIN_SAMPLE = 5
    private const val SAMPLE_LIMIT = 10
    private const val MAX_GOALS_BUCKET = 20

    private data class TeamMatch(val time: Instant, val scored: Int, val conceded: Int)

    private data class TeamProfile(
        val sampleSize: Int,
        val averageScored: Double,
        val averageConceded: Double
    )

    fun predict(target: SportEvent, events: List<SportEvent>): MatchPredictionAssessment {
        val sport = target.sport.trim().lowercase()
        val isFootball = sport == "футбол" || sport == "football"
        val isHockey = sport == "хоккей" || sport == "hockey"
        if (!isFootball && !isHockey) return MatchPredictionAssessment(null, 0, 0)

        val kickoff = runCatching { Instant.parse(target.startTime) }.getOrNull()
            ?: return MatchPredictionAssessment(null, 0, 0)
        if (target.source.isBlank() || target.league.isBlank() || target.homeName.isBlank() ||
            target.awayName.isBlank() || target.homeName.equals(target.awayName, true))
            return MatchPredictionAssessment(null, 0, 0)
        val home = profile(target.homeName, target, kickoff, events)
        val away = profile(target.awayName, target, kickoff, events)
        if (home.sampleSize < MIN_SAMPLE || away.sampleSize < MIN_SAMPLE) {
            return MatchPredictionAssessment(null, home.sampleSize, away.sampleSize)
        }

        // Symmetric attack-vs-defence estimate; no unverified home-advantage factor.
        val lambdaHome = ((home.averageScored + away.averageConceded) / 2.0).coerceIn(0.05, 10.0)
        val lambdaAway = ((away.averageScored + home.averageConceded) / 2.0).coerceIn(0.05, 10.0)
        val homeDistribution = poisson(lambdaHome)
        val awayDistribution = poisson(lambdaAway)

        var homeWin = 0.0
        var draw = 0.0
        var awayWin = 0.0
        var over = 0.0
        var homeMinusOnePointFive = 0.0
        val totalLine = if (isHockey) 5.5 else 2.5
        for (homeGoals in homeDistribution.indices) {
            for (awayGoals in awayDistribution.indices) {
                val probability = homeDistribution[homeGoals] * awayDistribution[awayGoals]
                when {
                    homeGoals > awayGoals -> homeWin += probability
                    homeGoals < awayGoals -> awayWin += probability
                    else -> draw += probability
                }
                if (homeGoals + awayGoals > totalLine) over += probability
                if (homeGoals - awayGoals > 1.5) homeMinusOnePointFive += probability
            }
        }

        // Hockey final scores include overtime/shootout winners, so show a two-way result.
        if (isHockey) {
            val decisive = homeWin + awayWin
            if (decisive > 0.0) {
                homeWin /= decisive
                awayWin /= decisive
            }
            draw = 0.0
        }

        val outcomeTotal = homeWin + draw + awayWin
        if (outcomeTotal <= 0.0 || !outcomeTotal.isFinite()) {
            return MatchPredictionAssessment(null, home.sampleSize, away.sampleSize)
        }
        return MatchPredictionAssessment(
            prediction = MatchPrediction(
                expectedHomeGoals = lambdaHome,
                expectedAwayGoals = lambdaAway,
                homeWinPercent = homeWin / outcomeTotal * 100.0,
                drawPercent = draw / outcomeTotal * 100.0,
                awayWinPercent = awayWin / outcomeTotal * 100.0,
                totalLine = totalLine,
                overPercent = over * 100.0,
                homeMinusOnePointFivePercent = homeMinusOnePointFive * 100.0,
                isHockey = isHockey
            ),
            homeSampleSize = home.sampleSize,
            awaySampleSize = away.sampleSize
        )
    }

    private fun profile(
        team: String,
        target: SportEvent,
        kickoff: Instant,
        events: List<SportEvent>
    ): TeamProfile {
        val matches = events.asSequence()
            .filter { it.sport.equals(target.sport, ignoreCase = true) }
            .filter { it.league == target.league && it.source == target.source }
            // Football goal markets require regulation-time scores. A final score
            // after extra time or penalties does not provide that information.
            .filter { (target.sport.trim().lowercase() !in setOf("футбол","football")) || it.status.equals("FT", true) }
            .filter { MatchStatus.isCompleted(it) && !MatchStatus.isUnavailable(it) }
            .filter { it.homeScore?.toIntOrNull() != null && it.awayScore?.toIntOrNull() != null }
            .filter { it.homeName.isNotBlank() && it.awayName.isNotBlank() && !it.homeName.equals(it.awayName, true) }
            .filter { it.homeScore!!.toInt() >= 0 && it.awayScore!!.toInt() >= 0 }
            .filter { runCatching { Instant.parse(it.startTime) }.isSuccess }
            // Multiple feeds can store the same fixture. It must contribute
            // only once to a team's sample, even with reversed sides or offset.
            .distinctBy { event ->
                val time = Instant.parse(event.startTime)
                val players = listOf(event.homeName.trim().lowercase(), event.awayName.trim().lowercase()).sorted()
                "$time|${players[0]}|${players[1]}"
            }
            .mapNotNull { event ->
                val time = runCatching { Instant.parse(event.startTime) }.getOrNull() ?: return@mapNotNull null
                if (!time.isBefore(kickoff)) return@mapNotNull null
                val isHome = event.homeName.equals(team, ignoreCase = true)
                val isAway = event.awayName.equals(team, ignoreCase = true)
                if (!isHome && !isAway) return@mapNotNull null
                val homeScore = event.homeScore!!.toInt()
                val awayScore = event.awayScore!!.toInt()
                if (homeScore < 0 || awayScore < 0) return@mapNotNull null
                if (isHome) TeamMatch(time, homeScore, awayScore) else TeamMatch(time, awayScore, homeScore)
            }
            .sortedByDescending { it.time }
            .take(SAMPLE_LIMIT)
            .toList()
        if (matches.isEmpty()) return TeamProfile(0, 0.0, 0.0)
        return TeamProfile(
            sampleSize = matches.size,
            averageScored = matches.map { it.scored }.average(),
            averageConceded = matches.map { it.conceded }.average()
        )
    }

    /** Last bucket represents MAX_GOALS_BUCKET or more goals. */
    private fun poisson(lambda: Double): DoubleArray {
        val probabilities = DoubleArray(MAX_GOALS_BUCKET + 1)
        probabilities[0] = exp(-lambda)
        for (goals in 1 until MAX_GOALS_BUCKET) {
            probabilities[goals] = probabilities[goals - 1] * lambda / goals
        }
        probabilities[MAX_GOALS_BUCKET] =
            (1.0 - probabilities.take(MAX_GOALS_BUCKET).sum()).coerceAtLeast(0.0)
        val total = probabilities.sum()
        if (total > 0.0) {
            for (index in probabilities.indices) probabilities[index] /= total
        }
        return probabilities
    }
}
