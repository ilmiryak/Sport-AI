package com.example.sportai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class BackendSportsDataSource(private val baseUrl: String) : SportsDataSource {
    override val sourceName: String = "SPORT MASTER AI Backend"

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
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "SPORT-MASTER-AI-Android/1.0")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return@withContext FeedResult(emptyList(), sourceName, "—", "Сервер данных ответил HTTP $code.")
            }
            parseBackendFeed(body, sport, sourceName)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            FeedResult(emptyList(), sourceName, "—", error.message ?: "Сервер данных временно недоступен.")
        } finally {
            connection?.disconnect()
        }
    }
}

internal fun parseBackendFeed(
    payload: String,
    sport: String,
    sourceName: String = "SPORT MASTER AI Backend"
): FeedResult {
    return try {
        val root = JSONObject(payload)
        val array = root.optJSONArray("events")
        val events = buildList {
            if (array != null) {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val home = item.optString("homeName").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    val away = item.optString("awayName").takeIf { it.isNotBlank() && it != "null" } ?: continue
                    add(
                        SportEvent(
                            id = id,
                            sport = item.optString("sport", sport).ifBlank { sport },
                            league = item.optString("league", "Турнир не указан"),
                            name = item.optString("name", "$home — $away"),
                            startTime = item.optString("startTime"),
                            status = item.optString("status", "Статус не указан"),
                            homeName = home,
                            awayName = away,
                            homeScore = item.optString("homeScore").takeIf { it.isNotBlank() && it != "null" },
                            awayScore = item.optString("awayScore").takeIf { it.isNotBlank() && it != "null" },
                            source = item.optString("source", sourceName)
                        )
                    )
                }
            }
        }
        FeedResult(
            events = events,
            source = root.optString("source", sourceName),
            updatedAt = root.optString("updatedAt", "—"),
            message = root.optString("message").takeIf { it.isNotBlank() && it != "null" }
        )
    } catch (_: Exception) {
        FeedResult(emptyList(), sourceName, "—", "Сервер вернул данные в неизвестном формате.")
    }
}
