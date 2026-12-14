package com.example.sportai

import java.io.Reader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.ln
import kotlin.math.pow

internal object FootballElo {
    data class Game(val day: LocalDate, val home: String, val away: String, val hg: Int, val ag: Int)
    data class Estimate(val probabilities: List<Double>, val homeGames: Int, val awayGames: Int)
    data class Report(val league: String, val seasons: Int, val games: Int, val tested: Int,
                      val loss: Double, val referenceLoss: Double, val brier: Double, val referenceBrier: Double,
                      val oldLoss: Double, val oldBrier: Double, val hits: Int, val oldHits: Int)

    private class Season(private val legacy: Boolean = false) {
        val rating = mutableMapOf<String, Double>()
        val played = mutableMapOf<String, Int>()
        val counts = intArrayOf(1,1,1)
        fun reference() = counts.map { it.toDouble() / counts.sum() }
        fun strength(h: String, a: String) = 1.0 / (1 + 10.0.pow(
            (rating.getOrDefault(a, 0.0) - rating.getOrDefault(h, 0.0) - 60) / 400))
        fun estimate(h: String, a: String): Estimate? {
            val x = played[h] ?: 0
            val y = played[a] ?: 0
            if (minOf(x,y) < 5) return null
            // Selected on 2020/21–2022/23 only. Smooth the early draw rate and
            // reduce it for mismatched teams. Keep the update scale at 400.
            val p = if (legacy) strength(h,a) else 1.0 / (1 + 10.0.pow(
                (rating.getValue(a) - rating.getValue(h) - 60) / 340))
            val draw = if (legacy) reference()[1] else
                (counts[1] + 10.0) / (counts.sum() + 40) * (1 - 0.65 * (2*p-1).pow(2))
            return Estimate(listOf((1-draw)*p, draw, (1-draw)*(1-p)), x, y)
        }
        fun replay(games: List<Game>, observe: (Int, List<Double>, List<Double>) -> Unit) {
            for (day in games.groupBy { it.day }.toSortedMap().values) {
                val changes = mutableMapOf<String, Double>()
                val outcomes = IntArray(3)
                for ((_,h,a,hg,ag) in day) {
                    require(h != a && h.isNotBlank() && a.isNotBlank() && hg >= 0 && ag >= 0)
                    val result = 1 - hg.compareTo(ag)
                    estimate(h,a)?.let { observe(result, it.probabilities, reference()) }
                    val delta = (if (legacy) 20 else 44) * (1 - result * 0.5 - strength(h,a))
                    require(changes.put(h,delta) == null && changes.put(a,-delta) == null)
                    outcomes[result]++
                }
                for ((team,delta) in changes) {
                    rating[team] = (rating[team] ?: 0.0) + delta
                    played[team] = (played[team] ?: 0) + 1
                }
                counts.indices.forEach { counts[it] += outcomes[it] }
            }
        }
    }

    private class Metrics {
        var seasons = 0
        var games = 0
        var n = 0
        val loss = DoubleArray(3)
        val brier = DoubleArray(3)
        val hits = IntArray(3)
        fun add(result: Int, elo: List<Double>, base: List<Double>, old: List<Double>) {
            n++
            listOf(elo,base,old).forEachIndexed { index, p ->
                if (p.indices.maxByOrNull { p[it] } == result) hits[index]++
                loss[index] -= ln(p[result])
                brier[index] += p.indices.sumOf { (p[it] - (if (it == result) 1.0 else 0.0)).pow(2) }
            }
        }
        fun report(key: String): Report {
            require(n > 0)
            return Report(key,seasons,games,n,loss[0]/n,loss[1]/n,brier[0]/n,brier[1]/n,loss[2]/n,brier[2]/n,hits[0],hits[2])
        }
    }

    fun evaluate(reader: Reader): List<Report> {
        val metrics = linkedMapOf("all" to Metrics())
        val seen = mutableSetOf<String>()
        val games = mutableListOf<Game>()
        var teams = emptyList<String>()
        var league = ""
        var heldOut = false
        fun finish() {
            if (teams.isEmpty()) return
            require(teams.distinct().size == teams.size && games.size == teams.size * (teams.size-1))
            require(games.map { it.home to it.away }.toSet().size == games.size)
            val targets = mutableListOf(metrics.getValue("all"), metrics.getOrPut(league) { Metrics() })
            if (heldOut) targets.add(metrics.getOrPut("validation") { Metrics() })
            targets.forEach { it.seasons++; it.games += games.size }
            val old = mutableListOf<List<Double>>()
            Season(legacy = true).replay(games) { _, forecast, _ -> old.add(forecast) }
            var index = 0
            Season().replay(games) { result, elo, base ->
                val previous = old[index++]
                targets.forEach { it.add(result,elo,base,previous) }
            }
            require(index == old.size)
            games.clear()
        }
        reader.forEachLine { line ->
            if (!line.startsWith("#")) {
                val v = line.split('|')
                if (v.size > 5) {
                    finish()
                    require(seen.add(v[0]+v[1]) && v.size in listOf(20,22))
                    heldOut = v[0] in setOf("2023-24", "2024-25")
                    league = v[1]
                    teams = v.drop(2)
                } else {
                    require(v.size == 5)
                    games += Game(LocalDate.parse(v[0]),teams[v[1].toInt()],teams[v[2].toInt()],v[3].toInt(),v[4].toInt())
                }
            }
        }
        finish()
        return metrics.map { it.value.report(it.key) }
    }

    private val leagues = setOf("English Premier League","Premier League (England)","Spanish La Liga",
        "La Liga","Italian Serie A","German Bundesliga","French Ligue 1")
    private fun day(event: SportEvent) = eventStartTimeEpochMillis(event.startTime)?.let {
        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
    }

    // Only observed current-season league results. Never join clubs across sources by fuzzy name.
    fun upcoming(event: SportEvent, events: List<SportEvent>, now: Long): Estimate? {
        val supported = event.league in leagues ||
            (event.source == "SportAPI.ai" && event.league == "Premier League")
        if (event.sport != "Футбол" || !supported || event.source.isBlank() ||
            event.status.lowercase() !in setOf("scheduled","ns","upcoming") ||
            event.homeName == event.awayName || (eventStartTimeEpochMillis(event.startTime) ?: 0L) <= now) return null
        val target = day(event) ?: return null
        val start = LocalDate.of(if (target.monthValue >= 7) target.year else target.year-1,7,1)
        val games = events.mapNotNull { e ->
            if (e.id == event.id || e.sport != event.sport || e.league != event.league ||
                e.source != event.source || !e.status.equals("FT", true)) return@mapNotNull null
            val d = day(e) ?: return@mapNotNull null
            if (d < start || d >= target || (eventStartTimeEpochMillis(e.startTime) ?: Long.MAX_VALUE) >= now)
                return@mapNotNull null
            Game(d,e.homeName,e.awayName,e.homeScore?.toIntOrNull() ?: return@mapNotNull null,
                e.awayScore?.toIntOrNull() ?: return@mapNotNull null)
        }.distinct()
        if (games.distinctBy { it.home to it.away }.size != games.size) return null
        val season = Season()
        try { season.replay(games) { _,_,_ -> } } catch (_: IllegalArgumentException) { return null }
        return season.estimate(event.homeName,event.awayName)
    }
}
