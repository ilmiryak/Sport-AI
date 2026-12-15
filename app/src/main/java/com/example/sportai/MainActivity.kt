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
    var betEntryEvent by remember { mutableStateOf<SportEvent?>(null) }
    var journalBets by remember { mutableStateOf(emptyList<BetRecord>()) }
    var journalRevision by remember { mutableIntStateOf(0) }
    var selectedEventOddsHistory by remember { mutableStateOf(emptyList<OddsSnapshot>()) }
    var oddsHistoryRevision by remember { mutableIntStateOf(0) }
    var feed by remember { mutableStateOf<FeedResult?>(null) }
    val lastFeedErrors = remember { mutableStateMapOf<String, String>() }
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var isForeground by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("sport_master_settings", android.content.Context.MODE_PRIVATE) }
    var autoRefreshEnabled by remember { mutableStateOf(preferences.getBoolean("auto_refresh", true)) }
    var refreshIntervalSeconds by remember { mutableIntStateOf(preferences.getInt("refresh_interval_seconds", 60).coerceIn(60, 300)) }
    var showOdds by remember { mutableStateOf(preferences.getBoolean("show_odds", true)) }
    var eventFilter by remember { mutableStateOf("Все") }
    val dataRepository = remember {
        val sources = buildList<SportsDataSource> {
            // Prefer the normalized SPORT MASTER AI feed; ESPN remains the fallback.
            if (BuildConfig.SPORTS_BACKEND_URL.isNotBlank()) {
                add(BackendSportsDataSource(BuildConfig.SPORTS_BACKEND_URL))
            }
            add(EspnScoreboardProvider())
        }
        SportsDataRepository(sources)
    }
    val database = remember { SportsDatabase(context.applicationContext) }
    val refreshMutex = remember { Mutex() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val sports = listOf("Футбол", "Теннис", "Хоккей")
    val allEvents = feed?.events.orEmpty()
    val upcomingEvents = sortEventsByStartTime(allEvents.filterNot {
        MatchStatus.isCompleted(it) || MatchStatus.isUnavailable(it) || MatchStatus.isStaleInProgress(it)
    })
    val completedEvents = sortEventsByStartTime(allEvents.filter { MatchStatus.isCompleted(it) }, descending = true)
    val visibleUpcomingEvents = upcomingEvents.filter { event ->
        val live = MatchStatus.isLive(event.status) || event.status.contains("live", true) || event.status.contains("in progress", true) ||
            event.status.contains("в эфире", true) || event.status.contains("идёт", true) ||
            event.status.contains("период", true) || event.status.contains("сет", true)
        when (eventFilter) { "В эфире" -> live; "Предстоящие" -> !live; else -> true }
    }
    LaunchedEffect(autoRefreshEnabled, refreshIntervalSeconds, showOdds) {
        preferences.edit().putBoolean("auto_refresh", autoRefreshEnabled)
            .putInt("refresh_interval_seconds", refreshIntervalSeconds)
            .putBoolean("show_odds", showOdds).apply()
    }

    LaunchedEffect(selectedEvent?.id, oddsHistoryRevision) {
        val eventId = selectedEvent?.id
        selectedEventOddsHistory = if (eventId == null) emptyList() else withContext(Dispatchers.IO) {
            runCatching { database.getOddsSnapshots(eventId, 10) }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(selectedSection, journalRevision) {
        if (selectedSection == "Журнал") {
            journalBets = withContext(Dispatchers.IO) {
                runCatching { database.getBets() }.getOrDefault(emptyList())
            }
        }
    }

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
            val sport = selectedSport
            if (force) dataRepository.invalidateCache(sport)
            loading = feed == null
            refreshing = true
            val latest = dataRepository.load(sport)
            val issues = feedIssues(latest.message)
            if (issues.isNotEmpty()) {
                lastFeedErrors[sport] = localCheckTime(java.time.Instant.now()) + "\n" + issues.joinToString("\n")
            }
            val storedEvents = withContext(Dispatchers.IO) {
                runCatching {
                    if (latest.events.isNotEmpty()) database.saveEvents(latest.events)
                    database.getEvents(sport)
                }.getOrDefault(emptyList())
            }
            if (sport != selectedSport) return@withLock
            feed = when {
                latest.events.isNotEmpty() && storedEvents.isNotEmpty() -> latest.copy(events = storedEvents)
                latest.events.isNotEmpty() -> latest
                storedEvents.isNotEmpty() -> latest.copy(
                    events = storedEvents,
                    message = "${latest.message ?: "Нет новых событий."} Показаны ранее сохранённые события."
                )
                else -> latest
            }
            selectedEvent?.id?.let { selectedId ->
                storedEvents.firstOrNull { it.id == selectedId }?.let { selectedEvent = it }
                oddsHistoryRevision++
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (feed == null) {
                feed = FeedResult(emptyList(), "ESPN Scoreboard", "—", "Не удалось загрузить события. Проверьте интернет.")
            } else {
                Unit
            }
        } finally {
            loading = false
            refreshing = false
        }
        }
    }

    LaunchedEffect(selectedSport, selectedSection, isForeground, autoRefreshEnabled, refreshIntervalSeconds) {
        if ((selectedSection == "События" || selectedSection == "Результаты") && isForeground) {
            feed = null
            refreshFeed(force = false)
            if (autoRefreshEnabled) {
                while (true) {
                    delay(refreshIntervalSeconds * 1_000L)
                    refreshFeed(force = false)
                }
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
                listOf("События", "Результаты", "Аналитика", "Журнал", "Настройки").forEach { section ->
                    NavigationBarItem(
                        selected = selectedSection == section,
                        onClick = { selectedSection = section },
                        icon = { Text(when (section) { "События" -> "▦"; "Результаты" -> "▣"; "Аналитика" -> "◈"; "Журнал" -> "▤"; else -> "⚙" }, fontSize = 20.sp) },
                        label = {
                            val shortLabel = when (section) {
                                "Результаты" -> "Итоги"
                                "Аналитика" -> "Анализ"
                                "Настройки" -> "Опции"
                                else -> section
                            }
                            Text(shortLabel, maxLines = 1, softWrap = false, fontSize = 11.sp,
                                letterSpacing = 0.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        },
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
                    Text("SPORT MASTER AI", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(selectedSport.uppercase(), color = Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                loading -> "Загрузка матчей…"
                                refreshing -> "Обновление…"
                                autoRefreshEnabled -> "Автообновление · ${refreshIntervalSeconds / 60} мин."
                                else -> "Автообновление выключено"
                            },
                            color = Muted,
                            fontSize = 10.sp
                        )
                        Text(EventDateFormatter.formatTimestamp(feed?.updatedAt ?: "—"), color = Muted, fontSize = 10.sp)
                    }
                    feed?.message?.let { Text(it, color = Color(0xFFFFC857), fontSize = 11.sp) }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("Все", "В эфире", "Предстоящие").forEach { filter ->
                            FilterChip(selected = eventFilter == filter, onClick = { eventFilter = filter }, label = { Text(filter) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF263B32), selectedLabelColor = Accent, labelColor = Muted))
                        }
                    }
                }
                if (!loading && visibleUpcomingEvents.isNotEmpty()) {
                    items(visibleUpcomingEvents, key = { it.id }) { event -> EventCard(event, showOdds = showOdds, onClick = { selectedEvent = event }) }
                } else if (!loading) {
                    item { SectionCard("Нет предстоящих матчей", "Сейчас нет событий со статусом ожидания или в эфире. Завершённые матчи находятся во вкладке «Результаты».", "События") }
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
                    items(completedEvents, key = { it.id }) { event -> EventCard(event, isResult = true, showOdds = showOdds, onClick = { selectedEvent = event }) }
                } else if (!loading) {
                    item {
                        val explanation = if (selectedSport == "Теннис")
                            "На устройстве пока нет подтверждённых итогов. Основная лента тенниса загружает текущие и предстоящие матчи. Исчезновение матча из эфира не подтверждает результат."
                        else "Покажем счёт после подтверждения результата. Перенесённые и отменённые встречи сюда не попадут."
                        SectionCard("Пока нет результатов", explanation, "История матчей")
                    }
                }
            } else if (selectedSection == "Аналитика") {
                AnalyticsSection(
                    events = feed?.events.orEmpty(),
                    selectedSport = selectedSport,
                    onSportSelected = { selectedSport = it },
                    showOdds = showOdds
                )
            } else if (selectedSection == "Журнал") {
                BetJournalSection(journalBets) { betId, status ->
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) {
                            database.updateBetStatus(betId, status)
                        }
                        journalRevision++
                    }
                }
            } else {
                item(key = "health") { SourceHealthCard(lastFeedErrors.toMap()) }
                item { BackupSection(database) }
                item {
                    SettingsSection(autoRefreshEnabled, { autoRefreshEnabled = it }, refreshIntervalSeconds, { refreshIntervalSeconds = it }, showOdds, { showOdds = it }, { coroutineScope.launch { refreshFeed(force = true) } })
                }
                item {
                    SectionCard(
                        "SPORT MASTER AI Backend",
                        "Основной источник событий. Cloudflare Worker отдаёт нормализованные данные футбола, тенниса и хоккея; ESPN остаётся резервом, если сервер не вернул подходящие предстоящие матчи. Доступность зависит от поставщиков данных.",
                        "Основной источник"
                    )
                }
                item {
                    SectionCard(
                        "ESPN Scoreboard",
                        "Резервный источник событий. Это неофициальный публичный интерфейс: доступность и покрытие турниров могут меняться.",
                        "Резервный источник"
                    )
                }
                item {
                    SectionCard(
                        "Проверка данных",
                        "Модель футбола и хоккея экспериментальная. Для оценки надёжности нужна большая независимая историческая выборка и сравнение с базовыми моделями. Для тенниса добавлена экспериментальная Elo-модель; она требует проверки на отдельной исторической выборке и не учитывает покрытие, турнир и травмы.",
                        "Ограничения модели"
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
                        modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text(event.homeName.ifBlank { event.name }, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(
                            (if (event.sport == "Теннис") "Счёт по сетам: " else "Счёт: ") +
                                scoreText(event),
                            color = Accent,
                            fontWeight = FontWeight.Bold
                        )
                        if (!MatchStatus.isScheduled(event.status) && event.sport == "Теннис") {
                            Text("Геймы: " + (event.tennisGamesScore?.takeIf { it.isNotBlank() } ?: "—"), color = Muted)
                        }
                        Text(event.awayName, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Статус: ${event.status}", color = Muted)
                        Text("Начало: ${EventDateFormatter.format(event.startTime)}", color = Muted)
                        Text("Источник: ${event.source}", color = Muted)
                        Divider(color = Muted.copy(alpha = 0.25f))
                        Text("АНАЛИТИКА", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        if (event.sport == "Теннис") {
                            val tennisAssessment = remember(event.id, feed?.events) {
                                TennisPredictionCalculator.predict(event, feed?.events.orEmpty())
                            }
                            val tennisEstimate = tennisAssessment.prediction
                            if (tennisEstimate == null) {
                                Text(
                                    "Недостаточно истории: нужно минимум 3 более ранних завершённых матча для каждого игрока. Сейчас: ${tennisAssessment.homeSampleSize} и ${tennisAssessment.awaySampleSize}.",
                                    color = Muted,
                                    fontSize = 12.sp
                                )
                            } else {
                                Text(
                                    "Вероятность по Elo: ${tennisEstimate.homeWinPercent.toInt()}% · ${tennisEstimate.awayWinPercent.toInt()}%",
                                    color = Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Рейтинг: ${event.homeName} ${tennisEstimate.homeRating.toInt()} · ${event.awayName} ${tennisEstimate.awayRating.toInt()}",
                                    color = Color.White,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "Выборка: ${tennisEstimate.homeSampleSize} / ${tennisEstimate.awaySampleSize}. Без поправок на покрытие, турнир и состав; оценка экспериментальная.",
                                    color = Muted,
                                    fontSize = 10.sp
                                )
                            }
                        } else {
                            val eventAssessment = remember(event.id, feed?.events) {
                                MatchPredictionCalculator.predict(event, feed?.events.orEmpty())
                            }
                            val estimate = eventAssessment.prediction
                            if (estimate == null) {
                                Text(
                                    "Недостаточно сохранённой истории: нужно минимум 5 более ранних матчей для каждой команды в этой лиге у этого источника. Сейчас: ${eventAssessment.homeSampleSize} и ${eventAssessment.awaySampleSize}.",
                                    color = Muted,
                                    fontSize = 12.sp
                                )
                            } else {
                                Text(
                                    "Ожидаемый счёт: " + String.format(java.util.Locale.US, "%.2f : %.2f", estimate.expectedHomeGoals, estimate.expectedAwayGoals),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (estimate.isHockey) "Победа хозяев: ${estimate.homeWinPercent.toInt()}% · Победа гостей: ${estimate.awayWinPercent.toInt()}%"
                                    else "П1: ${estimate.homeWinPercent.toInt()}% · X: ${estimate.drawPercent.toInt()}% · П2: ${estimate.awayWinPercent.toInt()}%",
                                    color = Accent,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "Тотал ${estimate.totalLine}: ${estimate.overPercent.toInt()}% · Фора хозяев −1.5: ${estimate.homeMinusOnePointFivePercent.toInt()}%",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "Выборка: ${eventAssessment.homeSampleSize} / ${eventAssessment.awaySampleSize}. Эта лига и источник. Для футбола учитывается только статус FT. Экспериментальная оценка, не откалибрована.",
                                    color = Muted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        Divider(color = Muted.copy(alpha = 0.25f))
                        if (showOdds) BetBoomOddsBlock(event, compact = false)
                        OddsHistoryBlock(selectedEventOddsHistory)
                        Button(
                            onClick = {
                                betEntryEvent = event
                                selectedEvent = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF263B32))
                        ) {
                            Text("Записать ставку", color = Accent)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { selectedEvent = null }) { Text("Закрыть", color = Accent) }
                },
                containerColor = Panel
            )
        }
        betEntryEvent?.let { event ->
            BetEntryDialog(
                event = event,
                onDismiss = { betEntryEvent = null },
                onSave = { bet ->
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) { database.saveBet(bet) }
                        journalRevision++
                        betEntryEvent = null
                        selectedSection = "Журнал"
                    }
                }
            )
        }
        }
    }
}

@Composable
fun EventCard(event: SportEvent, isResult: Boolean = false, showOdds: Boolean = true, onClick: () -> Unit = {}) {
    val scheduled = MatchStatus.isScheduled(event.status)
    val home = event.homeName.ifBlank { event.name }.ifBlank { "Хозяева" }
    val away = event.awayName.ifBlank { "Гости" }
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(event.league, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1)
                Text(
                    if (isResult) EventDateFormatter.format(event.startTime) else if (scheduled) "Предстоящий" else event.status,
                    color = if (scheduled) Muted else Accent,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(home, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f), maxLines = 1)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        if (scheduled) startLabel(event.startTime) else scoreText(event),
                        color = if (event.sport == "Теннис") Color.White else Accent,
                        fontSize = if (scheduled) 12.sp else if (event.sport == "Теннис") 20.sp else 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!scheduled && event.sport == "Теннис") {
                        Text("СЕТЫ", color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                }
                Text(away, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f), maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            if (!scheduled && event.sport == "Теннис") {
                Text(
                    "Геймы  " + (event.tennisGamesScore?.takeIf { it.isNotBlank() } ?: "—"),
                    color = Muted,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
            if (showOdds) BetBoomOddsBlock(event, compact = true)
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

@Composable
private fun SettingsSection(
    autoRefreshEnabled: Boolean, onAutoRefreshChange: (Boolean) -> Unit,
    refreshIntervalSeconds: Int, onRefreshIntervalChange: (Int) -> Unit,
    showOdds: Boolean, onShowOddsChange: (Boolean) -> Unit, onRefreshNow: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Настройки приложения", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Автоматическое обновление", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Работает, пока приложение открыто.", color = Muted, fontSize = 11.sp)
                    }
                    Switch(checked = autoRefreshEnabled, onCheckedChange = onAutoRefreshChange)
                }
                Text("Интервал обновления", color = Color.White, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(60, 120, 300).forEach { seconds ->
                        FilterChip(selected = refreshIntervalSeconds == seconds, onClick = { onRefreshIntervalChange(seconds) },
                            label = { Text("${seconds / 60} мин.") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF263B32), selectedLabelColor = Accent, labelColor = Muted))
                    }
                }
                Divider(color = Muted.copy(alpha = 0.2f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Показывать коэффициенты", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("В карточках матчей и аналитике.", color = Muted, fontSize = 11.sp)
                    }
                    Switch(checked = showOdds, onCheckedChange = onShowOddsChange)
                }
                Button(onClick = onRefreshNow, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF263B32))) {
                    Text("Обновить данные сейчас", color = Accent)
                }
            }
        }
        SectionCard("Данные и аналитика",
            "Основной источник — SPORT MASTER AI Backend, ESPN — резервный. Коэффициенты поступают отдельно от событий. Для проверки футбольного Elo в приложение встроены 8 602 матча. Оценки предстоящих игр зависят от истории на устройстве. Модели экспериментальные.",
            "Информация")
        Text("Настройки сохраняются на этом устройстве.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun SourceHealthCard(errors: Map<String, String>) {
    var revision by remember { mutableIntStateOf(0) }
    var health by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision) {
        health = checkDataHealth(BuildConfig.SPORTS_BACKEND_URL)
    }
    Card(colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Диагностика источников", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Последние HTTP-ошибки лент за сеанс", color = Muted, fontSize = 12.sp)
            if (errors.isEmpty()) {
                Text("Пока не зафиксированы", color = Color.White, fontSize = 13.sp)
            } else {
                errors.forEach { (sport, detail) ->
                    Text("$sport · $detail", color = Color(0xFFFFC857), fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
            Divider(color = Muted.copy(alpha = 0.2f))
            Text(health ?: "Проверяем сервер…", color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
            Text("Время устройства. Проверка читает статус сервера и не запрашивает новые коэффициенты.",
                color = Muted, fontSize = 11.sp, lineHeight = 15.sp)
            OutlinedButton(enabled = health != null, onClick = { health = null; revision++ }) {
                Text("Проверить сервер", color = Accent)
            }
        }
    }
}
