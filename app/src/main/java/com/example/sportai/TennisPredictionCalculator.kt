package com.example.sportai

import java.time.Instant
import kotlin.math.pow

data class TennisPrediction(
    val homeWinPercent: Double,
    val awayWinPercent: Double,
    val homeRating: Double,
    val awayRating: Double,
    val homeSampleSize: Int,
    val awaySampleSize: Int
)

data class TennisPredictionAssessment(
    val prediction: TennisPrediction?,
    val homeSampleSize: Int,
    val awaySampleSize: Int
)

/**
 * Experimental Elo estimate for tennis. Uses only completed local matches
 * strictly before target kickoff. No surface, tournament, injury or form
 * adjustment is available; this is not a calibrated forecast.
 */
object TennisPredictionCalculator {
    private const val INITIAL_RATING = 1500.0
    private const val K_FACTOR = 32.0
    private const val MIN_MATCHES = 3

    private data class CompletedMatch(
        val time: Instant,
        val home: String,
        val away: String,
        val homeWon: Boolean
    )

    fun predict(target: SportEvent, events: List<SportEvent>): TennisPredictionAssessment {
        if (!target.sport.equals("Теннис", ignoreCase = true) &&
            !target.sport.equals("tennis", ignoreCase = true)
        ) return emptyAssessment()
        val kickoff = runCatching { Instant.parse(target.startTime) }.getOrNull()
            ?: return emptyAssessment()
        if (target.homeName.isBlank() || target.awayName.isBlank()) return emptyAssessment()

        val history = events.asSequence()
            .filter { it.sport.equals(target.sport, ignoreCase = true) }
            .filter { MatchStatus.isCompleted(it) && !MatchStatus.isUnavailable(it) }
            .mapNotNull { event ->
                val time = runCatching { Instant.parse(event.startTime) }.getOrNull()
                    ?: return@mapNotNull null
                if (!time.isBefore(kickoff)) return@mapNotNull null
                val homeScore = event.homeScore?.toIntOrNull() ?: return@mapNotNull null
                val awayScore = event.awayScore?.toIntOrNull() ?: return@mapNotNull null
                if (homeScore < 0 || awayScore < 0 || homeScore == awayScore) return@mapNotNull null
                if (event.homeName.isBlank() || event.awayName.isBlank()) return@mapNotNull null
                CompletedMatch(time, event.homeName.trim(), event.awayName.trim(), homeScore > awayScore)
            }
            .distinctBy { match ->
                val names = listOf(match.home.lowercase(), match.away.lowercase()).sorted()
                "${match.time}|${names[0]}|${names[1]}"
            }
            .sortedBy { it.time }
            .toList()

        val ratings = mutableMapOf<String, Double>()
        val counts = mutableMapOf<String, Int>()
        history.forEach { match ->
            val homeKey = match.home.lowercase()
            val awayKey = match.away.lowercase()
            val homeRating = ratings[homeKey] ?: INITIAL_RATING
            val awayRating = ratings[awayKey] ?: INITIAL_RATING
            val expectedHome = expectedScore(homeRating, awayRating)
            val actualHome = if (match.homeWon) 1.0 else 0.0
            val adjustment = K_FACTOR * (actualHome - expectedHome)
            ratings[homeKey] = homeRating + adjustment
            ratings[awayKey] = awayRating - adjustment
            counts[homeKey] = (counts[homeKey] ?: 0) + 1
            counts[awayKey] = (counts[awayKey] ?: 0) + 1
        }

        val homeKey = target.homeName.trim().lowercase()
        val awayKey = target.awayName.trim().lowercase()
        val homeCount = counts[homeKey] ?: 0
        val awayCount = counts[awayKey] ?: 0
        if (homeCount < MIN_MATCHES || awayCount < MIN_MATCHES) {
            return TennisPredictionAssessment(null, homeCount, awayCount)
        }

        val homeRating = ratings[homeKey] ?: INITIAL_RATING
        val awayRating = ratings[awayKey] ?: INITIAL_RATING
        val homeProbability = expectedScore(homeRating, awayRating)
        return TennisPredictionAssessment(
            TennisPrediction(
                homeProbability * 100.0,
                (1.0 - homeProbability) * 100.0,
                homeRating,
                awayRating,
                homeCount,
                awayCount
            ),
            homeCount,
            awayCount
        )
    }

    private fun expectedScore(firstRating: Double, secondRating: Double): Double =
        1.0 / (1.0 + 10.0.pow((secondRating - firstRating) / 400.0))

    private fun emptyAssessment() = TennisPredictionAssessment(null, 0, 0)
}
