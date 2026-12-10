package com.example.sportai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import java.util.UUID

enum class BetStatus {
    OPEN, WON, LOST, VOID
}

data class BetRecord(
    val id: String = UUID.randomUUID().toString(),
    val eventId: String,
    val eventStartTime: String,
    val sport: String,
    val league: String,
    val homeName: String,
    val awayName: String,
    val market: String,
    val selection: String,
    val odds: Double,
    val stake: Double,
    val placedAt: Long = System.currentTimeMillis(),
    val status: BetStatus = BetStatus.OPEN,
    val settledAt: Long? = null
)

fun BetRecord.profitOrNull(): Double? = when (status) {
    BetStatus.OPEN -> null
    BetStatus.WON -> stake * (odds - 1.0)
    BetStatus.LOST -> -stake
    BetStatus.VOID -> 0.0
}

fun calculateJournalProfit(bets: List<BetRecord>): Double =
    bets.sumOf { it.profitOrNull() ?: 0.0 }

fun calculateJournalRoiPercent(bets: List<BetRecord>): Double {
    val settledStake = bets.filter { it.status == BetStatus.WON || it.status == BetStatus.LOST }
        .sumOf { it.stake }
    if (settledStake <= 0.0) return 0.0
    return calculateJournalProfit(bets) / settledStake * 100.0
}

data class JournalMarketPerformance(
    val sport: String,
    val market: String,
    val settledBets: Int,
    val wins: Int,
    val losses: Int,
    val voids: Int,
    val turnover: Double,
    val profit: Double,
    val roiPercent: Double
)

/** Settled performance grouped by sport and market; open bets are excluded. */
fun calculateJournalMarketPerformance(bets: List<BetRecord>): List<JournalMarketPerformance> =
    bets.asSequence()
        .filter { it.status != BetStatus.OPEN }
        .groupBy {
            it.sport.trim().ifBlank { "Другие" } to it.market.trim().ifBlank { "Без рынка" }
        }
        .map { (key, group) ->
            val decided = group.filter { it.status == BetStatus.WON || it.status == BetStatus.LOST }
            val turnover = decided.sumOf { it.stake }
            val profit = group.sumOf { it.profitOrNull() ?: 0.0 }
            JournalMarketPerformance(
                sport = key.first,
                market = key.second,
                settledBets = group.size,
                wins = group.count { it.status == BetStatus.WON },
                losses = group.count { it.status == BetStatus.LOST },
                voids = group.count { it.status == BetStatus.VOID },
                turnover = turnover,
                profit = profit,
                roiPercent = if (turnover > 0.0) profit / turnover * 100.0 else 0.0
            )
        }
        .sortedWith(compareByDescending<JournalMarketPerformance> { it.settledBets }.thenByDescending { it.profit })
        .toList()

private data class BetOption(val market: String, val selection: String, val odds: Double)

@Composable
fun BetEntryDialog(
    event: SportEvent,
    onDismiss: () -> Unit,
    onSave: (BetRecord) -> Unit
) {
    val options = remember(event.betBoomOddsJson) {
        parseBetBoomOdds(event.betBoomOddsJson)?.markets.orEmpty().flatMap { market ->
            market.selections.flatMap { selection ->
                buildList {
                    selection.factor?.takeIf { it > 1.0 }?.let {
                        add(BetOption(market.label, selection.label, it))
                    }
                    selection.lines.forEach { line ->
                        if (line.factor > 1.0) {
                            add(BetOption(market.label, "${selection.label} ${line.argument}", line.factor))
                        }
                    }
                }
            }
        }
    }

    var market by remember(event.id) { mutableStateOf(options.firstOrNull()?.market ?: "Исход матча") }
    var selection by remember(event.id) { mutableStateOf(options.firstOrNull()?.selection ?: "") }
    var oddsText by remember(event.id) { mutableStateOf(options.firstOrNull()?.odds?.let { formatOdds(it) } ?: "") }
    var stakeText by remember(event.id) { mutableStateOf("") }
    var optionMenuExpanded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Записать ставку", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${event.homeName} — ${event.awayName}", color = Color(0xFF9AA6B2), fontSize = 12.sp)
                if (options.isNotEmpty()) {
                    TextButton(onClick = { optionMenuExpanded = true }) {
                        Text("Выбрать коэффициент из линии BetBoom", color = Color(0xFF35D07F))
                    }
                    DropdownMenu(expanded = optionMenuExpanded, onDismissRequest = { optionMenuExpanded = false }) {
                        options.take(80).forEach { option ->
                            DropdownMenuItem(
                                text = { Text("${option.market}: ${option.selection} · ${formatOdds(option.odds)}") },
                                onClick = {
                                    market = option.market
                                    selection = option.selection
                                    oddsText = formatOdds(option.odds)
                                    optionMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(value = market, onValueChange = { market = it }, label = { Text("Рынок") }, singleLine = true)
                OutlinedTextField(value = selection, onValueChange = { selection = it }, label = { Text("Выбранный исход") }, singleLine = true)
                OutlinedTextField(value = oddsText, onValueChange = { oddsText = it.replace(',', '.') }, label = { Text("Коэффициент") }, singleLine = true)
                OutlinedTextField(value = stakeText, onValueChange = { stakeText = it.replace(',', '.') }, label = { Text("Сумма ставки") }, singleLine = true)
                error?.let { Text(it, color = Color(0xFFFFC857), fontSize = 11.sp) }
                Text("Сохраняются коэффициент и сумма на момент записи. Результат ставки отмечается вручную.", color = Color(0xFF9AA6B2), fontSize = 10.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val odds = oddsText.toDoubleOrNull()
                val stake = stakeText.toDoubleOrNull()
                when {
                    market.isBlank() || selection.isBlank() -> error = "Укажи рынок и выбранный исход."
                    odds == null || !odds.isFinite() || odds <= 1.0 -> error = "Коэффициент должен быть больше 1."
                    stake == null || !stake.isFinite() || stake <= 0.0 -> error = "Сумма ставки должна быть больше нуля."
                    else -> onSave(
                        BetRecord(
                            eventId = event.id,
                            eventStartTime = event.startTime,
                            sport = event.sport,
                            league = event.league,
                            homeName = event.homeName,
                            awayName = event.awayName,
                            market = market.trim(),
                            selection = selection.trim(),
                            odds = odds,
                            stake = stake
                        )
                    )
                }
            }) { Text("Сохранить", color = Color(0xFF35D07F)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = Color(0xFF9AA6B2)) } },
        containerColor = Color(0xFF1B222B)
    )
}

fun LazyListScope.BetJournalSection(
    bets: List<BetRecord>,
    onSettle: (String, BetStatus) -> Unit
) {
    val settled = bets.filter { it.status != BetStatus.OPEN }
    val profit = calculateJournalProfit(bets)
    val roi = calculateJournalRoiPercent(bets)
    val openCount = bets.count { it.status == BetStatus.OPEN }
    val marketPerformance = calculateJournalMarketPerformance(bets)

    item {
        Text("ЛИЧНЫЙ ЖУРНАЛ", color = Color(0xFF35D07F), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Ставки и результат", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
    item {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Чистый результат", color = Color(0xFF9AA6B2), fontSize = 11.sp)
                Text(String.format(Locale("ru", "RU"), "%+.2f", profit), color = if (profit >= 0.0) Color(0xFF35D07F) else Color(0xFFFF6B6B), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ROI: ${String.format(Locale.US, "%.1f", roi)}%", color = Color.White, fontSize = 12.sp)
                    Text("Открытых: $openCount", color = Color(0xFF9AA6B2), fontSize = 12.sp)
                    Text("Расчётных: ${settled.size}", color = Color(0xFF9AA6B2), fontSize = 12.sp)
                }
                Text("ROI считается по сумме выигранных и проигранных ставок; возвраты исключены из оборота.", color = Color(0xFF9AA6B2), fontSize = 10.sp)
            }
        }
    }
    if (marketPerformance.isNotEmpty()) {
        item {
            Text("Результат по спорту и рынку", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        items(marketPerformance, key = { "performance-${it.sport}-${it.market}" }) { performance ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${performance.sport} · ${performance.market}", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        "Расчётных: ${performance.settledBets} · Побед: ${performance.wins} · Поражений: ${performance.losses} · Возвратов: ${performance.voids}",
                        color = Color(0xFF9AA6B2),
                        fontSize = 10.sp
                    )
                    Text(
                        "Результат: ${String.format(Locale("ru", "RU"), "%+.2f", performance.profit)} · ROI: ${String.format(Locale.US, "%.1f", performance.roiPercent)}%",
                        color = if (performance.profit >= 0.0) Color(0xFF35D07F) else Color(0xFFFF6B6B),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Оборот: ${String.format(Locale("ru", "RU"), "%.2f", performance.turnover)}",
                        color = Color(0xFF9AA6B2),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
    if (bets.isEmpty()) {
        item {
            Text("Журнал пока пуст. Открой событие и нажми «Записать ставку», чтобы сохранить коэффициент и сумму.", color = Color(0xFF9AA6B2), fontSize = 13.sp)
        }
    } else {
        items(bets, key = { "bet-${it.id}" }) { bet ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222B)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${bet.homeName} — ${bet.awayName}", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("${bet.league} · ${bet.sport} · ${EventDateFormatter.format(bet.eventStartTime)}", color = Color(0xFF9AA6B2), fontSize = 10.sp)
                    Text("${bet.market}: ${bet.selection}", color = Color.White, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Кф. ${formatOdds(bet.odds)} · Ставка ${String.format(Locale("ru", "RU"), "%.2f", bet.stake)}", color = Color(0xFF9AA6B2), fontSize = 11.sp)
                        Text(
                            when (bet.status) { BetStatus.OPEN -> "Открыта"; BetStatus.WON -> "Выигрыш"; BetStatus.LOST -> "Проигрыш"; BetStatus.VOID -> "Возврат" },
                            color = when (bet.status) { BetStatus.WON -> Color(0xFF35D07F); BetStatus.LOST -> Color(0xFFFF6B6B); else -> Color(0xFF9AA6B2) },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    bet.profitOrNull()?.let { result ->
                        Text("Результат: ${String.format(Locale("ru", "RU"), "%+.2f", result)}", color = if (result >= 0) Color(0xFF35D07F) else Color(0xFFFF6B6B), fontSize = 12.sp)
                    }
                    if (bet.status == BetStatus.OPEN) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            TextButton(onClick = { onSettle(bet.id, BetStatus.WON) }) { Text("Выигрыш", color = Color(0xFF35D07F), fontSize = 10.sp) }
                            TextButton(onClick = { onSettle(bet.id, BetStatus.LOST) }) { Text("Проигрыш", color = Color(0xFFFF6B6B), fontSize = 10.sp) }
                            TextButton(onClick = { onSettle(bet.id, BetStatus.VOID) }) { Text("Возврат", color = Color(0xFF9AA6B2), fontSize = 10.sp) }
                        }
                    }
                }
            }
        }
    }
}
