package com.example.sportai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF101318)
private val Panel = Color(0xFF1B222B)
private val Accent = Color(0xFF35D07F)
private val Muted = Color(0xFF9AA6B2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SportAITheme { SportMasterApp() } }
    }
}

@Composable
fun SportAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Accent, background = Background, surface = Panel,
            onBackground = Color.White, onSurface = Color.White),
        content = content
    )
}

@Composable
fun SportMasterApp() {
    var selectedSport by remember { mutableStateOf("Футбол") }
    var selectedSection by remember { mutableStateOf("События") }
    var refreshKey by remember { mutableIntStateOf(0) }
    var feed by remember { mutableStateOf<FeedResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    val provider = remember { EspnScoreboardProvider() }
    val context = LocalContext.current
    val database = remember { SportsDatabase(context.applicationContext) }
    val sports = listOf("Футбол", "Теннис", "Хоккей")

    LaunchedEffect(selectedSport, refreshKey) {
        loading = true
        feed = null
        val latest = provider.load(selectedSport)
        val storedEvents = withContext(Dispatchers.IO) {
            runCatching {
                if (latest.events.isNotEmpty()) database.saveEvents(latest.events)
                database.getEvents(selectedSport)
            }.getOrDefault(emptyList())
        }
        feed = when {
            latest.events.isNotEmpty() && storedEvents.isNotEmpty() ->
                latest.copy(events = storedEvents)
            latest.events.isNotEmpty() -> latest
            storedEvents.isNotEmpty() ->
                latest.copy(
                    events = storedEvents,
                    message = "${latest.message ?: "Нет новых событий."} Показаны ранее сохранённые события."
                )
            else -> latest
        }
        loading = false
    }

    Scaffold(
        containerColor = Background,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                listOf("События", "Аналитика", "Источники").forEach { section ->
                    NavigationBarItem(
                        selected = selectedSection == section,
                        onClick = { selectedSection = section },
                        icon = { Text(when (section) { "События" -> "▦"; "Аналитика" -> "◈"; else -> "⌁" }, fontSize = 20.sp) },
                        label = { Text(section) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Accent, selectedTextColor = Accent,
                            indicatorColor = Color(0xFF263B32), unselectedTextColor = Muted)
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("SPORT MASTER AI", color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("Спортивная аналитика", color = Muted, fontSize = 13.sp)
                    }
                    Text("MVP", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Color(0xFF263B32), RoundedCornerShape(50)).padding(horizontal = 11.dp, vertical = 7.dp))
                }
            }
            if (selectedSection == "События") {
                item {
                    Text("Вид спорта", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        sports.forEach { sport ->
                            FilterChip(selected = selectedSport == sport, onClick = { selectedSport = sport }, label = { Text(sport) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF263B32),
                                    selectedLabelColor = Accent, labelColor = Muted))
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(if (loading) "Загрузка событий..." else "Спортивные события", color = Color.White, fontWeight = FontWeight.SemiBold)
                                TextButton(onClick = { provider.invalidateCache(selectedSport); refreshKey++ }, enabled = !loading) { Text("Обновить", color = Accent) }
                            }
                            Text("Источник: ${feed?.source ?: "ESPN Scoreboard"}", color = Muted, fontSize = 12.sp)
                            Text("Обновлено: ${feed?.updatedAt ?: "—"}", color = Muted, fontSize = 11.sp)
                            feed?.message?.let { Text(it, color = Color(0xFFFFC857), fontSize = 12.sp) }
                        }
                    }
                }
                if (!loading && feed?.events?.isNotEmpty() == true) {
                    items(feed!!.events, key = { it.id }) { event -> EventCard(event) }
                }
                item {
                    SectionCard("Рынки анализа", "Победа / ничья / поражение • тоталы • форы. Расчёт вероятностей будет добавлен после проверки качества исторических данных.", "Следующий этап")
                }
            } else if (selectedSection == "Аналитика") {
                AnalyticsSection(
                    events = feed?.events.orEmpty(),
                    selectedSport = selectedSport,
                    onSportSelected = { selectedSport = it }
                )
            } else {
                item { SectionCard("ESPN Scoreboard", "Первый подключённый источник. Это неофициальный публичный интерфейс ESPN: доступность и состав данных могут меняться. Для тенниса и отдельных турниров покрытие может быть неполным.", "Подключён") }
                item { SectionCard("Следующее подключение", "Добавим независимые источники и будем сверять совпадения событий, чтобы не строить аналитику на одном поставщике.", "В разработке") }
            }
            item {
                Text("Данные предоставляются внешним источником и могут быть неполными. Прогнозы не гарантируют результат.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
fun EventCard(event: SportEvent) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(event.league, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(event.status, color = Muted, fontSize = 11.sp)
            }
            if (event.homeName.isNotBlank() || event.awayName.isNotBlank()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(event.homeName.ifBlank { event.name }, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(listOfNotNull(event.homeScore, event.awayScore).joinToString(" : ").ifBlank { "—" }, color = Accent, fontWeight = FontWeight.Bold)
                    Text(event.awayName, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
            } else {
                Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Text("Начало: ${EventDateFormatter.format(event.startTime)}", color = Muted, fontSize = 11.sp)
            Text("Источник: ${event.source}", color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
fun SectionCard(title: String, subtitle: String, tag: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Text(tag.uppercase(), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
