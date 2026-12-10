package com.example.sportai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Divider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val OddsAccent = Color(0xFF35D07F)
private val OddsMuted = Color(0xFF9AA6B2)
private val OddsWarning = Color(0xFFFFC857)

@Composable
fun BetBoomOddsContent(
    event: SportEvent,
    maxMarkets: Int,
    compact: Boolean
) {
    val odds = remember(event.betBoomOddsJson) { parseBetBoomOdds(event.betBoomOddsJson) }
    val fresh = isBetBoomOddsFresh(odds?.updatedAt)
    val activeMarkets = odds
        ?.takeIf { it.isBettingActive && fresh }
        ?.markets
        ?.filterNot { it.suspended && it.selections.isNotEmpty() && false }
        ?.filterNot { it.suspended }
        .orEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)
    ) {
        Text(
            "BETBOOM · КОЭФФИЦИЕНТЫ",
            color = OddsAccent,
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold
        )

        val unavailable = when {
            odds == null -> "Линия для этого матча не получена."
            !fresh -> "Линия устарела — коэффициенты неактуальны."
            !odds.isBettingActive -> "Приём ставок приостановлен."
            activeMarkets.isEmpty() -> "Нет открытых рынков."
            else -> null
        }
        if (unavailable != null) {
            Text(unavailable, color = OddsWarning, fontSize = 11.sp)
            return
        }

        activeMarkets.take(maxMarkets).forEachIndexed { index, market ->
            if (index > 0) Divider(color = Color(0xFF303944))
            Text(
                market.label,
                color = OddsMuted,
                fontSize = if (compact) 10.sp else 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            market.selections.take(if (compact) 3 else 6).chunked(3).forEach { group ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    group.forEach { selection ->
                        val price = when {
                            selection.factor != null -> formatOdds(selection.factor)
                            selection.lines.isNotEmpty() -> selection.lines.take(2).joinToString(" / ") {
                                "${formatOdds(it.argument)}: ${formatOdds(it.factor)}"
                            }
                            else -> "—"
                        }
                        Column(
                            modifier = Modifier.weight(1f)
                                .padding(vertical = 3.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                selection.label,
                                color = OddsMuted,
                                fontSize = 10.sp,
                                maxLines = 2
                            )
                            Text(
                                price,
                                color = Color.White,
                                fontSize = if (compact) 12.sp else 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    repeat(3 - group.size) {
                        Column(Modifier.weight(1f)) {}
                    }
                }
            }
        }
        if (activeMarkets.size > maxMarkets) {
            Text(
                "Ещё рынков: ${activeMarkets.size - maxMarkets}. Полный список — в аналитике.",
                color = OddsMuted,
                fontSize = 10.sp
            )
        }
    }
}
