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
    onSportSelected: (String) -> Unit
) {
    val sports = listOf("Футбол", "Теннис", "Хоккей")
    val sportEvents = events.filter { it.sport == selectedSport }
    val teams = sportEvents.flatMap { listOf(it.homeName, it.awayName) }
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
        .take(8)
    val oddsEvents = sportEvents.filter { !it.betBoomOddsJson.isNullOrBlank() }.take(20)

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
                "Ниже показаны данные BetBoom. Перед отображением каждого коэффициента приложение отдельно проверяет срок актуальности и доступность приёма ставок."
            }
        )
    }

    if (oddsEvents.isNotEmpty()) {
        items(oddsEvents, key = { "betboom-${it.id}" }) { event ->
            val odds = remember(event.betBoomOddsJson) { parseBetBoomOdds(event.betBoomOddsJson) }
            val activeMarkets = odds
                ?.takeIf { it.isBettingActive && isBetBoomOddsFresh(it.updatedAt) }
                ?.markets
                ?.filterNot { it.suspended }
                .orEmpty()
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                    val availabilityMessage = when {
                        odds == null -> "Не удалось прочитать данные коэффициентов."
                        !isBetBoomOddsFresh(odds.updatedAt) -> "Коэффициенты устарели — не использовать."
                        !odds.isBettingActive -> "Приём ставок по этому матчу приостановлен."
                        activeMarkets.isEmpty() -> "Сейчас нет открытых рынков."
                        else -> null
                    }
                    availabilityMessage?.let {
                        Text(it, color = Color(0xFFFFC857), fontSize = 11.sp)
                    }
                    activeMarkets.take(4).forEach { market ->
                        Text(market.label, color = Color(0xFF35D07F), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        market.selections.take(4).forEach { selection ->
                            val price = when {
                                selection.factor != null -> formatOdds(selection.factor)
                                selection.lines.isNotEmpty() -> selection.lines.take(4).joinToString(" · ") {
                                    "${formatOdds(it.argument)}: ${formatOdds(it.factor)}"
                                }
                                else -> "—"
                            }
                            Text("${selection.label}: $price", color = Color(0xFF9AA6B2), fontSize = 11.sp)
                        }
                    }
                }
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
