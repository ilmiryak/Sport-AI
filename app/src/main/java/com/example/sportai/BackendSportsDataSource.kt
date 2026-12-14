package com.example.sportai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class BackendSportsDataSource(private val baseUrl: String) : SportsDataSource {
    override val sourceName: String = "SPORT MASTER AI Backend"
    override val isPrimary: Boolean = true

    override suspend fun load(sport: String): FeedResult = withContext(Dispatchers.IO) {
        val sportCode = when (sport) {
            "Футбол" -> "football"
            "Теннис" -> "tennis"
            "Хоккей" -> "hockey"
            else -> return@withContext FeedResult(emptyList(), sourceName, "—", "Неизвестный вид спорта.")
        }
        var connection: HttpURLConnection? = null
        try {
            val endpoint = "${baseUrl.trimEnd('/')}/v1/events?sport=$sportCode"
            for (attempt in 0..1) {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 12000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "SPORT-MASTER-AI-Android/1.0")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code in 502..504 && attempt == 0) {
                    connection.disconnect()
                    connection = null
                    Thread.sleep(500)
                    continue
                }
                if (code !in 200..299) {
                    val detail = if (code in listOf(401, 403, 429)) httpExplanation(code) else backendHttpErrorDetail(body)
                    val message = buildString {
                        append("Лента «$sport» · HTTP $code.")
                        if (!detail.isNullOrBlank()) append(" $detail")
                    }
                    return@withContext FeedResult(emptyList(), sourceName, "—", message)
                }
                return@withContext parseBackendFeed(body, sport, sourceName)
            }
            FeedResult(emptyList(), sourceName, "—", "Сервер данных временно недоступен после повторного запроса.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            FeedResult(emptyList(), sourceName, "—", error.message ?: "Сервер данных временно недоступен.")
        } finally {
            connection?.disconnect()
        }
    }
}

internal fun backendHttpErrorDetail(payload: String): String? {
    val trimmed = payload.trim()
    if (trimmed.isBlank()) return null
    val jsonDetail = runCatching {
        val error = JSONObject(trimmed)
        listOf("message", "detail", "error", "code")
            .firstNotNullOfOrNull { key -> error.optString(key).takeIf { it.isNotBlank() && it != "null" } }
    }.getOrNull()
    val detail = jsonDetail ?: trimmed
        .replace(Regex("<[^>]*>"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    return detail.take(180).takeIf { it.isNotBlank() }
}

private fun parseOddsTimestamp(value: String): Long? {
    val normalized = value.trim()
    if (normalized.isEmpty()) return null
    // Accept ISO-8601 UTC and explicit offsets, including the colon form (+05:30).
    // ParsePosition prevents SimpleDateFormat from silently accepting trailing garbage.
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXX",
        "yyyy-MM-dd'T'HH:mm:ssXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssX"
    )
    return patterns.firstNotNullOfOrNull { pattern ->
        runCatching {
            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val position = java.text.ParsePosition(0)
            parser.parse(normalized, position)
                ?.takeIf { position.index == normalized.length }
                ?.time
        }.getOrNull()
    }
}

internal fun parseBackendFeed(
    payload: String,
    sport: String,
    sourceName: String = "SPORT MASTER AI Backend"
): FeedResult {
    return try {
        val root = JSONObject(payload.trim())
        val array = root.optJSONArray("events")
        val events = mutableListOf<SportEvent>()

        fun JSONObject.stringValue(key: String, fallback: String = ""): String {
            if (!has(key) || isNull(key)) return fallback
            return opt(key)?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: fallback
        }

        if (array != null) {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.stringValue("id")
                val home = item.stringValue("homeName")
                val away = item.stringValue("awayName")
                // Ignore incomplete records instead of displaying a broken event.
                if (id.isBlank() || home.isBlank() || away.isBlank()) continue

                // The Worker publishes the odds snapshot timestamp at feed level.
                // Copy it into each odds object so the UI can enforce the freshness limit.
                val betBoomOdds = item.optJSONObject("betBoomOdds")
                if (betBoomOdds != null && !betBoomOdds.has("updatedAt")) {
                    val snapshotTime = root.stringValue("oddsUpdatedAt")
                        .takeIf { it.isNotBlank() }
                        ?.let(::parseOddsTimestamp)
                    if (snapshotTime != null) betBoomOdds.put("updatedAt", snapshotTime)
                }

                events += SportEvent(
                    id = id,
                    sport = item.stringValue("sport", sport),
                    league = item.stringValue("league", "Турнир не указан"),
                    name = item.stringValue("name", "$home — $away"),
                    startTime = item.stringValue("startTime"),
                    status = item.stringValue("status", "Статус не указан"),
                    homeName = home,
                    awayName = away,
                    homeScore = item.stringValue("homeScore").ifBlank { null },
                    awayScore = item.stringValue("awayScore").ifBlank { null },
                    source = item.stringValue("source", sourceName),
                    betBoomOddsJson = betBoomOdds?.toString(),
                    tennisGamesScore = item.stringValue("tennisGamesScore").ifBlank { null }
                )
            }
        }

        FeedResult(
            events = events,
            source = root.stringValue("source", sourceName),
            updatedAt = root.stringValue("updatedAt", "—"),
            message = root.stringValue("message").ifBlank { null }
        )
    } catch (error: Exception) {
        FeedResult(
            emptyList(),
            sourceName,
            "—",
            "Сервер вернул данные в неизвестном формате: ${error.message ?: "ошибка разбора JSON"}"
        )
    }
}
