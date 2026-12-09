package com.example.sportai

import java.util.Locale

/**
 * Descriptive statistics from completed events only.
 * These rates describe the selected historical sample; they are not forecasts.
 */
data class TeamFormSummary(
    val team: String,
    val matches: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int
) {
    val winRate: Double get() = percentage(wins)
    val drawRate: Double get() = percentage(draws)
    val lossRate: Double get() = percentage(losses)

    private fun percentage(value: Int): Double =
        if (matches == 0) 0.0 else value * 100.0 / matches
}

object MatchStatistics {
    fun summarize(team: String, events: List<SportEvent>, limit: Int = 10): TeamFormSummary {
        require(limit > 0) { "limit must be positive" }
        val completed = events.asSequence()
            .filter { isCompleted(it.status) }
            .filter { it.homeScore?.toIntOrNull() != null && it.awayScore?.toIntOrNull() != null }
            .filter { it.homeName.equals(team, ignoreCase = true) || it.awayName.equals(team, ignoreCase = true) }
            // Equal tennis scores are ambiguous/incomplete, so remove them before applying the sample limit.
            .filter {
                !it.sport.equals("Теннис", ignoreCase = true) ||
                    it.homeScore!!.toInt() != it.awayScore!!.toInt()
            }
            .sortedByDescending { it.startTime }
            .take(limit)
            .toList()

        var wins = 0
        var draws = 0
        var losses = 0

        completed.forEach { event ->
            val home = event.homeScore!!.toInt()
            val away = event.awayScore!!.toInt()
            val teamIsHome = event.homeName.equals(team, ignoreCase = true)
            val teamScore = if (teamIsHome) home else away
            val opponentScore = if (teamIsHome) away else home

            when {
                teamScore > opponentScore -> wins++
                teamScore < opponentScore -> losses++
                else -> draws++
            }
        }

        return TeamFormSummary(team, wins + draws + losses, wins, draws, losses)
    }

    private fun isCompleted(status: String): Boolean {
        val value = status.trim().lowercase(Locale.ROOT)
        return value == "ft" ||
            value == "aet" ||
            value == "final" ||
            value == "finished" ||
            value == "full time" ||
            value == "after extra time" ||
            value == "after penalties" ||
            value.startsWith("final/") ||
            value.startsWith("final ") ||
            value == "завершён" ||
            value == "завершен" ||
            value == "завершено"
    }
}
