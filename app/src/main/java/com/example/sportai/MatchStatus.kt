package com.example.sportai

import java.util.Locale
import java.time.Duration
import java.time.Instant

/**
 * Provider-aware completion classification.
 * Unknown, postponed, cancelled, suspended and abandoned statuses are never
 * promoted to results merely because the scheduled start time has passed.
 */
object MatchStatus {
    fun isCompleted(event: SportEvent): Boolean = isCompleted(event.sport, event.status)

    /** Events that must not appear in the upcoming/live feed. */
    fun isUnavailable(event: SportEvent): Boolean = isUnavailable(event.status)

    /**
     * Live feeds can occasionally retain an old event with a stale LIVE status.
     * Hide only recognized in-progress statuses after a generous safety window;
     * never promote these events to completed results.
     */
    fun isStaleInProgress(
        event: SportEvent,
        now: Instant = Instant.now(),
        maxAge: Duration = Duration.ofHours(8)
    ): Boolean {
        val lifecycleStatus = event.status.trim().lowercase(Locale.ROOT).substringBefore("·").trim()
        if (lifecycleStatus !in LIVE_STATUSES) return false
        val start = runCatching { Instant.parse(event.startTime) }.getOrNull() ?: return false
        return start.isBefore(now.minus(maxAge))
    }

    private val LIVE_STATUSES = setOf(
        "live", "in progress", "inprogress", "in-play", "in play", "playing",
        "1h", "2h", "ht", "halftime", "half time", "1st half", "2nd half",
        "first half", "second half", "et", "extra time",
        "1p", "2p", "3p", "p1", "p2", "p3", "ot", "over time", "overtime",
        "shootout", "penalty shootout", "shootout in progress",
        "1st overtime", "2nd overtime", "intermission", "period 1", "period 2", "period 3",
        "1st period", "2nd period", "3rd period",
        "set 1", "set 2", "set 3", "set 4", "set 5",
        "1st set", "2nd set", "3rd set", "4th set", "5th set"
    )

    fun isScheduled(status: String): Boolean =
        !isUnavailable(status) && status.substringBefore("·").trim().lowercase(Locale.ROOT) in setOf(
            "scheduled", "ns", "not started", "not_started", "upcoming", "pre", "предстоящий", "ожидание", "в расписании"
        )

    fun isLive(status: String): Boolean =
        !isUnavailable(status) && status.substringBefore("·").trim().lowercase(Locale.ROOT) in LIVE_STATUSES

    fun isUnavailable(status: String): Boolean =
        status.lowercase(Locale.ROOT).split("·").any { it.trim() in setOf(
            "canceled", "cancelled", "postponed", "abandoned", "no contest"
        ) }

    fun isCompleted(sport: String, status: String): Boolean {
        val value = status.trim().lowercase(Locale.ROOT)
        if (value.isBlank() || isUnavailable(value)) return false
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

internal fun scoreText(event: SportEvent): String {
    if (MatchStatus.isScheduled(event.status) || MatchStatus.isUnavailable(event)) return "—"
    val home = event.homeScore?.trim()?.takeIf { it.isNotEmpty() } ?: return "—"
    val away = event.awayScore?.trim()?.takeIf { it.isNotEmpty() } ?: return "—"
    return "$home : $away"
}

internal fun startLabel(startTime: String): String {
    val millis = eventStartTimeEpochMillis(startTime) ?: return "—"
    val pattern = if (startTime.trim().length == 10) "dd.MM" else "dd.MM HH:mm"
    return java.text.SimpleDateFormat(pattern, Locale.ROOT).format(java.util.Date(millis))
}
