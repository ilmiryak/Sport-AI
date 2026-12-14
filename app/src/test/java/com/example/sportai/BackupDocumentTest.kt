package com.example.sportai
import org.junit.Test
import org.junit.Assert.*
class BackupDocumentTest {
    private val valid = """{"format":"sport-master-backup","version":1,"databaseVersion":5,"tables":{"events":[],"bets":[],"odds_snapshots":[]}}"""
    @Test fun acceptsEmptySnapshotAndPreservesNullAndLargeTimestamps() {
        val text = valid.replace("\"events\":[]", "\"events\":[{\"id\":\"a\",\"home_score\":null,\"saved_at\":1797270000000}]")
        val row = BackupDocument.parse(text).getJSONArray("events").getJSONObject(0)
        assertTrue(row.isNull("home_score"))
        assertEquals(1797270000000L,row.getLong("saved_at"))
    }
    @Test fun rejectsWrongVersionsMissingTablesAndNonObjectRows() {
        val invalid = listOf(valid.replace("\"version\":1","\"version\":2"),
            valid.replace("\"databaseVersion\":5","\"databaseVersion\":6"),
            valid.replace("\"events\":[]","\"events\":[null]"),
            valid.replace("\"events\":[]","\"injected\":[]"),
            valid.replace("sport-master-backup","other-app"))
        for (text in invalid) {
            assertTrue(runCatching { BackupDocument.parse(text) }.isFailure)
        }
    }
}
