package com.example.sportai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

@Composable
internal fun BackupSection(database: SportsDatabase) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val counts = withContext(Dispatchers.IO) {
                        val data = database.exportBackup()
                        val root = org.json.JSONObject(data).getJSONObject("tables")
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("Cannot open destination")
                        output.use { it.write(data.toByteArray(Charsets.UTF_8)); it.flush() }
                        listOf("events", "bets", "odds_snapshots").map { root.getJSONArray(it).length() }
                    }
                    message = "Копия сохранена. Матчей ${counts[0]}, записей журнала ${counts[1]}, снимков коэффициентов ${counts[2]}."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message = "Не удалось сохранить копию. Выберите доступную папку и повторите."
                } finally { busy = false }
            }
        }
    }
    Column {
        Text("Резервная копия данных")
        Text("Матчи, журнал и изменения коэффициентов. Файл содержит личные записи. Храните его в надёжном месте.")
        Button(enabled = !busy, onClick = {
            launcher.launch("Sport-AI-backup-" + java.time.LocalDate.now() + ".json")
        }) { Text(if (busy) "Сохранение…" else "Сохранить копию") }
        if (message.isNotBlank()) Text(message)
        Text("Автоматическое восстановление из этого файла пока не добавлено.")
    }
}
