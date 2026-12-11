package com.example.sportai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
        .take(8)
    val oddsEvents = if (showOdds) sportEvents.filter { !it.betBoomOddsJson.isNullOrBlank() }.take(20) else emptyList()
    val predictionEvents = sportEvents.filter { event ->
        !MatchStatus.isCompleted(event) &&
            !MatchStatus.isUnavailable(event) &&
            (eventStartTimeEpochMillis(event.startTime)?.let { it > System.currentTimeMillis() } == true)
    }.sortedBy { eventStartTimeEpochMillis(it.startTime) ?: Long.MAX_VALUE }.take(20)

    item {
        Text("Вид спорта", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sports.forEach { sport ->
                FilterChip(
                    selected = selectedSport == sport,
                    onClick = { onSportSelected(sport) },
                    label = { Text(sport) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF263B32),
                        selectedLabelColor = Color(0xFF35D07F),
                        labelColor = Color(0xFF9AA6B2)
                    )
                )
            }
        }
    }

    item {
        AnalyticsInfoCard(
            "Форма команд",
            "Показаны результаты последних завершённых матчей из уже загруженных и сохранённых событий. Это описательная статистика, не прогноз."
        )
    }

    item {
        AnalyticsInfoCard(
            "Коэффициенты BetBoom",
            if (oddsEvents.isEmpty()) {
                "Для выбранного вида спорта пока нет подтверждённых линий BetBoom. Коэффициенты появятся только при совпадении матча с данными букмекера."
            } else {
                "Показываются последние сохранённые значения BetBoom. Устаревшие и закрытые линии остаются видимыми только с предупреждением; это не подтверждение текущей доступности ставок."
            }
        )
    }

    if (oddsEvents.isNotEmpty()) {
        items(oddsEvents, key = { "betboom-${it.id}" }) { event ->
            BetBoomOddsBlock(event, compact = false)
        }
    }

    item {
        AnalyticsInfoCard(
            if (selectedSport == "Теннис") "Экспериментальная оценка теннисного матча" else "Экспериментальная оценка матча",
            if (selectedSport == "Теннис") "Для тенниса используется базовый Elo-рейтинг по сохранённым завершённым матчам. Нужны минимум 3 более ранних матча для каждого игрока. Нет поправок на покрытие, турнир, травмы и текущую форму; модель не откалибрована." else "Для футбола и хоккея используется простая пуассоновская модель на основе последних завершённых матчей. Нужны минимум 5 матчей с полным счётом для каждой команды. Результаты ниже проверяются на сохранённой истории без использования будущих матчей. Модель не откалибрована и остаётся экспериментальной."
        )
    }

    if (selectedSport == "Теннис") {
        item {
            val backtest = remember(sportEvents) { TennisPredictionBacktest.evaluate(sportEvents) }
            TennisBacktestCard(backtest)
        }
    } else {
        item {
            val backtest = remember(sportEvents, selectedSport) { MatchPredictionBacktest.evaluate(sportEvents, selectedSport) }
            MatchBacktestCard(backtest)
        }
    }

    if (predictionEvents.isEmpty()) {
        item {
            AnalyticsInfoCard(
                "Нет предстоящих матчей для оценки",
                "Оценка появится, когда в сохранённых данных будут предстоящие матчи."
            )
        }
    } else if (predictionEvents.isNotEmpty()) {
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

    if (teams.isEmpty()) {
        item {
            AnalyticsInfoCard(
                "Пока нет данных",
                "Загрузите события выбранного вида спорта. Статистика появится, когда источник вернёт завершённые матчи со счётом."
            )
        }
    } else {
        items(teams, key = { "form-$it" }) { team ->
            val summary = remember(team, sportEvents) { MatchStatistics.summarize(team, sportEvents, 10) }
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(team, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    if (summary.matches == 0) {
                        Text("Нет завершённых матчей с полным счётом", color = Color(0xFF9AA6B2), fontSize = 12.sp)
                    } else {
                        if (selectedSport == "Теннис") {
                            Text(
                                "Матчей: ${summary.matches}  •  Победы: ${summary.wins}  •  Поражения: ${summary.losses}",
                                color = Color(0xFF9AA6B2),
                                fontSize = 12.sp
                            )
                            Text(
                                "Победы ${summary.winRate.toInt()}%  •  Поражения ${summary.lossRate.toInt()}%",
                                color = Color(0xFF35D07F),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Text(
                                "Матчей: ${summary.matches}  •  Победы: ${summary.wins}  •  Ничьи: ${summary.draws}  •  Поражения: ${summary.losses}",
                                color = Color(0xFF9AA6B2),
                                fontSize = 12.sp
                            )
                            Text(
                                "Победы ${summary.winRate.toInt()}%  •  Ничьи ${summary.drawRate.toInt()}%  •  Поражения ${summary.lossRate.toInt()}%",
                                color = Color(0xFF35D07F),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsInfoCard(title: String, description: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(description, color = Color(0xFF9AA6B2), fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}


@Composable
private fun MatchPredictionCard(event: SportEvent, assessment: MatchPredictionAssessment) {
    val prediction = assessment.prediction
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(event.league, color = Color(0xFF9AA6B2), fontSize = 11.sp)
            if (prediction == null) {
                Text(
                    "Недостаточно данных: " + event.homeName + " — " + assessment.homeSampleSize + "/5 матчей, " + event.awayName + " — " + assessment.awaySampleSize + "/5.",
                    color = Color(0xFFFFC857),
                    fontSize = 12.sp
                )
            } else {
                Text(
                    "Ожидаемый счёт: " + String.format(java.util.Locale.US, "%.2f : %.2f", prediction.expectedHomeGoals, prediction.expectedAwayGoals),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (prediction.isHockey) {
                    Text(
                        "Победа хозяев: " + prediction.homeWinPercent.toInt() + "% · Победа гостей: " + prediction.awayWinPercent.toInt() + "%",
                        color = Color(0xFF35D07F),
                        fontSize = 12.sp
                    )
                } else {
                    Text(
                        "П1: " + prediction.homeWinPercent.toInt() + "% · X: " + prediction.drawPercent.toInt() + "% · П2: " + prediction.awayWinPercent.toInt() + "%",
                        color = Color(0xFF35D07F),
                        fontSize = 12.sp
                    )
                }
                Text(
                    "ТБ " + prediction.totalLine + ": " + prediction.overPercent.toInt() + "% · Фора хозяев (-1.5): " + prediction.homeMinusOnePointFivePercent.toInt() + "%",
                    color = Color(0xFF9AA6B2),
                    fontSize = 11.sp
                )
                Text(
                    "Выборка: " + assessment.homeSampleSize + " матчей хозяев и " + assessment.awaySampleSize + " матчей гостей. Без поправки на силу турнира и составы.",
                    color = Color(0xFF9AA6B2),
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun MatchBacktestCard(summary: MatchBacktestSummary) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Историческая проверка модели", color = Color.White, fontWeight = FontWeight.SemiBold)
            if (summary.evaluatedMatches == 0) {
                Text(
                    "Пока нет матчей для честной проверки. Завершённых матчей в истории: " +
                        summary.completedCandidates + ". Для каждого проверяемого матча нужны минимум 5 более ранних завершённых матчей каждой команды.",
                    color = Color(0xFF9AA6B2),
                    fontSize = 12.sp
                )
            } else {
                Text(
                    "Проверено: " + summary.evaluatedMatches + " из " + summary.completedCandidates +
                        " завершённых матчей. Пропущено из-за недостатка истории: " + summary.skippedMatches + ".",
                    color = Color(0xFF9AA6B2),
                    fontSize = 12.sp
                )
                Text(
                    "Точность исхода: " + String.format(java.util.Locale.US, "%.1f%%", summary.accuracyPercent),
                    color = Color(0xFF35D07F),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    "Brier исхода: " + String.format(java.util.Locale.US, "%.3f", summary.outcomeBrierScore) +
                        " · Тотал: " + String.format(java.util.Locale.US, "%.3f", summary.totalsBrierScore) +
                        " · Фора: " + String.format(java.util.Locale.US, "%.3f", summary.handicapBrierScore),
                    color = Color(0xFF9AA6B2),
                    fontSize = 11.sp
                )
            }
            Text(
                "Проверка использует только матчи, сохранённые приложением на этом устройстве. Это не полный архив турниров; при малой выборке метрики нестабильны.",
                color = Color(0xFF9AA6B2),
                fontSize = 10.sp
            )
        }
    }
}


@Composable
private fun TennisPredictionCard(event: SportEvent, assessment: TennisPredictionAssessment) {
    val prediction = assessment.prediction
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(event.league, color = Color(0xFF9AA6B2), fontSize = 11.sp)
            if (prediction == null) {
                Text(
                    "Недостаточно истории: ${event.homeName} — ${assessment.homeSampleSize}/3 матчей, ${event.awayName} — ${assessment.awaySampleSize}/3.",
                    color = Color(0xFFFFC857),
                    fontSize = 12.sp
                )
            } else {
                Text(
                    "Вероятность по Elo: ${prediction.homeWinPercent.toInt()}% · ${prediction.awayWinPercent.toInt()}%",
                    color = Color(0xFF35D07F),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Рейтинг: ${event.homeName} ${prediction.homeRating.toInt()} · ${event.awayName} ${prediction.awayRating.toInt()}",
                    color = Color.White,
                    fontSize = 11.sp
                )
                Text(
                    "История: ${prediction.homeSampleSize} матчей / ${prediction.awaySampleSize} матчей. Без поправок на покрытие, турнир и состав; оценка экспериментальная.",
                    color = Color(0xFF9AA6B2),
                    fontSize = 10.sp
                )
            }
        }
    }
}


@Composable
private fun TennisBacktestCard(summary: TennisBacktestSummary) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Историческая проверка Elo", color = Color.White, fontWeight = FontWeight.SemiBold)
            if (summary.evaluatedMatches == 0) {
                Text(
                    "Пока нет матчей с достаточной предшествующей историей. Завершённых матчей-кандидатов: ${summary.completedCandidates}. Для каждого игрока нужны минимум 3 более ранних матча.",
                    color = Color(0xFF9AA6B2),
                    fontSize = 12.sp
                )
            } else {
                Text(
                    "Проверено: ${summary.evaluatedMatches} из ${summary.completedCandidates}. Пропущено из-за недостатка истории: ${summary.skippedMatches}.",
                    color = Color(0xFF9AA6B2),
                    fontSize = 12.sp
                )
                Text(
                    "Точность победителя: ${String.format(java.util.Locale.US, "%.1f%%", summary.accuracyPercent)}",
                    color = Color(0xFF35D07F),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    "Brier Elo: ${String.format(java.util.Locale.US, "%.3f", summary.brierScore)} · база 50/50: ${String.format(java.util.Locale.US, "%.3f", summary.baselineBrierScore)}",
                    color = Color(0xFF9AA6B2),
                    fontSize = 11.sp
                )
                Text(
                    if (summary.brierScore!! < summary.baselineBrierScore!!) "На этой выборке Elo лучше базового уровня 50/50." else "На этой выборке Elo не превзошла базовый уровень 50/50.",
                    color = Color(0xFF9AA6B2),
                    fontSize = 10.sp
                )
            }
            Text(
                "Walk-forward проверка использует только сохранённые матчи до начала каждого события. История неполная; при малой выборке метрики нестабильны. Модель экспериментальная.",
                color = Color(0xFF9AA6B2),
                fontSize = 10.sp
            )
        }
    }
}
