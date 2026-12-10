package com.example.sportai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun BetBoomOddsBlock(event: SportEvent, compact: Boolean) {
    val odds = remember(event.betBoomOddsJson) { parseBetBoomOdds(event.betBoomOddsJson) }
    if (odds == null || odds.markets.isEmpty()) return

    val fresh = isBetBoomOddsFresh(odds.updatedAt)
    // Keep saved prices visible even when the line is stale or closed.
    val visibleMarkets = if (compact) 2 else 4
    val visibleSelections = if (compact) 3 else 5

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF151C23),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF303B46))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text("BETBOOM · КОЭФФИЦИЕНТЫ", color = Color(0xFF35D07F), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("Вероятности рассчитаны по линии букмекера, это не независимый прогноз модели.", color = Color(0xFF9AA6B2), fontSize = 10.sp)
            if (!fresh) {
                Text(
                    "Линия устарела" + formatOddsAge(odds.updatedAt) + ". Значения могут отличаться от текущих.",
                    color = Color(0xFFFFC857),
                    fontSize = 11.sp
                )
            } else if (!odds.isBettingActive) {
                Text("Приём ставок приостановлен. Показаны последние сохранённые значения.", color = Color(0xFFFFC857), fontSize = 11.sp)
            }
            if (odds.markets.isEmpty()) {
                Text("В сохранённой линии нет рынков.", color = Color(0xFFFFC857), fontSize = 11.sp)
            } else {
                    odds.markets.take(visibleMarkets).forEach { market ->
                        val probabilities = remember(market) { MarketProbabilityCalculator.calculate(market) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(market.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            if (compact) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    market.selections.take(3).forEach { selection ->
                                        val value = selection.factor?.let(::formatOdds)
                                            ?: selection.lines.firstOrNull()?.factor?.let(::formatOdds) ?: "—"
                                        Surface(
                                            modifier = Modifier.weight(1f),
                                            color = Color(0xFF202B35),
                                            shape = RoundedCornerShape(9.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF354451))
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(selection.label, color = Color(0xFF9AA6B2), fontSize = 9.sp, maxLines = 1)
                                                Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            } else {
                                market.selections.take(visibleSelections).forEach { selection ->
                                    val value = when {
                                        selection.factor != null -> formatOdds(selection.factor)
                                        selection.lines.isNotEmpty() -> selection.lines.take(3).joinToString("  ·  ") {
                                            "${formatOdds(it.argument)}: ${formatOdds(it.factor)}"
                                        }
                                        else -> "—"
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(selection.label, color = Color(0xFF9AA6B2), fontSize = 11.sp, modifier = Modifier.weight(1f))
                                        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            if (probabilities.selections.isNotEmpty()) {
                                Text("Вероятность по линии, без маржи", color = Color(0xFF9AA6B2), fontSize = 10.sp)
                                probabilities.selections.take(visibleSelections).forEach { probability ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(probability.label, color = Color(0xFF9AA6B2), fontSize = 10.sp)
                                        Text(
                                            "${probability.probabilityPercent.roundToInt()}%",
                                            color = Color(0xFF35D07F),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            if (probabilities.lines.isNotEmpty()) {
                                Text("Вероятность по линиям, без маржи", color = Color(0xFF9AA6B2), fontSize = 10.sp)
                                probabilities.lines.take(if (compact) 2 else 3).forEach { line ->
                                    val lineName = if (market.key.startsWith("handicap", ignoreCase = true)) {
                                        "Фора ${formatOdds(line.argument)}"
                                    } else {
                                        "Тотал ${formatOdds(line.argument)}"
                                    }
                                    Text(
                                        "$lineName: ${line.firstLabel} ${line.firstProbabilityPercent.roundToInt()}% · " +
                                            "${line.secondLabel} ${line.secondProbabilityPercent.roundToInt()}%",
                                        color = Color(0xFF9AA6B2),
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
            }
        }
    }
}

private fun formatOddsAge(updatedAt: Long?): String {
    if (updatedAt == null) return " (время обновления неизвестно)"
    val ageMillis = System.currentTimeMillis() - updatedAt
    if (ageMillis < 0) return " (время обновления указано некорректно)"
    val minutes = ageMillis / 60_000
    return when {
        minutes < 60 -> " (" + minutes + " мин. назад)"
        minutes < 24 * 60 -> " (" + (minutes / 60) + " ч. назад)"
        else -> " (" + (minutes / (24 * 60)) + " дн. назад)"
    }
}
