package com.example.sportai

import org.junit.Assert.assertEquals
import org.junit.Test

class EventDateFormatterTest {
    @Test
    fun formatsUtcTimestampInLocalTimeZone() {
        val result = EventDateFormatter.format("2026-12-08T10:30:00Z")
        assertEquals(
            java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date.from(java.time.Instant.parse("2026-12-08T10:30:00Z"))),
            result
        )
    }

    @Test
    fun formatsIsoTimestampWithMilliseconds() {
        val result = EventDateFormatter.formatTimestamp("2026-12-09T20:00:04.252Z")
        assertEquals(
            java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date.from(java.time.Instant.parse("2026-12-09T20:00:04.252Z"))),
            result
        )
    }

    @Test
    fun keepsUnknownDateVisibleInsteadOfHidingIt() {
        assertEquals("неизвестно", EventDateFormatter.format("неизвестно"))
    }

    @Test
    fun handlesEmptyDate() {
        assertEquals("Время не указано", EventDateFormatter.format(""))
    }
}
