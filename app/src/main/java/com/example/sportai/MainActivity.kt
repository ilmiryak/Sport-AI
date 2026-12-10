package com.example.sportai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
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

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun SportMasterApp() {
    var selectedSport by remember { mutableStateOf("Футбол") }
    var selectedSection by remember { mutableStateOf("События") }
    var selectedEvent by remember { mutableStateOf<SportEvent?>(null) }
    var feed by remember { mutableStateOf<FeedResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var isForeground by remember { mutableStateOf(true) }
    val dataRepository = remember {
        val sources = buildList<SportsDataSource> {
            // Prefer the project's normalized backend feed. ESPN remains a fallback
            // for competitions or dates not yet covered by the backend providers.
            if (BuildConfig.SPORTS_BACKEND_URL.isNotBlank()) {
                add(BackendSportsDataSource(BuildConfig.SPORTS_BACKEND_URL))
            }
            add(EspnScoreboardProvider())
        }
        SportsDataRepository(sources)
    }
    val context = LocalContext.current
    val database = remember { SportsDatabase(context.applicationContext) }
    val refreshMutex = remember { Mutex() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val sports = listOf("Футбол", "Теннис", "Хоккей")
    val allEvents = feed?.events.orEmpty()
    val upcomingEvents = allEvents.filterNot { MatchStatus.isCompleted(it) }
    val completedEvents = allEvents.filter { MatchStatus.isCompleted(it) }.sortedByDescending { it.startTime }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isForeground = true
                Lifecycle.Event.ON_PAUSE -> isForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    suspend fun refreshFeed(force: Boolean) {
        refreshMutex.withLock {
        try {
            if (force) dataRepository.invalidateCache(selectedSport)
            loading = feed == null
            refreshing = true
            val latest = dataRepository.load(selectedSport)
            val storedEvents = withContext(Dispatchers.IO) {
                runCatching {
                    if (latest.events.isNotEmpty()) database.saveEvents(latest.events)
                    database.getEvents(selectedSport)
                }.getOrDefault(emptyList())
            }
            feed = when {
                latest.events.isNotEmpty() && storedEvents.isNotEmpty() -> latest.copy(events = storedEvents)
                latest.events.isNotEmpty() -> latest
                storedEvents.isNotEmpty() -> latest.copy(
                    events = storedEvents,
                    message = "${latest.message ?: "Нет новых событий."} Показаны ранее сохранённые события."
                )
                else -> latest
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (feed == null) feed = FeedResult(emptyList(), "ESPN Scoreboard", "—", "Не удалось загрузить события. Проверьте интернет.")
        } finally {
            loading = false
            refreshing = false
        }
        }
    }

    LaunchedEffect(selectedSport, selectedSection, isForeground) {
        if ((selectedSection == "События" || selectedSection == "Результаты") && isForeground) {
            feed = null
            refreshFeed(force = false)
            while (true) {
                delay(60_000L)
                refreshFeed(force = false)
            }
        } else if (selectedSection == "Аналитика") {
            feed = null
            val savedEvents = withContext(Dispatchers.IO) {
                runCatching { database.getEvents(selectedSport) }.getOrDefault(emptyList())
            }
            feed = FeedResult(
                events = savedEvents,
                source = "Локальная история",
                updatedAt = "Данные из памяти устройства",
                message = if (savedEvents.isEmpty()) "Для этого вида спорта пока нет сохранённых событий." else null
            )
        }
    }

    val pullRefreshState = rememberPullRefreshState(
        refreshing = refreshing,
        onRefresh = { coroutineScope.launch { refreshFeed(force = true) } }
    )

    Scaffold(
        containerColor = Background,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                listOf("События", "Результаты", "Аналитика", "Источники").forEach { section ->
                    NavigationBarItem(
                        selected = selectedSection == section,
                        onClick = { selectedSection = section },
                        icon = { Text(when (section) { "События" -> "▦"; "Результаты" -> "▣"; "Аналитика" -> "◈"; else -> "⌁" }, fontSize = 20.sp) },
                        label = { Text(section) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Accent, selectedTextColor = Accent,
                            indicatorColor = Color(0xFF263B32), unselectedTextColor = Muted)
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding)
                .then(if (selectedSection == "События" || selectedSection == "Результаты") Modifier.pullRefresh(pullRefreshState) else Modifier)
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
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
                                Text(if (refreshing) "Обновление…" else "Автопроверка: 60 сек.", color = Accent, fontSize = 10.sp)
                            }
                            Text("Источник: ${feed?.source ?: "ESPN Scoreboard"}", color = Muted, fontSize = 12.sp)
                            Text("Обновлено: ${EventDateFormatter.formatTimestamp(feed?.updatedAt ?: "—")}", color = Muted, fontSize = 11.sp)
                            feed?.message?.let { Text(it, color = Color(0xFFFFC857), fontSize = 12.sp) }
                        }
                    }
                }
                if (!loading && upcomingEvents.isNotEmpty()) {
                    items(upcomingEvents, key = { it.id }) { event -> EventCard(event, onClick = { selectedEvent = event }) }
                } else if (!loading) {
                    item { SectionCard("Нет предстоящих матчей", "Сейчас нет событий со статусом ожидания или в эфире. Завершённые матчи находятся во вкладке «Результаты».", "События") }
                }
                item {
                    SectionCard("Рынки анализа", "Победа / ничья / поражение • тоталы • форы. Расчёт вероятностей будет добавлен после проверки качества исторических данных.", "Следующий этап")
                }
            } else if (selectedSection == "Результаты") {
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
                            Text("Завершённые матчи: ${completedEvents.size}", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Результаты сохраняются в памяти устройства и используются для исторической аналитики.", color = Muted, fontSize = 12.sp)
                            Text("Источник: ${feed?.source ?: "Локальная история"}", color = Muted, fontSize = 11.sp)
                            Text("Обновлено: ${EventDateFormatter.formatTimestamp(feed?.updatedAt ?: "—")}", color = Muted, fontSize = 11.sp)
                            feed?.message?.let { Text(it, color = Color(0xFFFFC857), fontSize = 12.sp) }
                        }
                    }
                }
                if (!loading && completedEvents.isNotEmpty()) {
                    items(completedEvents, key = { it.id }) { event -> EventCard(event, isResult = true, onClick = { selectedEvent = event }) }
                } else if (!loading) {
                    item { SectionCard("Пока нет результатов", "Когда источник подтвердит завершение матча, он автоматически появится здесь. Перенесённые и отменённые встречи не попадут в результаты.", "История матчей") }
                }
            } else if (selectedSection == "Аналитика") {
                AnalyticsSection(
                    events = feed?.events.orEmpty(),
                    selectedSport = selectedSport,
                    onSportSelected = { selectedSport = it }
                )
            } else {
                item {
                    SectionCard(
                        "ESPN Scoreboard",
                        "Основной источник событий в текущей версии. Это неофициальный публичный интерфейс ESPN: доступность и состав данных могут меняться, а покрытие турниров может быть неполным.",
                        "Используется приложением"
                    )
                }
                item {
                    if (BuildConfig.SPORTS_BACKEND_URL.isNotBlank()) {
                        SectionCard(
                            "SPORT MASTER AI Backend",
                            "Адрес сервера задан в сборке. Приложение запрашивает нормализованные события для футбола, тенниса и хоккея. Фактическая доступность зависит от настройки сервера и поставщиков.",
                            "Адрес настроен"
                        )
                    } else {
                        SectionCard(
                            "SPORT MASTER AI Backend",
                            "Подключение подготовлено, но сервер ещё не развёрнут и адрес не задан. Сейчас приложение получает события через ESPN. Следующий этап — настройка Cloudflare Worker, хранилища и ключей поставщиков.",
                            "Ожидает настройки"
                        )
                    }
                }
                item {
                    SectionCard(
                        "Проверка данных",
                        "Перед добавлением расчёта вероятностей необходимо проверить полноту событий, корректность счетов и совпадение данных между независимыми поставщиками.",
                        "Следующий этап"
                    )
                }
            }
            item {
                Text("Данные предоставляются внешним источником и могут быть неполными. Прогнозы не гарантируют результат.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
        if (selectedSection == "События" || selectedSection == "Результаты") {
            PullRefreshIndicator(
                refreshing = refreshing,
                state = pullRefreshState,
                modifier = Modifier.align(Alignment.TopCenter),
                contentColor = Accent
            )
        }
        selectedEvent?.let { event ->
            AlertDialog(
                onDismissRequest = { selectedEvent = null },
                title = { Text(event.league, color = Accent) },
                text = {
                    Column(
                        modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text(event.homeName.ifBlank { event.name }, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(
                            (if (event.sport == "Теннис") "Счёт по сетам: " else "Счёт: ") +
                                listOfNotNull(event.homeScore, event.awayScore).joinToString(" : ").ifBlank { "ещё не начался" },
                            color = Accent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(event.awayName, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Статус: ${event.status}", color = Muted)
                        Text("Начало: ${EventDateFormatter.format(event.startTime)}", color = Muted)
                        Text("Источник: ${event.source}", color = Muted)
                        Divider(color = Muted.copy(alpha = 0.25f))
                        BetBoomOddsDetails(event)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { selectedEvent = null }) { Text("Закрыть", color = Accent) }
                },
                containerColor = Panel
            )
        }
        }
    }
}

@Composable
fun EventCard(event: SportEvent, isResult: Boolean = false, onClick: () -> Unit = {}) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(event.league, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(event.status, color = Muted, fontSize = 11.sp)
            }
            if (event.homeName.isNotBlank() || event.awayName.isNotBlank()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(event.homeName.ifBlank { event.name }, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text((if (event.sport == "Теннис") "Сеты " else "") + listOfNotNull(event.homeScore, event.awayScore).joinToString(" : ").ifBlank { "—" }, color = Accent, fontWeight = FontWeight.Bold)
                    Text(event.awayName, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
            } else {
                Text(event.name, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Text("${if (isResult) "Дата матча" else "Начало"}: ${EventDateFormatter.format(event.startTime)}", color = Muted, fontSize = 11.sp)
            Text("Источник: ${event.source}", color = Muted, fontSize = 10.sp)
            BetBoomOddsPreview(event)
        }
    }
}

@Composable
private fun BetBoomOddsPreview(event: SportEvent) {
    val odds = remember(event.betBoomOddsJson) { parseBetBoomOdds(event.betBoomOddsJson) }
    val resultMarket = odds?.markets?.firstOrNull {
        it.key in setOf("match_result", "full_time_result", "result")
    }
    val prices = resultMarket?.selections.orEmpty().mapNotNull { selection ->
        selection.factor?.let { "${selection.label}: ${formatOdds(it)}" }
    }
    if (odds != null && odds.markets.isNotEmpty()) {
        val summary = when {
            !odds.isBettingActive -> "приём ставок приостановлен"
            prices.isNotEmpty() -> prices.joinToString(" · ")
            else -> "доступно рынков: ${odds.markets.size}"
        }
        Text("BetBoom: $summary", color = if (odds.isBettingActive) Accent else Color(0xFFFFC857), fontSize = 11.sp)
    }
}

@Composable
private fun BetBoomOddsDetails(event: SportEvent) {
    val odds = remember(event.betBoomOddsJson) { parseBetBoomOdds(event.betBoomOddsJson) }
    if (odds == null || odds.markets.isEmpty()) {
        Text(
            "BetBoom: подтверждённые коэффициенты для этого матча пока не найдены.",
            color = Color(0xFFFFC857),
            fontSize = 12.sp
        )
        return
    }
    Text("BETBOOM", color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    if (!odds.isBettingActive) {
        Text("Приём ставок у букмекера приостановлен.", color = Color(0xFFFFC857), fontSize = 12.sp)
    }
    odds.markets.forEach { market ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                market.label + if (market.suspended || market.status == "suspended") " · приостановлен" else "",
                color = if (market.suspended || market.status == "suspended") Color(0xFFFFC857) else Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            )
            market.selections.forEach { selection ->
                val value = when {
                    selection.factor != null -> formatOdds(selection.factor)
                    selection.lines.isNotEmpty() -> selection.lines.joinToString(" · ") {
                        "${formatOdds(it.argument)}: ${formatOdds(it.factor)}"
                    }
                    else -> "—"
                }
                Text("${selection.label}: $value", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

internal fun formatOdds(value: Double): String =
    String.format(java.util.Locale("ru", "RU"), "%.2f", value)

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
