package com.example.sportai

import java.util.Locale

/**
 * Provider-aware completion classification.
 * Unknown, postponed, cancelled, suspended and abandoned statuses are never
 * promoted to results merely because the scheduled start time has passed.
 */
object MatchStatus {
    fun isCompleted(event: SportEvent): Boolean = isCompleted(event.sport, event.status)

    /** Events that must not appear in the upcoming/live feed. */
    fun isUnavailable(event: SportEvent): Boolean = isUnavailable(event.status)

    fun isUnavailable(status: String): Boolean =
        status.trim().lowercase(Locale.ROOT).substringBefore("·").trim() in setOf(
            "canceled", "cancelled", "postponed", "abandoned", "no contest"
        )

    fun isCompleted(sport: String, status: String): Boolean {
        val value = status.trim().lowercase(Locale.ROOT)
        if (value.isBlank()) return false
        // Live Tennis API can append a separate outcome (retirement, walkover, etc.).
        val lifecycleStatus = value.substringBefore("·").trim()
        val sportName = sport.trim().lowercase(Locale.ROOT)

        return when (sportName) {
            "футбол", "football" ->
                lifecycleStatus in setOf("ft", "aet", "pens") || isGenericFinal(lifecycleStatus)
            "хоккей", "hockey" ->
                lifecycleStatus in setOf("ft", "aot", "ap", "finished", "final", "final_overtime", "final_penalties") ||
                    isGenericFinal(lifecycleStatus)
            "теннис", "tennis" ->
                lifecycleStatus == "completed" || isGenericFinal(lifecycleStatus)
            else -> isGenericFinal(lifecycleStatus)
        }
    }

    private fun isGenericFinal(status: String): Boolean =
        status == "final" ||
            status == "full time" ||
            status == "after extra time" ||
            status == "after penalties" ||
            status.startsWith("final/") ||
            status.startsWith("final ") ||
            status == "завершён" ||
            status == "завершен" ||
            status == "завершено"
}
