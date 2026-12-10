package com.example.sportai

import java.security.MessageDigest

data class OddsSnapshot(
    val id: Long,
    val eventId: String,
    val capturedAt: Long,
    val providerUpdatedAt: Long?,
    val signature: String,
    val oddsJson: String
)

/**
 * Builds a stable signature from prices and market availability only.
 * Provider timestamps are intentionally excluded so an unchanged line is
 * not stored again just because the feed was polled.
 */
fun oddsSnapshotSignature(odds: BetBoomOdds): String? {
    val marketParts = odds.markets.sortedBy { it.key }.mapNotNull { market ->
        val selectionParts = market.selections.sortedBy { it.label }.mapNotNull { selection ->
            val factor = selection.factor?.takeIf { it.isFinite() && it > 1.0 }
            val lines = selection.lines
                .filter { it.factor.isFinite() && it.factor > 1.0 && it.argument.isFinite() }
                .sortedBy { it.argument }
                .map { "${it.argument}=${it.factor}" }
            if (factor == null && lines.isEmpty()) return@mapNotNull null
            "${selection.label}:${factor ?: ""}[${lines.joinToString(",")}]"
        }
        if (selectionParts.isEmpty()) return@mapNotNull null
        "${market.key}:${market.suspended}{${selectionParts.joinToString(";")}}"
    }
    if (marketParts.isEmpty()) return null

    val canonical = "active=${odds.isBettingActive}|" + marketParts.joinToString("|")
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(canonical.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte) }
}
