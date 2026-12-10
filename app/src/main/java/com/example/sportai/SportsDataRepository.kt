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
                val incomingTennisScoreIsRicher =
                    event.sport.equals("Теннис", ignoreCase = true) &&
                        !event.tennisGamesScore.isNullOrBlank() &&
                        existing.tennisGamesScore.isNullOrBlank()
                existing.copy(
                    homeScore = if (incomingTennisScoreIsRicher) event.homeScore else existing.homeScore ?: event.homeScore,
                    awayScore = if (incomingTennisScoreIsRicher) event.awayScore else existing.awayScore ?: event.awayScore,
                    // Odds are side-specific: never transfer them across reversed home/away order.
                    betBoomOddsJson = existing.betBoomOddsJson ?: event.betBoomOddsJson.takeIf { sameSides },
                    tennisGamesScore = existing.tennisGamesScore ?: event.tennisGamesScore
                )
            }
        }
        val events = mergedEvents.values.sortedBy { it.startTime }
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

private fun normalizeEventTime(value: String): String {
    val normalized = value.trim()
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mmXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXX",
        "yyyy-MM-dd'T'HH:mm:ssXX",
        "yyyy-MM-dd'T'HH:mm:ssX"
    )
    val epochMillis = patterns.firstNotNullOfOrNull { pattern ->
        val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        val position = ParsePosition(0)
        parser.parse(normalized, position)?.takeIf { position.index == normalized.length }?.time
    }
    return epochMillis?.toString() ?: normalized
}
