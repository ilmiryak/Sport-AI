package com.example.sportai

import org.json.JSONObject

internal object BackupDocument {
    val tables = listOf("events", "bets", "odds_snapshots")
    const val maxBytes = 32 * 1024 * 1024
    fun parse(text: String): JSONObject {
        require(text.toByteArray(Charsets.UTF_8).size <= maxBytes) { "Backup too large" }
        val root = JSONObject(text)
        require(root.getString("format") == "sport-master-backup")
        require(root.get("version") == 1 && root.get("databaseVersion") == 5)
        val data = root.getJSONObject("tables")
        require(data.keys().asSequence().toSet() == tables.toSet())
        for (table in tables) {
            val rows = data.getJSONArray(table)
            require(rows.length() <= 200000)
            for (i in 0 until rows.length()) rows.getJSONObject(i)
        }
        return data
    }
}
