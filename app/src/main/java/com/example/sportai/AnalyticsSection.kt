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
                MatchPredictionCard(event, assessment)
            }
        }
    }

    if (showOdds) {
        item { AnalyticsSectionTitle("КОЭФФИЦИЕНТЫ BETBOOM", oddsEvents.size) }
        if (oddsEvents.isEmpty()) {
            item { AnalyticsEmptyState("Для этих матчей линия BetBoom не найдена. Это не означает, что у других букмекеров коэффициентов нет.") }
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
                "Недостаточно истории: ${event.homeName} — ${assessment.homeSampleSize}/5, ${event.awayName} — ${assessment.awaySampleSize}/5.",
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
            Text("Выборка: ${assessment.homeSampleSize}/${assessment.awaySampleSize}. Модель не откалибрована.",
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
