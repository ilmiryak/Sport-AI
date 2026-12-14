package com.example.sportai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun httpExplanation(code: Int): String = when (code) {
    401 -> "авторизация не прошла"
    403 -> "доступ запрещён, причина не указана"
    429 -> "превышен лимит запросов"
    in 500..599 -> "ошибка сервера"
    else -> "запрос отклонён"
}

internal fun httpLabel(code: Int) = "HTTP $code · ${httpExplanation(code)}"

internal fun feedIssues(message: String?): List<String> {
    // Store only allowlisted source names and numeric codes, never raw response bodies.
    return message.orEmpty().lines().flatMap { line ->
        val source = when {
            line.startsWith("ESPN") -> "ESPN"
            line.startsWith("SPORT MASTER AI Backend") -> "Сервер событий"
            "SportStatsAPI" in line || "КХЛ" in line -> "КХЛ"
            "Live Tennis API" in line -> "Live Tennis API"
            "SportAPI.ai" in line -> "SportAPI.ai"
            else -> "Лента событий"
        }
        Regex("""\bHTTP\s+([45]\d{2})\b""", RegexOption.IGNORE_CASE).findAll(line)
            .map { "$source · " + httpLabel(it.groupValues[1].toInt()) }.toList()
    }.distinct()
}

internal fun localCheckTime(instant: Instant): String =
    DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault()).format(instant)

internal fun describeDataHealth(payload: String): String {
    val root = JSONObject(payload)
    val odds = root.getJSONObject("odds")
    val errors = odds.optJSONArray("errors")
    val reasons = (0 until (errors?.length() ?: 0)).mapNotNull { i ->
        val error = errors?.optString(i).orEmpty()
        val code = Regex("http_([45][0-9]{2})").matchEntire(error)?.groupValues?.get(1)?.toInt()
        when {
            code != null -> httpLabel(code)
            error == "quota" -> "исчерпан лимит"
            error == "timeout" -> "истекло время ожидания"
            error == "invalid_payload" -> "неверный формат данных"
            else -> null
        }
    }.distinct()
    val stamp = runCatching { Instant.parse(odds.optString("checkedAt")) }.getOrNull()
    val state = when (odds.optString("state")) {
        "failed" -> if (reasons.isEmpty()) "обновление не удалось" else reasons.joinToString(", ")
        "not_configured" -> "источник не настроен"
        "no_result" -> "результат последнего запроса ещё не получен"
        "stale" -> "данные устарели"
        "ok" -> "запрос выполнен"
        "unavailable" -> "диагностика недоступна"
        else -> "нет сведений об обновлении"
    }
    val archive = when (root.optString("archive")) {
        "populated" -> "есть матчи"
        "empty" -> "пуст"
        "not_configured" -> "не подключён"
        else -> "состояние неизвестно"
    }
    return buildString {
        append("Коэффициенты · API-Sport.ru\n$state")
        if (stamp != null) append("\nПоследний ответ · " + localCheckTime(stamp))
        append("\n\nОблачный архив D1 · $archive")
        if (root.opt("archiveEnabled") == false) append("\nАвтозапись выключена")
        append("\nВстроенная история Elo работает отдельно.")
    }
}

internal suspend fun checkDataHealth(base: String): String = withContext(Dispatchers.IO) {
    if (base.isBlank()) return@withContext "Сервер не настроен."
    var connection: HttpURLConnection? = null
    try {
        val request = URL(base.trimEnd('/') + "/health/data").openConnection() as HttpURLConnection
        connection = request
        request.connectTimeout = 6000
        request.readTimeout = 8000
        request.useCaches = false
        request.setRequestProperty("Accept", "application/json")
        val code = request.responseCode
        if (code !in 200..299) return@withContext "Сервер диагностики · " + httpLabel(code)
        describeDataHealth(request.inputStream.bufferedReader().use { it.readText() })
    } catch (_: java.io.IOException) {
        "Сервер диагностики недоступен. Проверьте соединение."
    } catch (_: org.json.JSONException) {
        "Не удалось прочитать ответ диагностики."
    } finally {
        connection?.disconnect()
    }
}
