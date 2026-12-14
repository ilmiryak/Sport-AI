package com.example.sportai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.Cursor
import org.json.JSONObject
import org.json.JSONArray

class SportsDatabase(context: Context) : SQLiteOpenHelper(
    context,
    "sport_master.db",
    null,
    5
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE events (
                id TEXT PRIMARY KEY NOT NULL,
                sport TEXT NOT NULL,
                league TEXT NOT NULL,
                name TEXT NOT NULL,
                start_time TEXT NOT NULL,
                status TEXT NOT NULL,
                home_name TEXT NOT NULL,
                away_name TEXT NOT NULL,
                home_score TEXT,
                away_score TEXT,
                source TEXT NOT NULL,
                betboom_odds_json TEXT,
                tennis_games_score TEXT,
                saved_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_events_sport ON events(sport)")
        db.execSQL(
            """
            CREATE TABLE bets (
                id TEXT PRIMARY KEY NOT NULL,
                event_id TEXT NOT NULL,
                event_start_time TEXT NOT NULL,
                sport TEXT NOT NULL,
                league TEXT NOT NULL,
                home_name TEXT NOT NULL,
                away_name TEXT NOT NULL,
                market TEXT NOT NULL,
                selection TEXT NOT NULL,
                odds REAL NOT NULL,
                stake REAL NOT NULL,
                placed_at INTEGER NOT NULL,
                status TEXT NOT NULL,
                settled_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_bets_placed_at ON bets(placed_at)")

        db.execSQL(
            """
            CREATE TABLE odds_snapshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_id TEXT NOT NULL,
                captured_at INTEGER NOT NULL,
                provider_updated_at INTEGER,
                signature TEXT NOT NULL,
                odds_json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_odds_snapshots_event_captured ON odds_snapshots(event_id, captured_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE events ADD COLUMN betboom_odds_json TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE events ADD COLUMN tennis_games_score TEXT")
        }
        if (oldVersion < 4) {
            db.execSQL(
                """
                CREATE TABLE bets (
                    id TEXT PRIMARY KEY NOT NULL,
                    event_id TEXT NOT NULL,
                    event_start_time TEXT NOT NULL,
                    sport TEXT NOT NULL,
                    league TEXT NOT NULL,
                    home_name TEXT NOT NULL,
                    away_name TEXT NOT NULL,
                    market TEXT NOT NULL,
                    selection TEXT NOT NULL,
                    odds REAL NOT NULL,
                    stake REAL NOT NULL,
                    placed_at INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    settled_at INTEGER
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX index_bets_placed_at ON bets(placed_at)")
        }

        if (oldVersion < 5) {
            db.execSQL(
                """
                CREATE TABLE odds_snapshots (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    event_id TEXT NOT NULL,
                    captured_at INTEGER NOT NULL,
                    provider_updated_at INTEGER,
                    signature TEXT NOT NULL,
                    odds_json TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX index_odds_snapshots_event_captured ON odds_snapshots(event_id, captured_at)")
        }
    }

    fun saveEvents(events: List<SportEvent>) {
        if (events.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            events.forEach { incoming ->
                val event = mergePersistedEvent(findStoredEvent(db, incoming.id), incoming)
                val values = ContentValues().apply {
                    put("id", event.id)
                    put("sport", event.sport)
                    put("league", event.league)
                    put("name", event.name)
                    put("start_time", event.startTime)
                    put("status", event.status)
                    put("home_name", event.homeName)
                    put("away_name", event.awayName)
                    put("home_score", event.homeScore)
                    put("away_score", event.awayScore)
                    put("source", event.source)
                    put("betboom_odds_json", event.betBoomOddsJson)
                    put("tennis_games_score", event.tennisGamesScore)
                    put("saved_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("events", null, values, SQLiteDatabase.CONFLICT_REPLACE)
                saveOddsSnapshot(db, event)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun findStoredEvent(db: SQLiteDatabase, id: String): SportEvent? {
        return db.query(
            "events",
            arrayOf(
                "id", "sport", "league", "name", "start_time", "status",
                "home_name", "away_name", "home_score", "away_score", "source",
                "betboom_odds_json", "tennis_games_score"
            ),
            "id = ?",
            arrayOf(id),
            null,
            null,
            null,
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            SportEvent(
                id = cursor.getString(0),
                sport = cursor.getString(1),
                league = cursor.getString(2),
                name = cursor.getString(3),
                startTime = cursor.getString(4),
                status = cursor.getString(5),
                homeName = cursor.getString(6),
                awayName = cursor.getString(7),
                homeScore = cursor.getString(8),
                awayScore = cursor.getString(9),
                source = cursor.getString(10),
                betBoomOddsJson = cursor.getString(11),
                tennisGamesScore = cursor.getString(12)
            )
        }
    }

    fun getEvents(sport: String): List<SportEvent> {
        val events = mutableListOf<SportEvent>()
        readableDatabase.query(
            "events",
            arrayOf(
                "id", "sport", "league", "name", "start_time", "status",
                "home_name", "away_name", "home_score", "away_score", "source", "betboom_odds_json", "tennis_games_score"
            ),
            "sport = ?",
            arrayOf(sport),
            null,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                events.add(
                    SportEvent(
                        id = cursor.getString(0),
                        sport = cursor.getString(1),
                        league = cursor.getString(2),
                        name = cursor.getString(3),
                        startTime = cursor.getString(4),
                        status = cursor.getString(5),
                        homeName = cursor.getString(6),
                        awayName = cursor.getString(7),
                        homeScore = cursor.getString(8),
                        awayScore = cursor.getString(9),
                        source = cursor.getString(10),
                        betBoomOddsJson = cursor.getString(11),
                        tennisGamesScore = cursor.getString(12)
                    )
                )
            }
        }
        // Fetch the complete local history before applying the 500-event cap.
        // SQL text ordering is incorrect for ISO-8601 timestamps with different offsets.
        return sortEventsByStartTime(events, descending = true).take(500)
    }

    private fun saveOddsSnapshot(db: SQLiteDatabase, event: SportEvent) {
        val rawOdds = event.betBoomOddsJson?.takeIf { it.isNotBlank() } ?: return
        val parsed = parseBetBoomOdds(rawOdds) ?: return
        val signature = oddsSnapshotSignature(parsed) ?: return
        val lastSnapshot = db.query(
            "odds_snapshots",
            arrayOf("id", "signature", "provider_updated_at"),
            "event_id = ?",
            arrayOf(event.id),
            null,
            null,
            "captured_at DESC, id DESC",
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                Triple(
                    cursor.getLong(0),
                    cursor.getString(1),
                    if (cursor.isNull(2)) null else cursor.getLong(2)
                )
            }
        }

        // Preserve the maximum known provider timestamp across retained history.
        // A payload without updatedAt must not erase the watermark for later checks.
        val maximumProviderUpdatedAt = db.rawQuery(
            "SELECT MAX(provider_updated_at) FROM odds_snapshots WHERE event_id = ?",
            arrayOf(event.id)
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
        val latestProviderUpdatedAt = latestKnownOddsProviderTimestamp(
            lastSnapshot?.third,
            maximumProviderUpdatedAt
        )
        if (isOddsSnapshotOlderThanLatest(parsed.updatedAt, latestProviderUpdatedAt)) return

        if (lastSnapshot?.second == signature) {
            val incomingUpdatedAt = parsed.updatedAt
            if (incomingUpdatedAt != null &&
                (latestProviderUpdatedAt == null || incomingUpdatedAt > latestProviderUpdatedAt)
            ) {
                val timestampValues = ContentValues().apply {
                    put("provider_updated_at", incomingUpdatedAt)
                }
                db.update(
                    "odds_snapshots",
                    timestampValues,
                    "id = ?",
                    arrayOf(lastSnapshot.first.toString())
                )
            }
            return
        }

        val values = ContentValues().apply {
            put("event_id", event.id)
            put("captured_at", System.currentTimeMillis())
            if (parsed.updatedAt == null) putNull("provider_updated_at")
            else put("provider_updated_at", parsed.updatedAt)
            put("signature", signature)
            put("odds_json", rawOdds)
        }
        db.insertOrThrow("odds_snapshots", null, values)
        db.execSQL(
            """
            DELETE FROM odds_snapshots
            WHERE event_id = ?
              AND id NOT IN (
                  SELECT id FROM odds_snapshots
                  WHERE event_id = ?
                  ORDER BY captured_at DESC, id DESC
                  LIMIT 200
              )
              AND id != COALESCE((
                  SELECT id FROM odds_snapshots
                  WHERE event_id = ?
                    AND provider_updated_at IS NOT NULL
                  ORDER BY provider_updated_at DESC, id DESC
                  LIMIT 1
              ), -1)
            """.trimIndent(),
            arrayOf(event.id, event.id, event.id)
        )
    }

    fun getOddsSnapshots(eventId: String, limit: Int = 50): List<OddsSnapshot> {
        val snapshots = mutableListOf<OddsSnapshot>()
        readableDatabase.query(
            "odds_snapshots",
            arrayOf("id", "event_id", "captured_at", "provider_updated_at", "signature", "odds_json"),
            "event_id = ?",
            arrayOf(eventId),
            null,
            null,
            "captured_at DESC, id DESC",
            limit.coerceIn(1, 200).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                snapshots += OddsSnapshot(
                    id = cursor.getLong(0),
                    eventId = cursor.getString(1),
                    capturedAt = cursor.getLong(2),
                    providerUpdatedAt = if (cursor.isNull(3)) null else cursor.getLong(3),
                    signature = cursor.getString(4),
                    oddsJson = cursor.getString(5)
                )
            }
        }
        return snapshots
    }

    /** One consistent snapshot of every stored row, including odds and the journal. */
    fun exportBackup(): String {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val tables = JSONObject()
            for (table in listOf("events", "bets", "odds_snapshots")) {
                val rows = JSONArray()
                db.query(table, null, null, null, null, null, null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val row = JSONObject()
                        for (i in 0 until cursor.columnCount) {
                            val value: Any = when (cursor.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                                Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i)
                                Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
                                else -> error("Unsupported backup value")
                            }
                            row.put(cursor.getColumnName(i), value)
                        }
                        rows.put(row)
                    }
                }
                tables.put(table, rows)
            }
            val backup = JSONObject().put("format", "sport-master-backup")
                .put("version", 1).put("databaseVersion", db.version)
                .put("createdAt", java.time.Instant.now().toString()).put("tables", tables)
            db.setTransactionSuccessful()
            return backup.toString()
        } finally { db.endTransaction() }
    }


    /** Merge a validated backup atomically. Existing event and journal IDs win. */
    fun importBackup(text: String): List<Int> {
        val tables = BackupDocument.parse(text)
        val db = writableDatabase
        require(db.version == 5)
        val counts = mutableListOf<Int>()
        db.beginTransaction()
        try {
            for (table in BackupDocument.tables) {
                val columns = linkedMapOf<String, Pair<String, Boolean>>()
                db.rawQuery("PRAGMA table_info(" + table + ")", null).use { c ->
                    while (c.moveToNext()) columns[c.getString(1)] = c.getString(2) to (c.getInt(3) != 0)
                }
                val rows = tables.getJSONArray(table)
                var added = 0
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    require(row.keys().asSequence().toSet() == columns.keys) { "Invalid columns" }
                    val values = ContentValues()
                    for ((name, spec) in columns) {
                        val v = row.get(name)
                        when {
                            v === JSONObject.NULL -> {
                                require(!spec.second) { "Missing required value" }
                                values.putNull(name)
                            }
                            spec.first == "TEXT" -> {
                                require(v is String)
                                values.put(name, v)
                            }
                            spec.first == "INTEGER" -> {
                                require(v is Int || v is Long)
                                values.put(name, (v as Number).toLong())
                            }
                            spec.first == "REAL" -> {
                                require(v is Number && v.toDouble().isFinite())
                                values.put(name, v.toDouble())
                            }
                            else -> error("Invalid value")
                        }
                    }
                    require(!row.getString(if (table == "odds_snapshots") "event_id" else "id").isBlank())
                    if (table == "bets") {
                        require(row.getString("status") in BetStatus.values().map { it.name })
                        require(row.getDouble("odds") > 1 && row.getDouble("stake") > 0)
                    }
                    if (table == "odds_snapshots") {
                        // Autoincrement IDs belong to each installation. Deduplicate by content.
                        values.remove("id")
                        val exists = db.rawQuery(
                            "SELECT 1 FROM odds_snapshots WHERE event_id=? AND captured_at=? AND signature=? AND odds_json=? LIMIT 1",
                            arrayOf(row.getString("event_id"),row.getLong("captured_at").toString(),
                                row.getString("signature"),row.getString("odds_json"))
                        ).use { it.moveToFirst() }
                        if (exists) continue
                    } else {
                        val exists = db.rawQuery("SELECT 1 FROM " + table + " WHERE id=? LIMIT 1",
                            arrayOf(row.getString("id"))).use { it.moveToFirst() }
                        if (exists) continue
                    }
                    db.insertOrThrow(table, null, values)
                    added++
                }
                counts.add(added)
            }
            db.setTransactionSuccessful()
            return counts
        } finally { db.endTransaction() }
    }

    fun saveBet(bet: BetRecord) {
        val values = ContentValues().apply {
            put("id", bet.id)
            put("event_id", bet.eventId)
            put("event_start_time", bet.eventStartTime)
            put("sport", bet.sport)
            put("league", bet.league)
            put("home_name", bet.homeName)
            put("away_name", bet.awayName)
            put("market", bet.market)
            put("selection", bet.selection)
            put("odds", bet.odds)
            put("stake", bet.stake)
            put("placed_at", bet.placedAt)
            put("status", bet.status.name)
            if (bet.settledAt == null) putNull("settled_at") else put("settled_at", bet.settledAt)
        }
        writableDatabase.insertOrThrow("bets", null, values)
    }

    fun getBets(): List<BetRecord> {
        val bets = mutableListOf<BetRecord>()
        readableDatabase.query(
            "bets",
            arrayOf("id", "event_id", "event_start_time", "sport", "league", "home_name", "away_name",
                "market", "selection", "odds", "stake", "placed_at", "status", "settled_at"),
            null, null, null, null, "placed_at DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val status = runCatching { BetStatus.valueOf(cursor.getString(12)) }.getOrDefault(BetStatus.OPEN)
                bets += BetRecord(
                    id = cursor.getString(0),
                    eventId = cursor.getString(1),
                    eventStartTime = cursor.getString(2),
                    sport = cursor.getString(3),
                    league = cursor.getString(4),
                    homeName = cursor.getString(5),
                    awayName = cursor.getString(6),
                    market = cursor.getString(7),
                    selection = cursor.getString(8),
                    odds = cursor.getDouble(9),
                    stake = cursor.getDouble(10),
                    placedAt = cursor.getLong(11),
                    status = status,
                    settledAt = if (cursor.isNull(13)) null else cursor.getLong(13)
                )
            }
        }
        return bets
    }

    fun updateBetStatus(id: String, status: BetStatus, settledAt: Long = System.currentTimeMillis()): Int {
        val values = ContentValues().apply {
            put("status", status.name)
            put("settled_at", if (status == BetStatus.OPEN) null else settledAt)
        }
        return writableDatabase.update("bets", values, "id = ?", arrayOf(id))
    }

}
