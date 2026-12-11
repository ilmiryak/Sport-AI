package com.example.sportai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale

/** Aggregates normalized events from independent providers. */
class SportsDataRepository(private val sources: List<SportsDataSource>) {
    suspend fun load(sport: String): FeedResult {
        if (sources.isEmpty()) return FeedResult(emptyList(), "Нет подключённых источников", "—", "Источники спортивных данных пока не настроены.")

        suspend fun loadSources(selected: List<SportsDataSource>): List<FeedResult> = coroutineScope {
            selected.map { source -> async {
                try {
                    source.load(sport)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    FeedResult(emptyList(), source.sourceName, "—", error.message ?: "Источник временно недоступен.")
                }
            } }.awaitAll()
        }

        // The normalized backend is the app's primary feed. Do not make the user
        // wait for every ESPN league request when the backend already has upcoming
        // events; use ESPN only as a fallback when the primary feed has no usable
        // upcoming/live events (or when the backend request failed/returned empty).
        val primarySources = sources.filter { it.isPrimary }
        val fallbackSources = sources.filterNot { it.isPrimary }
        val results = if (primarySources.isEmpty()) {
            loadSources(sources)
        } else {
            val primaryResults = loadSources(primarySources)
            val hasUsableUpcoming = primaryResults.any { result ->
                result.events.any { event ->
                    !MatchStatus.isCompleted(event) &&
                        !MatchStatus.isUnavailable(event) &&
                        !MatchStatus.isStaleInProgress(event)
                }
            }
            if (hasUsableUpcoming || fallbackSources.isEmpty()) {
                primaryResults
            } else {
                primaryResults + loadSources(fallbackSources)
            }
        }
        val mergedEvents = linkedMapOf<String, SportEvent>()
        results.flatMap { it.events }.forEach { event ->
            val participants = listOf(
                normalizeParticipant(event.homeName),
                normalizeParticipant(event.awayName)
            ).filter { it.isNotBlank() }.sorted()
            val key = if (participants.size == 2 && event.startTime.isNotBlank()) {
                "${event.sport.lowercase(Locale.ROOT)}|${normalizeEventTime(event.startTime)}|${participants.joinToString("|")}"
            } else {
                "${event.sport.lowercase(Locale.ROOT)}|id|${event.id}"
            }
            val existing = mergedEvents[key]
            mergedEvents[key] = if (existing == null) event else {
                val sameSides = normalizeParticipant(existing.homeName) == normalizeParticipant(event.homeName) &&
                    normalizeParticipant(existing.awayName) == normalizeParticipant(event.awayName)
                val reversedSides = normalizeParticipant(existing.homeName) == normalizeParticipant(event.awayName) &&
                    normalizeParticipant(existing.awayName) == normalizeParticipant(event.homeName)
                // Keep all score fields in the participant order of the retained event.
                // A reversed provider row must swap team scores, and tennis set details
                // are only copied when the source uses the same home/away orientation.
                val incomingHomeScore = when {
                    sameSides -> event.homeScore
                    reversedSides -> event.awayScore
                    else -> null
                }
                val incomingAwayScore = when {
                    sameSides -> event.awayScore
                    reversedSides -> event.homeScore
                    else -> null
                }
                val incomingTennisScoreIsRicher =
                    sameSides &&
                        event.sport.equals("Теннис", ignoreCase = true) &&
                        !event.tennisGamesScore.isNullOrBlank() &&
                        existing.tennisGamesScore.isNullOrBlank()
                existing.copy(
                    homeScore = if (incomingTennisScoreIsRicher) {
                        incomingHomeScore?.takeIf { it.isNotBlank() } ?: existing.homeScore?.takeIf { it.isNotBlank() }
                    } else {
                        existing.homeScore?.takeIf { it.isNotBlank() } ?: incomingHomeScore?.takeIf { it.isNotBlank() }
                    },
                    awayScore = if (incomingTennisScoreIsRicher) {
                        incomingAwayScore?.takeIf { it.isNotBlank() } ?: existing.awayScore?.takeIf { it.isNotBlank() }
                    } else {
                        existing.awayScore?.takeIf { it.isNotBlank() } ?: incomingAwayScore?.takeIf { it.isNotBlank() }
                    },
                    // Odds and tennis set strings are orientation-specific.
                    betBoomOddsJson = preferLatestBetBoomOdds(existing.betBoomOddsJson, event.betBoomOddsJson.takeIf { sameSides }),
                    tennisGamesScore = existing.tennisGamesScore?.takeIf { it.isNotBlank() }
                        ?: event.tennisGamesScore?.takeIf { sameSides && it.isNotBlank() }
                )
            }
        }
        val events = sortEventsByStartTime(mergedEvents.values.toList())
        val messages = results.mapNotNull { result ->
            result.message?.takeIf { it.isNotBlank() }?.let { "${result.source}: $it" }
        }.distinct()
        val names = results.map { it.source }.distinct()
        val message = when {
            messages.isNotEmpty() -> messages.joinToString("\n")
            events.isNotEmpty() -> null
            else -> "Источники доступны, но событий пока нет."
        }
        val updatedAt = results.lastOrNull { it.updatedAt.isNotBlank() && it.updatedAt != "—" }?.updatedAt ?: "—"
        return FeedResult(events, names.joinToString(" + "), updatedAt, message)
    }

    fun invalidateCache(sport: String) { sources.forEach { it.invalidateCache(sport) } }
}

 
private fun normalizeParticipant(value: String): String =
    value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

/**
 * Parses provider event times into an absolute instant. Offset-bearing ISO-8601
 * timestamps are compared by their actual instant, not by their displayed text.
 * Unknown or malformed values are left for stable ordering at the end.
 */
internal fun eventStartTimeEpochMillis(value: String): Long? {
    val normalized = value.trim()
    if (normalized.isEmpty()) return null
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mmXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXX",
        "yyyy-MM-dd'T'HH:mm:ssXX",
        "yyyy-MM-dd'T'HH:mmXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mmX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm",
        "yyyy-MM-dd"
    )
    return patterns.firstNotNullOfOrNull { pattern ->
        val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        val position = ParsePosition(0)
        parser.parse(normalized, position)
            ?.takeIf { position.index == normalized.length }
            ?.time
    }
}

internal fun sortEventsByStartTime(
    events: List<SportEvent>,
    descending: Boolean = false
): List<SportEvent> = if (descending) {
    events.sortedByDescending { eventStartTimeEpochMillis(it.startTime) ?: Long.MIN_VALUE }
} else {
    events.sortedBy { eventStartTimeEpochMillis(it.startTime) ?: Long.MAX_VALUE }
}

private fun normalizeEventTime(value: String): String {
    val normalized = value.trim()
    return eventStartTimeEpochMillis(normalized)?.toString() ?: normalized
}

    val normalized = value.trim()
    return eventStartTimeEpochMillis(normalized)?.toString() ?: normalized
}
