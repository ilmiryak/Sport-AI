package com.example.sportai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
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
    var pending by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    pending = withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri) ?: error("No file")
                        val bytes = input.use { stream ->
                            val result = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = stream.read(buffer)
                                if (n < 0) break
                                require(result.size() + n <= BackupDocument.maxBytes)
                                result.write(buffer,0,n)
                            }
                            result.toByteArray()
                        }
                        String(bytes, Charsets.UTF_8).also { BackupDocument.parse(it) }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                  catch (_: Exception) { message = "Файл не прочитан или формат копии не поддерживается." }
                finally { busy = false }
            }
        }
    }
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
    if (pending != null) {
        AlertDialog(onDismissRequest = { if (!busy) pending = null },
            title = { Text("Восстановить данные?") },
            text = { Text("Новые записи будут добавлены. Совпадающие матчи и записи журнала сохранят текущие значения. После восстановления заново откройте нужный раздел.") },
            dismissButton = { TextButton(enabled = !busy, onClick = { pending = null }) { Text("Отмена") } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                val data = pending ?: return@TextButton
                busy = true
                scope.launch {
                    try {
                        val counts = withContext(Dispatchers.IO) { database.importBackup(data) }
                        pending = null
                        message = "Добавлено матчей ${counts[0]}, записей журнала ${counts[1]}, снимков коэффициентов ${counts[2]}."
                    } catch (cancelled: CancellationException) { throw cancelled }
                      catch (_: Exception) { message = "Восстановление не выполнено. Изменения отменены."; pending = null }
                    finally { busy = false }
                }
            }) { Text("Восстановить") } })
    }
    Column {
        Text("Резервная копия данных")
        Text("Матчи, журнал и изменения коэффициентов. Файл содержит личные записи. Храните его в надёжном месте.")
        Button(enabled = !busy, onClick = {
            launcher.launch("Sport-AI-backup-" + java.time.LocalDate.now() + ".json")
        }) { Text(if (busy) "Сохранение…" else "Сохранить копию") }
        if (message.isNotBlank()) Text(message)
        Button(enabled = !busy && pending == null, onClick = { importLauncher.launch(arrayOf("application/json","application/octet-stream")) }) {
            Text("Восстановить из копии")
        }
    }
}
