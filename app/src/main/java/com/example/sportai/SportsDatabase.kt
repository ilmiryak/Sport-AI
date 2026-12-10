package com.example.sportai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class SportsDatabase(context: Context) : SQLiteOpenHelper(
    context,
    "sport_master.db",
    null,
    4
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
            "start_time DESC",
            "500"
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
        return events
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
