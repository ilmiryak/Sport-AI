package com.example.sportai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AnalyticsPanel = Color(0xFF1B222B)
private val AnalyticsMuted = Color(0xFF9AA6B2)
private val AnalyticsAccent = Color(0xFF35D07F)

fun LazyListScope.AnalyticsSection(
    events: List<SportEvent>,
    selectedSport: String,
    onSportSelected: (String) -> Unit,
    showOdds: Boolean = true
) {
    val sports = listOf("Футбол", "Теннис", "Хоккей")
    val sportEvents = events.filter { it.sport == selectedSport }
    val teams = sportEvents.flatMap { listOf(it.homeName, it.awayName) }
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
        .take(6)
    val oddsEvents = if (showOdds) sportEvents
        .filter { !it.betBoomOddsJson.isNullOrBlank() }
        .let { sortEventsByStartTime(it) }
        .take(10) else emptyList()
    val predictionEvents = sportEvents.filter { event ->
        !MatchStatus.isCompleted(event) &&
            !MatchStatus.isUnavailable(event) &&
            (eventStartTimeEpochMillis(event.startTime)?.let { it > System.currentTimeMillis() } == true)
    }.let { sortEventsByStartTime(it) }.take(10)

    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Вид спорта", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sports.forEach { sport ->
                    FilterChip(
                        selected = selectedSport == sport,
                        onClick = { onSportSelected(sport) },
                        label = { Text(sport) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF263B32),
                            selectedLabelColor = AnalyticsAccent,
                            labelColor = AnalyticsMuted
                        )
                    )
                }
            }
        }
    }

    if (selectedSport == "Футбол") {
        item(key = "football-elo-archive") { FootballHistoryCard() }
    }

    item { AnalyticsSectionTitle("ПРЕДСТОЯЩИЕ МАТЧИ", predictionEvents.size) }
    if (predictionEvents.isEmpty()) {
        item { AnalyticsEmptyState("Нет предстоящих матчей для оценки.") }
    } else {
        items(predictionEvents, key = { "prediction-" + it.id }) { event ->
            if (selectedSport == "Теннис") {
                val assessment = remember(event, sportEvents) {
                    TennisPredictionCalculator.predict(event, sportEvents)
                }
                TennisPredictionCard(event, assessment)
            } else {
                val assessment = remember(event, sportEvents) {
                    MatchPredictionCalculator.predict(event, sportEvents)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MatchPredictionCard(event, assessment)
                    if (selectedSport == "Футбол") FootballEstimate(event, sportEvents)
                }
            }
        }
    }

    if (showOdds) {
        item { AnalyticsSectionTitle("КОЭФФИЦИЕНТЫ БУКМЕКЕРОВ", oddsEvents.size) }
        if (oddsEvents.isEmpty()) {
            item { AnalyticsEmptyState("Для этих матчей коэффициенты не найдены у подключённых букмекеров.") }
        } else {
            items(oddsEvents, key = { "betboom-${it.id}" }) { event ->
                BetBoomOddsBlock(event, compact = true)
            }
        }
    }

    item { AnalyticsSectionTitle("КАЧЕСТВО МОДЕЛИ") }
    if (selectedSport == "Теннис") {
        item {
            val backtest = remember(sportEvents) { TennisPredictionBacktest.evaluate(sportEvents) }
            TennisBacktestCard(backtest)
        }
    } else {
        item {
            val backtest = remember(sportEvents, selectedSport) {
                MatchPredictionBacktest.evaluate(sportEvents, selectedSport)
            }
            MatchBacktestCard(backtest)
        }
    }

    item { AnalyticsSectionTitle("ФОРМА КОМАНД", teams.size) }
    if (teams.isEmpty()) {
        item { AnalyticsEmptyState("Нет сохранённых завершённых матчей с полным счётом.") }
    } else {
        items(teams, key = { "form-$it" }) { team ->
            val summary = remember(team, sportEvents) {
                MatchStatistics.summarize(team, sportEvents, 10)
            }
            AnalyticsCard {
                Text(team, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (summary.matches == 0) {
                    Text("Нет завершённых матчей с полным счётом", color = AnalyticsMuted, fontSize = 12.sp)
                } else if (selectedSport == "Теннис") {
                    Text(
                        "${summary.matches} матчей  ·  ${summary.wins} побед  ·  ${summary.losses} поражений",
                        color = AnalyticsMuted, fontSize = 12.sp
                    )
                    Text(
                        "Победы ${summary.winRate.toInt()}%  ·  Поражения ${summary.lossRate.toInt()}%",
                        color = AnalyticsAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(
                        "${summary.matches} матчей  ·  ${summary.wins} побед  ·  ${summary.draws} ничьих  ·  ${summary.losses} поражений",
                        color = AnalyticsMuted, fontSize = 12.sp
                    )
                    Text(
                        "Победы ${summary.winRate.toInt()}%  ·  Ничьи ${summary.drawRate.toInt()}%  ·  Поражения ${summary.lossRate.toInt()}%",
                        color = AnalyticsAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    item {
        Text(
            "Оценки экспериментальные и не гарантируют результат. Коэффициенты отображаются только при подтверждённом совпадении линии BetBoom.",
            color = AnalyticsMuted, fontSize = 10.sp, lineHeight = 14.sp,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }
}

@Composable
private fun AnalyticsSectionTitle(title: String, count: Int? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = AnalyticsMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        if (count != null) Text(count.toString(), color = AnalyticsMuted, fontSize = 11.sp)
    }
}

@Composable
private fun AnalyticsEmptyState(message: String) {
    Text(message, color = AnalyticsMuted, fontSize = 12.sp, lineHeight = 17.sp,
        modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun AnalyticsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = AnalyticsPanel),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            content()
        }
    }
}

@Composable
private fun MatchPredictionCard(event: SportEvent, assessment: MatchPredictionAssessment) {
    val prediction = assessment.prediction
    AnalyticsCard {
        Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(event.league, color = AnalyticsMuted, fontSize = 10.sp)
        if (prediction == null) {
            Text(
                "Недостаточно истории этой лиги у этого источника: ${event.homeName} — ${assessment.homeSampleSize}/5, ${event.awayName} — ${assessment.awaySampleSize}/5.",
                color = Color(0xFFFFC857), fontSize = 11.sp
            )
        } else {
            Text(
                "Ожидаемый счёт  ${String.format(java.util.Locale.US, "%.2f : %.2f", prediction.expectedHomeGoals, prediction.expectedAwayGoals)}",
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            Text(
                if (prediction.isHockey) "П1 ${prediction.homeWinPercent.toInt()}%  ·  П2 ${prediction.awayWinPercent.toInt()}%"
                else "П1 ${prediction.homeWinPercent.toInt()}%  ·  X ${prediction.drawPercent.toInt()}%  ·  П2 ${prediction.awayWinPercent.toInt()}%",
                color = AnalyticsAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            Text(
                "ТБ ${prediction.totalLine}: ${prediction.overPercent.toInt()}%  ·  Фора −1.5: ${prediction.homeMinusOnePointFivePercent.toInt()}%",
                color = AnalyticsMuted, fontSize = 11.sp
            )
            Text("Выборка: ${assessment.homeSampleSize}/${assessment.awaySampleSize}. Эта лига и источник. Футбол — только FT. Модель не откалибрована.",
                color = AnalyticsMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun MatchBacktestCard(summary: MatchBacktestSummary) {
    AnalyticsCard {
        if (summary.evaluatedMatches == 0) {
            Text("Недостаточно истории для проверки. Завершённых матчей: ${summary.completedCandidates}.",
                color = AnalyticsMuted, fontSize = 12.sp)
        } else {
            Text("Проверено ${summary.evaluatedMatches} из ${summary.completedCandidates} матчей",
                color = AnalyticsMuted, fontSize = 12.sp)
            Text("Точность исхода ${String.format(java.util.Locale.US, "%.1f%%", summary.accuracyPercent)}",
                color = AnalyticsAccent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Brier: исход ${String.format(java.util.Locale.US, "%.3f", summary.outcomeBrierScore)} · тотал ${String.format(java.util.Locale.US, "%.3f", summary.totalsBrierScore)} · фора ${String.format(java.util.Locale.US, "%.3f", summary.handicapBrierScore)}",
                color = AnalyticsMuted, fontSize = 10.sp)
        }
        Text("Только локальная история устройства; выборка может быть неполной.",
            color = AnalyticsMuted, fontSize = 10.sp)
    }
}

@Composable
private fun TennisPredictionCard(event: SportEvent, assessment: TennisPredictionAssessment) {
    val prediction = assessment.prediction
    AnalyticsCard {
        Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(event.league, color = AnalyticsMuted, fontSize = 10.sp)
        if (prediction == null) {
            Text("Недостаточно истории: ${assessment.homeSampleSize}/3 и ${assessment.awaySampleSize}/3 матчей.",
                color = Color(0xFFFFC857), fontSize = 11.sp)
        } else {
            Text("Вероятность Elo  ${prediction.homeWinPercent.toInt()}%  ·  ${prediction.awayWinPercent.toInt()}%",
                color = AnalyticsAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Text("Рейтинг  ${prediction.homeRating.toInt()}  ·  ${prediction.awayRating.toInt()}",
                color = AnalyticsMuted, fontSize = 11.sp)
            Text("История: ${prediction.homeSampleSize}/${prediction.awaySampleSize}. Модель экспериментальная.",
                color = AnalyticsMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun TennisBacktestCard(summary: TennisBacktestSummary) {
    AnalyticsCard {
        if (summary.evaluatedMatches == 0) {
            Text("Недостаточно истории. Матчей-кандидатов: ${summary.completedCandidates}.",
                color = AnalyticsMuted, fontSize = 12.sp)
        } else {
            Text("Проверено ${summary.evaluatedMatches} из ${summary.completedCandidates} матчей",
                color = AnalyticsMuted, fontSize = 12.sp)
            Text("Точность победителя ${String.format(java.util.Locale.US, "%.1f%%", summary.accuracyPercent)}",
                color = AnalyticsAccent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Brier Elo ${String.format(java.util.Locale.US, "%.3f", summary.brierScore)} · база 50/50 ${String.format(java.util.Locale.US, "%.3f", summary.baselineBrierScore)}",
                color = AnalyticsMuted, fontSize = 10.sp)
        }
        Text("Проверка по сохранённой истории; выборка неполная.",
            color = AnalyticsMuted, fontSize = 10.sp)
    }
}

private val archiveLabels = mapOf("validation" to "Проверка", "all" to "Все", "en" to "Англия", "es" to "Испания",
    "de" to "Германия", "it" to "Италия", "fr" to "Франция")

@Composable
private fun FootballHistoryCard() {
    val assets = LocalContext.current.applicationContext.assets
    val reports by produceState<List<FootballElo.Report>?>(null, assets) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("football-elo.txt").bufferedReader().use { FootballElo.evaluate(it) }
            } catch (_: java.io.IOException) { emptyList() }
              catch (_: IllegalArgumentException) { emptyList() }
              catch (_: java.time.DateTimeException) { emptyList() }
              catch (_: IndexOutOfBoundsException) { emptyList() }
        }
    }
    var selected by remember { mutableStateOf("validation") }
    AnalyticsCard {
        Text("Elo  ·  Проверка на истории", color = Color.White, fontWeight = FontWeight.Bold)
        val current = reports?.find { it.league == selected }
        if (current == null) {
            Text(if (reports == null) "Считаем по дням…" else "Архив не прошёл проверку",
                color = AnalyticsMuted, fontSize = 12.sp)
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                reports.orEmpty().sortedByDescending { it.league == "validation" }.forEach { report ->
                    FilterChip(selected = report.league == selected, onClick = { selected = report.league },
                        label = { Text(archiveLabels.getValue(report.league)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF263B32),
                            selectedLabelColor = AnalyticsAccent,labelColor = AnalyticsMuted))
                }
            }
            Text(if (current.league == "validation") "2023/24 и 2024/25 · вне подбора параметров"
                 else "Включает сезоны подбора параметров", color = AnalyticsMuted, fontSize = 12.sp)
            Text("Сезонов лиг: ${current.seasons}  ·  Матчей: ${current.games}  ·  Оценок: ${current.tested}",
                color = AnalyticsMuted, fontSize = 12.sp)
            fun line(name: String, loss: Double, brier: Double) =
                String.format(Locale.US, "%s   ·   Log loss %.4f   ·   Brier %.4f",name,loss,brier)
            Text(String.format(Locale.US, "Угадан исход   %.2f%%   ·   раньше %.2f%%",
                100.0 * current.hits / current.tested, 100.0 * current.oldHits / current.tested),
                color = Color.White, fontSize = 14.sp)
            Text(line("Elo 2",current.loss,current.brier), color = AnalyticsAccent, fontSize = 13.sp)
            Text(line("Elo 1",current.oldLoss,current.oldBrier),color = Color.White,fontSize = 13.sp)
            Text(line("Частоты",current.referenceLoss,current.referenceBrier),color = Color.White,fontSize = 13.sp)
            Text("Для Log loss и Brier меньше — лучше. Каждый прогноз учитывает только предыдущие дни. Минимум 5 игр у каждой команды. Сравнение с частотами исходов лиги, без коэффициентов.",
                color = AnalyticsMuted,fontSize = 12.sp,lineHeight = 16.sp)
            Text("OpenFootball · CC0 · полные сезоны в архиве 2020/21–2024/25",
                color = AnalyticsMuted,fontSize = 11.sp)
        }
    }
}

@Composable
private fun FootballEstimate(event: SportEvent, events: List<SportEvent>) {
    val result by produceState<FootballElo.Estimate?>(null,event,events) {
        value = withContext(Dispatchers.Default) { FootballElo.upcoming(event,events,System.currentTimeMillis()) }
    }
    val estimate = result
    if (estimate == null) {
        Text("Elo · нет оценки для этой лиги или выборки", color = AnalyticsMuted, fontSize = 11.sp)
    } else {
        val p = estimate.probabilities
        Text(String.format(Locale.US,"Elo 2   П1 %.1f%%   Х %.1f%%   П2 %.1f%%",100*p[0],100*p[1],100*p[2]),
            color = AnalyticsAccent,fontSize = 13.sp)
        Text("Локальная история сезона · игр ${estimate.homeGames} / ${estimate.awayGames} · выборка может быть неполной",
            color = AnalyticsMuted,fontSize = 11.sp)
    }
}
