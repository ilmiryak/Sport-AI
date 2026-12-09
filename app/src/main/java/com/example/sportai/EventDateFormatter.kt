package com.example.sportai

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EventDateFormatter {
    private val inputPatterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ssXX",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mmXXX",
        "yyyy-MM-dd'T'HH:mmXX",
        "yyyy-MM-dd'T'HH:mmX",
        "yyyy-MM-dd"
    )

    private fun parse(value: String): Date? {
        if (value.isBlank()) return null
        return inputPatterns.firstNotNullOfOrNull { pattern ->
            val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
            val position = ParsePosition(0)
            parser.parse(value, position)?.takeIf { position.index == value.length }
        }
    }

    fun format(value: String): String {
        if (value.isBlank()) return "Время не указано"
        val parsed = parse(value) ?: return value
        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(parsed)
    }

    fun formatTimestamp(value: String): String {
        if (value.isBlank()) return "—"
        val parsed = parse(value) ?: return value
        return SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(parsed)
    }
}
