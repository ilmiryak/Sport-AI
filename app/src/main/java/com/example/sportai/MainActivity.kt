package com.example.sportai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
        setContent {
            SportAITheme {
                SportMasterApp()
            }
        }
    }
}

@Composable
fun SportAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Background,
            surface = Panel,
            onBackground = Color.White,
            onSurface = Color.White
        ),
        content = content
    )
}

@Composable
fun SportMasterApp() {
    var selectedSport by remember { mutableStateOf("Все") }
    var selectedSection by remember { mutableStateOf("События") }
    val sports = listOf("Все", "Футбол", "Теннис", "Хоккей")

    Scaffold(
        containerColor = Background,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                listOf("События", "Аналитика", "Источники").forEach { section ->
                    NavigationBarItem(
                        selected = selectedSection == section,
                        onClick = { selectedSection = section },
                        icon = {
                            Text(
                                text = when (section) {
                                    "События" -> "▦"
                                    "Аналитика" -> "◈"
                                    else -> "⌁"
                                },
                                fontSize = 20.sp
                            )
                        },
                        label = { Text(section) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Accent,
                            selectedTextColor = Accent,
                            indicatorColor = Color(0xFF263B32),
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("SPORT MASTER AI", color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("Спортивная аналитика", color = Muted, fontSize = 13.sp)
                    }
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF263B32), RoundedCornerShape(50))
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                    ) {
                        Text("MVP", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            item {
                StatusCard()
            }

            if (selectedSection == "События") {
                item {
                    Text("Вид спорта", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        sports.forEach { sport ->
                            FilterChip(
                                selected = selectedSport == sport,
                                onClick = { selectedSport = sport },
                                label = { Text(sport) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF263B32),
                                    selectedLabelColor = Accent,
                                    labelColor = Muted
                                )
                            )
                        }
                    }
                }
                item {
                    SectionCard(
                        title = "Матчи и турниры",
                        subtitle = "Список событий появится после подключения спортивных источников данных.",
                        tag = selectedSport
                    )
                }
                item {
                    SectionCard(
                        title = "Рынки анализа",
                        subtitle = "Победа / ничья / поражение • тоталы • форы",
                        tag = "В разработке"
                    )
                }
            } else if (selectedSection == "Аналитика") {
                item {
                    SectionCard(
                        title = "Центр аналитики",
                        subtitle = "Здесь будут расчёты вероятностей, сравнение коэффициентов и обоснование прогнозов. Сейчас аналитические модули ещё не подключены.",
                        tag = "Ожидает данные"
                    )
                }
                item {
                    SectionCard(
                        title = "Поддерживаемые дисциплины",
                        subtitle = "Футбол • Теннис • Хоккей",
                        tag = "3 вида спорта"
                    )
                }
            } else {
                item {
                    SectionCard(
                        title = "Источники спортивных данных",
                        subtitle = "Подключение бесплатных API и проверка их ограничений — следующий этап разработки. Ключи доступа не будут храниться в открытом коде приложения.",
                        tag = "Не подключены"
                    )
                }
            }

            item {
                Text(
                    "Прогнозы не гарантируют результат. Приложение предназначено для аналитики и сравнения данных.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
fun StatusCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(Color(0xFFFFC857), RoundedCornerShape(50))
                )
                Text("Система запущена", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Основные модули находятся в разработке. Реальные матчи и прогнозы пока не загружаются.",
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        }
    }
}

@Composable
fun SectionCard(title: String, subtitle: String, tag: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Text(tag.uppercase(), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
