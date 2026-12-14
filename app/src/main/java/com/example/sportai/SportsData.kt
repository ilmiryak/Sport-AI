package com.example.sportai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    val source: String,
    val betBoomOddsJson: String? = null,
    val tennisGamesScore: String? = null
)

data class FeedResult(
    val events: List<SportEvent>,
    val source: String,
    val updatedAt: String,
    val message: String? = null
)


data class BetBoomOddsLine(val argument: Double, val factor: Double)
data class BetBoomOddsSelection(
    val label: String,
    val factor: Double?,
    val lines: List<BetBoomOddsLine>
)
data class BetBoomOddsMarket(
    val key: String,
    val label: String,
    val status: String?,
    val suspended: Boolean,
    val selections: List<BetBoomOddsSelection>
)
data class BetBoomOdds(
    val updatedAt: Long?,
    val isBettingActive: Boolean,
    val markets: List<BetBoomOddsMarket>
)

private const val BETBOOM_MAX_AGE_MS = 3 * 60 * 60 * 1000L

fun isBetBoomOddsFresh(updatedAt: Long?, now: Long = System.currentTimeMillis()): Boolean {
    if (updatedAt == null) return false
    val age = now - updatedAt
    return age in 0..BETBOOM_MAX_AGE_MS
}

fun parseBetBoomOdds(raw: String?): BetBoomOdds? = runCatching {
    if (raw.isNullOrBlank()) return@runCatching null
    val root = JSONObject(raw)
    val marketsObject = root.optJSONObject("markets") ?: return@runCatching null
    val markets = mutableListOf<BetBoomOddsMarket>()
    val marketKeys = marketsObject.keys()
    while (marketKeys.hasNext()) {
        val key = marketKeys.next()
        val market = marketsObject.optJSONObject(key) ?: continue
        val marketName = market.optJSONObject("name")?.optString("ru")
            ?.takeIf { it.isNotBlank() } ?: key
        val stakes = market.optJSONObject("stakes")
        val stakeKeys = market.optJSONArray("stakeKeys")
        val orderedKeys = mutableListOf<String>()
        if (stakeKeys != null) {
            for (index in 0 until stakeKeys.length()) {
                stakeKeys.optString(index).takeIf { it.isNotBlank() }?.let(orderedKeys::add)
            }
        }
        if (orderedKeys.isEmpty() && stakes != null) {
            val iterator = stakes.keys()
            while (iterator.hasNext()) orderedKeys.add(iterator.next())
        }
        val selections = orderedKeys.mapNotNull { stakeKey ->
            val stake = stakes?.optJSONObject(stakeKey) ?: return@mapNotNull null
            val label = stake.optJSONObject("name")?.optString("ru")
                ?.takeIf { it.isNotBlank() } ?: stakeKey
            val factor = if (stake.has("factor") && !stake.isNull("factor")) {
                stake.optDouble("factor").takeIf { it.isFinite() && it > 1.0 }
            } else null
            val lines = mutableListOf<BetBoomOddsLine>()
            val lineArray = stake.optJSONArray("lines")
            if (lineArray != null) {
                for (lineIndex in 0 until lineArray.length()) {
                    val line = lineArray.optJSONObject(lineIndex) ?: continue
                    val lineFactor = line.optDouble("factor", -1.0)
                    val argument = line.optDouble("argument", Double.NaN)
                    if (lineFactor.isFinite() && lineFactor > 1.0 && argument.isFinite()) {
                        lines += BetBoomOddsLine(argument, lineFactor)
                    }
                }
            }
            BetBoomOddsSelection(label, factor, lines)
        }
        val marketStatus = market.optString("status")
            .takeIf { it.isNotBlank() && it != "null" }
        val normalizedMarketStatus = marketStatus.orEmpty().trim().lowercase(Locale.ROOT)
        val isSuspended = market.optBoolean("suspended", false) ||
            normalizedMarketStatus in setOf("suspended", "closed", "blocked", "paused", "отменён", "закрыт")
        markets += BetBoomOddsMarket(
            key = key,
            label = marketName,
            status = marketStatus,
            suspended = isSuspended,
            selections = selections
        )
    }
    BetBoomOdds(
        updatedAt = if (root.has("updatedAt") && !root.isNull("updatedAt")) root.optLong("updatedAt") else null,
        isBettingActive = root.optBoolean("isBettingActive", true),
        markets = markets
    )
}.getOrNull()


/**
 * Chooses the newest valid BetBoom odds payload. A payload without a provider
 * timestamp must not replace a saved payload whose timestamp is known.
 */
internal fun preferLatestBetBoomOdds(existingRaw: String?, incomingRaw: String?): String? {
    val existing = existingRaw?.takeIf { it.isNotBlank() }
    val incoming = incomingRaw?.takeIf { it.isNotBlank() } ?: return existing
    if (existing == null) return incoming

    val existingOdds = parseBetBoomOdds(existing)
    val incomingOdds = parseBetBoomOdds(incoming)
    if (incomingOdds == null) return existing
    if (existingOdds == null) return incoming

    val existingTimestamp = existingOdds.updatedAt
    val incomingTimestamp = incomingOdds.updatedAt
    return if (
        existingTimestamp != null &&
        (incomingTimestamp == null || incomingTimestamp < existingTimestamp)
    ) existing else incoming
}

interface SportsDataSource {
    val sourceName: String
    /** Primary sources should be used immediately when they already have usable upcoming events. */
    val isPrimary: Boolean get() = false
    suspend fun load(sport: String): FeedResult
    fun invalidateCache(sport: String) = Unit
}

class EspnScoreboardProvider : SportsDataSource {
    override val sourceName: String = "ESPN Scoreboard"
    private val cache = mutableMapOf<String, Pair<Long, FeedResult>>()

    override fun invalidateCache(sport: String) {
        synchronized(cache) { cache.remove(sport) }
    }

    override suspend fun load(sport: String): FeedResult {
        synchronized(cache) {
            val cached = cache[sport]
            if (cached != null && System.currentTimeMillis() - cached.first < 60_000L) {
                return cached.second
            }
        }

        val leagues = when (sport) {
            "Футбол" -> listOf(
                "eng.1" to "Английская Премьер-лига",
                "esp.1" to "Испанская Ла Лига",
                "ger.1" to "Бундеслига",
                "ita.1" to "Серия А",
                "fra.1" to "Лига 1",
                "uefa.champions" to "Лига чемпионов"
            )
            "Теннис" -> listOf("atp" to "ATP", "wta" to "WTA")
            "Хоккей" -> listOf("nhl" to "NHL")
            else -> return FeedResult(emptyList(), "ESPN Scoreboard", now(), "Выберите конкретный вид спорта.")
        }

        val results = coroutineScope {
            leagues.map { (leagueCode, leagueName) ->
                async { loadLeague(sport, leagueCode, leagueName) }
            }.awaitAll()
        }

        val events = results.flatMap { it.events }.distinctBy { it.id }
            .let { sortEventsByStartTime(it) }
        val errors = results.mapNotNull { it.message }.distinct()
        val message = when {
            errors.isNotEmpty() -> summarizeEspnErrors(errors)
            events.isNotEmpty() -> null
            else -> "Источник доступен, но сейчас не вернул событий."
        }
        val result = FeedResult(events, "ESPN Scoreboard", now(), message)
        synchronized(cache) { cache[sport] = System.currentTimeMillis() to result }
        return result
    }

    private suspend fun loadLeague(
        sport: String,
        leagueCode: String,
        leagueName: String
    ): FeedResult = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val category = when (sport) {
                "Футбол" -> "soccer"
                "Теннис" -> "tennis"
                else -> "hockey"
            }
            val endpoint = "https://site.api.espn.com/apis/site/v2/sports/$category/$leagueCode/scoreboard"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "SPORT-MASTER-AI-Android/1.0")
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext FeedResult(emptyList(), "ESPN", now(), "$leagueName: HTTP $code.")
            }

            val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (sport == "Теннис") {
                return@withContext FeedResult(parseEspnTennisScoreboard(root.toString(), leagueName), "ESPN", now())
            }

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
                            val participant = participantName(competitor)
                            val score = competitor.optString("score")
                                .takeIf { it.isNotBlank() && it != "null" }

                            when (competitor.optString("homeAway").lowercase()) {
                                "home" -> {
                                    homeName = participant
                                    homeScore = score
                                }
                                "away" -> {
                                    awayName = participant
                                    awayScore = score
                                }
                                else -> {
                                    if (homeName.isBlank()) {
                                        homeName = participant
                                        homeScore = score
                                    } else if (awayName.isBlank()) {
                                        awayName = participant
                                        awayScore = score
                                    }
                                }
                            }
                        }
                    }

                    val status = event.optJSONObject("status")
                        ?.optJSONObject("type")
                        ?.optString("shortDetail")
                        .orEmpty()

                    events.add(
                        SportEvent(
                            id = event.optString("id", "$leagueCode-$i"),
                            sport = sport,
                            league = leagueName,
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

            FeedResult(events, "ESPN", now())
        } catch (e: Exception) {
            FeedResult(emptyList(), "ESPN", now(), "$leagueName: ${e.message ?: "ошибка сети"}.")
        } finally {
            connection?.disconnect()
        }
    }

    private fun participantName(competitor: JSONObject): String {
        val athlete = competitor.optJSONObject("athlete")
        val team = competitor.optJSONObject("team")
        return sequenceOf(
            competitor.optString("displayName"),
            competitor.optString("name"),
            athlete?.optString("displayName").orEmpty(),
            athlete?.optString("fullName").orEmpty(),
            team?.optString("displayName").orEmpty(),
            team?.optString("name").orEmpty()
        ).firstOrNull { it.isNotBlank() && it != "null" }.orEmpty()
    }

    private fun now(): String =
        SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date())
}


/** ESPN tennis boards nest matches inside tournament groupings, unlike team sports. */
internal fun parseEspnTennisScoreboard(payload: String, defaultLeague: String): List<SportEvent> {
    return try {
        val root = JSONObject(payload)
        val tournaments = root.optJSONArray("events") ?: return emptyList()
        val result = mutableListOf<SportEvent>()
        fun JSONObject.value(key: String): String =
            opt(key)?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: ""

        fun addMatch(c: JSONObject, tournament: String, group: String, fallbackId: String) {
            val players = c.optJSONArray("competitors") ?: return
            var home = ""
            var away = ""
            var homeScore: String? = null
            var awayScore: String? = null
            var homeLineScores: List<Pair<Int, Int?>> = emptyList()
            var awayLineScores: List<Pair<Int, Int?>> = emptyList()

            fun readLineScores(player: JSONObject): List<Pair<Int, Int?>> {
                val lines = player.optJSONArray("linescores") ?: return emptyList()
                return (0 until lines.length()).mapNotNull { index ->
                    val line = lines.optJSONObject(index) ?: return@mapNotNull null
                    val value = line.opt("value")?.toString()?.toIntOrNull()
                        ?: line.opt("displayValue")?.toString()?.toIntOrNull()
                        ?: return@mapNotNull null
                    val tiebreak = line.opt("tiebreak")?.toString()?.toIntOrNull()
                    value to tiebreak
                }
            }

            for (i in 0 until players.length()) {
                val player = players.optJSONObject(i) ?: continue
                val athlete = player.optJSONObject("athlete")
                val name = sequenceOf(
                    athlete?.value("displayName").orEmpty(),
                    athlete?.value("fullName").orEmpty(),
                    player.value("displayName"),
                    player.value("name")
                ).firstOrNull { it.isNotBlank() }.orEmpty()
                if (name.isBlank()) continue
                val side = player.value("homeAway").lowercase()
                val order = player.optInt("order", i + 1)
                val score = player.value("score").ifBlank { null }
                val lines = readLineScores(player)
                if (side == "home" || (side.isBlank() && order == 1)) {
                    home = name
                    homeScore = score
                    homeLineScores = lines
                } else if (side == "away" || (side.isBlank() && order == 2)) {
                    away = name
                    awayScore = score
                    awayLineScores = lines
                } else if (home.isBlank()) {
                    home = name
                    homeScore = score
                    homeLineScores = lines
                } else if (away.isBlank()) {
                    away = name
                    awayScore = score
                    awayLineScores = lines
                }
            }
            if (home.isBlank() || away.isBlank()) return

            var tennisGamesScore: String? = null
            if (homeLineScores.isNotEmpty() && awayLineScores.isNotEmpty()) {
                val setCount = minOf(homeLineScores.size, awayLineScores.size)
                var homeSets = 0
                var awaySets = 0
                val setScores = (0 until setCount).map { index ->
                    val h = homeLineScores[index]
                    val a = awayLineScores[index]
                    val homeTieBreak = h.second
                    val awayTieBreak = a.second
                    when {
                        h.first > a.first -> homeSets++
                        h.first < a.first -> awaySets++
                        homeTieBreak != null && awayTieBreak != null -> {
                            if (homeTieBreak > awayTieBreak) homeSets++ else if (homeTieBreak < awayTieBreak) awaySets++
                        }
                    }
                    val tieBreak = if (homeTieBreak != null && awayTieBreak != null) " ($homeTieBreak-$awayTieBreak)" else ""
                    "${h.first}-${a.first}$tieBreak"
                }
                homeScore = homeSets.toString()
                awayScore = awaySets.toString()
                tennisGamesScore = setScores.joinToString(", ").takeIf { it.isNotBlank() }
            }

            val statusType = c.optJSONObject("status")?.optJSONObject("type")
            val status = sequenceOf(
                statusType?.value("shortDetail").orEmpty(),
                statusType?.value("detail").orEmpty(),
                statusType?.value("description").orEmpty()
            ).firstOrNull { it.isNotBlank() } ?: "В расписании"
            val date = sequenceOf(c.value("date"), c.value("startDate"), c.value("startTime"))
                .firstOrNull { it.isNotBlank() }.orEmpty()
            val league = listOf(tournament, group).filter { it.isNotBlank() }
                .joinToString(" · ").ifBlank { defaultLeague }
            result += SportEvent(
                id = c.value("id").ifBlank { fallbackId },
                sport = "Теннис", league = league, name = "$home — $away",
                startTime = date, status = status, homeName = home, awayName = away,
                homeScore = homeScore, awayScore = awayScore, source = "ESPN",
                tennisGamesScore = tennisGamesScore
            )
        }

        for (eventIndex in 0 until tournaments.length()) {
            val event = tournaments.optJSONObject(eventIndex) ?: continue
            val tournament = event.value("name").ifBlank { defaultLeague }
            val groups = event.optJSONArray("groupings")
            if (groups != null && groups.length() > 0) {
                for (g in 0 until groups.length()) {
                    val grouping = groups.optJSONObject(g) ?: continue
                    val group = grouping.optJSONObject("grouping")?.value("displayName").orEmpty()
                    val matches = grouping.optJSONArray("competitions") ?: continue
                    for (i in 0 until matches.length()) {
                        val match = matches.optJSONObject(i) ?: continue
                        addMatch(match, tournament, group, event.value("id") + "-" + g + "-" + i)
                    }
                }
            } else {
                val matches = event.optJSONArray("competitions")
                if (matches != null) {
                    for (i in 0 until matches.length()) {
                        val match = matches.optJSONObject(i) ?: continue
                        addMatch(match, tournament, "", event.value("id") + "-" + i)
                    }
                } else if (event.has("competitors")) {
                    addMatch(event, tournament, "", event.value("id").ifBlank { "$eventIndex" })
                }
            }
        }
        result.distinctBy { it.id }
    } catch (_: Exception) {
        emptyList()
    }
}

/**
 * A later feed snapshot may omit scores or optional details that were present
 * in an earlier snapshot. Keep known results and details instead of erasing
 * the device's local match history during a refresh.
 */
internal fun mergePersistedEvent(existing: SportEvent?, incoming: SportEvent): SportEvent {
    if (existing == null) return incoming
    val existingIsCompleted = MatchStatus.isCompleted(existing)
    val incomingIsCompleted = MatchStatus.isCompleted(incoming)
    val incomingRegressesCompletedResult = existingIsCompleted && !incomingIsCompleted
    return incoming.copy(
        league = incoming.league.takeIf { it.isNotBlank() } ?: existing.league,
        name = incoming.name.takeIf { it.isNotBlank() } ?: existing.name,
        startTime = incoming.startTime.takeIf { it.isNotBlank() } ?: existing.startTime,
        status = when {
            incomingRegressesCompletedResult -> existing.status
            incoming.status.isBlank() -> existing.status
            else -> incoming.status
        },
        homeName = incoming.homeName.takeIf { it.isNotBlank() } ?: existing.homeName,
        awayName = incoming.awayName.takeIf { it.isNotBlank() } ?: existing.awayName,
        homeScore = if (incomingRegressesCompletedResult) existing.homeScore
            else incoming.homeScore?.takeIf { it.isNotBlank() } ?: existing.homeScore,
        awayScore = if (incomingRegressesCompletedResult) existing.awayScore
            else incoming.awayScore?.takeIf { it.isNotBlank() } ?: existing.awayScore,
        source = incoming.source.takeIf { it.isNotBlank() } ?: existing.source,
        betBoomOddsJson = if (incomingRegressesCompletedResult) existing.betBoomOddsJson
            else preferLatestBetBoomOdds(existing.betBoomOddsJson, incoming.betBoomOddsJson),
        tennisGamesScore = if (incomingRegressesCompletedResult) existing.tennisGamesScore
            else incoming.tennisGamesScore?.takeIf { it.isNotBlank() } ?: existing.tennisGamesScore
    )
}

internal fun summarizeEspnErrors(errors: List<String>): String {
    val forbidden = errors.count { it.endsWith("HTTP 403.") }
    if (forbidden == 0) return errors.joinToString("; ")
    val message = "Резервная лента · HTTP 403. Доступ запрещён для турниров: $forbidden."
    return (listOf(message) + errors.filterNot { it.endsWith("HTTP 403.") }).joinToString(" ")
}
