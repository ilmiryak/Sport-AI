package com.example.sportai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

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
        val events = results.flatMap { it.events }.distinctBy { it.id }.sortedBy { it.startTime }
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
