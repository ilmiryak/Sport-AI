package com.example.sportai

import java.security.MessageDigest
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class OddsSnapshot(
    val id: Long,
    val eventId: String,
    val capturedAt: Long,
    val providerUpdatedAt: Long?,
    val signature: String,
    val oddsJson: String
)

/**
 * Returns true only when both provider timestamps are known and the incoming
 * odds payload predates the latest stored provider snapshot.
 */
internal fun isOddsSnapshotOlderThanLatest(incomingUpdatedAt: Long?, latestUpdatedAt: Long?): Boolean =
    incomingUpdatedAt != null && latestUpdatedAt != null && incomingUpdatedAt < latestUpdatedAt

/** Keeps the newest known timestamp when a later provider payload omits one. */
internal fun latestKnownOddsProviderTimestamp(vararg timestamps: Long?): Long? =
    timestamps.filterNotNull().maxOrNull()

/**
 * Builds a stable signature from prices and market availability only.
 * Provider timestamps are intentionally excluded so an unchanged line is
 * not stored again just because the feed was polled.
 */
fun oddsSnapshotSignature(odds: BetBoomOdds): String? {
    val marketParts = odds.markets.sortedBy { it.key }.mapNotNull { market ->
        val selectionParts = market.selections.mapNotNull { selection ->
            val factor = selection.factor?.takeIf { it.isFinite() && it > 1.0 }
            val lines = selection.lines
                .filter { it.factor.isFinite() && it.factor > 1.0 && it.argument.isFinite() }
                .map { "${it.argument}=${it.factor}" }
                .sorted()
            if (factor == null && lines.isEmpty()) return@mapNotNull null
            "${selection.label}:${factor ?: ""}[${lines.joinToString(",")}]"
        }.sorted()
        if (selectionParts.isEmpty()) return@mapNotNull null
        "${market.key}:${market.suspended}{${selectionParts.joinToString(";")}}"
    }
    if (marketParts.isEmpty()) return null

    val canonical = "active=${odds.isBettingActive}|" + marketParts.joinToString("|")
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(canonical.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}


@androidx.compose.runtime.Composable
fun OddsHistoryBlock(snapshots: List<OddsSnapshot>) {
    androidx.compose.foundation.layout.Column(
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(7.dp)
    ) {
        androidx.compose.material3.Text(
            "ИСТОРИЯ КОЭФФИЦИЕНТОВ",
            color = Color(0xFF35D07F),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        if (snapshots.isEmpty()) {
            androidx.compose.material3.Text(
                "История начнёт накапливаться после обновлений линии. Одинаковые коэффициенты повторно не записываются.",
                color = Color(0xFF9AA6B2),
                fontSize = 10.sp
            )
        } else {
            snapshots.take(8).forEach { snapshot ->
                val odds = androidx.compose.runtime.remember(snapshot.id) {
                    parseBetBoomOdds(snapshot.oddsJson)
                }
                androidx.compose.material3.Card(
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = Color(0xFF151C23)
                    ),
                    modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                ) {
                    androidx.compose.foundation.layout.Column(
                        modifier = androidx.compose.ui.Modifier.padding(9.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)
                    ) {
                        val captured = java.text.SimpleDateFormat(
                            "dd.MM.yyyy HH:mm:ss",
                            java.util.Locale.getDefault()
                        ).format(java.util.Date(snapshot.capturedAt))
                        androidx.compose.material3.Text(
                            "Зафиксировано: $captured",
                            color = Color(0xFF9AA6B2),
                            fontSize = 10.sp
                        )
                        odds?.markets?.take(3)?.forEach { market ->
                            androidx.compose.material3.Text(
                                market.label,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            market.selections.take(3).forEach { selection ->
                                val value = selection.factor?.let(::formatOdds)
                                    ?: selection.lines.firstOrNull()?.let { formatOdds(it.factor) }
                                    ?: "—"
                                androidx.compose.foundation.layout.Row(
                                    modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
                                ) {
                                    androidx.compose.material3.Text(
                                        selection.label,
                                        color = Color(0xFF9AA6B2),
                                        fontSize = 10.sp
                                    )
                                    androidx.compose.material3.Text(
                                        value,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
