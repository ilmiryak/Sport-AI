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

        val results = coroutineScope {
            sources.map { source -> async {
                try {
                    source.load(sport)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    FeedResult(emptyList(), source.sourceName, "—", error.message ?: "Источник временно недоступен.")
                }
            } }.awaitAll()
        }
        val events = results.flatMap { it.events }.distinctBy { event ->
            val participants = listOf(
                normalizeParticipant(event.homeName),
                normalizeParticipant(event.awayName)
            ).filter { it.isNotBlank() }.sorted()
            if (participants.size == 2 && event.startTime.isNotBlank()) {
                "${event.sport.lowercase(Locale.ROOT)}|${normalizeEventTime(event.startTime)}|${participants.joinToString("|")}"
            } else {
                "${event.sport.lowercase(Locale.ROOT)}|id|${event.id}"
            }
        }.sortedBy { it.startTime }
        val messages = results.mapNotNull { it.message }.distinct()
        val names = results.map { it.source }.distinct()
        val message = when {
            events.isNotEmpty() && messages.isNotEmpty() -> "Часть источников сообщила о проблемах: ${messages.size}."
            events.isNotEmpty() -> null
            messages.isNotEmpty() -> messages.joinToString(" ")
            else -> "Источники доступны, но событий пока нет."
        }
        return FeedResult(events, names.joinToString(" + "), results.lastOrNull()?.updatedAt ?: "—", message)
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
