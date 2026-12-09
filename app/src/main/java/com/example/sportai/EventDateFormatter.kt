package com.example.sportai

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EventDateFormatter {
    private val inputPatterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mmX",
        "yyyy-MM-dd"
    )

    fun format(value: String): String {
        if (value.isBlank()) return "Время не указано"
        val parsed = inputPatterns.firstNotNullOfOrNull { pattern ->
            val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
            val position = ParsePosition(0)
            val date = parser.parse(value, position)
            date?.takeIf { position.index == value.length }
        } ?: return value

        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(parsed)
    }
}
