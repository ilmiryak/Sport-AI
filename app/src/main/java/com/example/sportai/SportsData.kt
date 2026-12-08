package com.example.sportai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SportEvent(
    val id: String,
    val sport: String,
    val league: String,
    val name: String,
    val startTime: String,
    val status: String,
    val homeName: String,
    val awayName: String,
    val homeScore: String?,
    val awayScore: String?,
    val source: String
)

data class FeedResult(
    val events: List<SportEvent>,
    val source: String,
    val updatedAt: String,
    val message: String? = null
)

class EspnScoreboardProvider {
    private val cache = mutableMapOf<String, Pair<Long, FeedResult>>()

    suspend fun load(sport: String): FeedResult {
        synchronized(cache) {
            val cached = cache[sport]
            if (cached != null && System.currentTimeMillis() - cached.first < 60_000L) {
                return cached.second
            }
        }
        val result = withContext(Dispatchers.IO) {
        val path = when (sport) {
            "Футбол" -> "soccer/eng.1"
            "Теннис" -> "tennis/atp"
            "Хоккей" -> "hockey/nhl"
            else -> return@withContext FeedResult(emptyList(), "ESPN Scoreboard", now(), "Выберите конкретный вид спорта.")
        }
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "SPORT-MASTER-AI-Android/1.0")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext FeedResult(emptyList(), "ESPN Scoreboard", now(), "Источник вернул HTTP $code.")
            }
            val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val eventsJson = root.optJSONArray("events")
            val events = mutableListOf<SportEvent>()
            if (eventsJson != null) {
                for (i in 0 until eventsJson.length()) {
                    val event = eventsJson.optJSONObject(i) ?: continue
                    val competition = event.optJSONArray("competitions")?.optJSONObject(0)
                    val competitors = competition?.optJSONArray("competitors")
                    var homeName = ""
                    var awayName = ""
                    var homeScore: String? = null
                    var awayScore: String? = null
                    if (competitors != null) {
                        for (j in 0 until competitors.length()) {
                            val competitor = competitors.optJSONObject(j) ?: continue
                            val teamName = competitor.optJSONObject("team")?.optString("displayName").orEmpty()
                            val score = competitor.optString("score").takeIf { it.isNotBlank() && it != "null" }
                            if (competitor.optString("homeAway") == "home") {
                                homeName = teamName
                                homeScore = score
                            } else {
                                awayName = teamName
                                awayScore = score
                            }
                        }
                    }
                    val status = event.optJSONObject("status")?.optJSONObject("type")?.optString("shortDetail").orEmpty()
                    events.add(
                        SportEvent(
                            id = event.optString("id", "$sport-$i"),
                            sport = sport,
                            league = sport,
                            name = event.optString("name", "Событие"),
                            startTime = event.optString("date"),
                            status = status.ifBlank { "В расписании" },
                            homeName = homeName,
                            awayName = awayName,
                            homeScore = homeScore,
                            awayScore = awayScore,
                            source = "ESPN"
                        )
                    )
                }
            }
            FeedResult(events, "ESPN Scoreboard", now(), if (events.isEmpty()) "Источник доступен, но сейчас не вернул событий для этой дисциплины." else null)
        } catch (e: Exception) {
            FeedResult(emptyList(), "ESPN Scoreboard", now(), "Не удалось получить данные: ${e.message ?: "ошибка сети"}")
        } finally {
            connection?.disconnect()
        }
        }
        synchronized(cache) { cache[sport] = System.currentTimeMillis() to result }
        return result
    }

    private fun now(): String = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date())
}
