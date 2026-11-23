
package ru.hamster768.uroki.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.hamster768.uroki.data.BellTime
import java.time.LocalTime

private val bellDays = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ")

private fun bellFormat(time: LocalTime): String =
    "%02d:%02d".format(time.hour, time.minute)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BellScheduleScreen(
    bells: List<BellTime>,
    onBack: () -> Unit,
    onSave: (List<BellTime>) -> Unit
) {
    var day by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<BellTime?>(null) }
    var showDialog by remember { mutableStateOf(false) }
    var copyDialog by remember { mutableStateOf(false) }

    val dayBells = bells
        .filter { it.dayOfWeek == day }
        .sortedBy { it.lessonNumber }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Расписание звонков") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Назад") }
                },
                actions = {
                    TextButton(
                        enabled = dayBells.isNotEmpty(),
                        onClick = { copyDialog = true }
                    ) {
                        Text("Копировать")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = null
                showDialog = true
            }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                bellDays.forEachIndexed { index, name ->
                    FilterChip(
                        selected = day == index,
                        onClick = { day = index },
                        label = { Text(name) }
                    )
                }
            }

            Text(
                "Звонки на ${bellDays[day]}",
                modifier = Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.titleLarge
            )

            Text(
                "Время настраивается отдельно для каждого дня.",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )

            if (dayBells.isEmpty()) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Время звонков ещё не задано")
                        TextButton(onClick = {
                            editing = null
                            showDialog = true
                        }) {
                            Text("Добавить первый звонок")
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(dayBells, key = { it.lessonNumber }) { bell ->
                        ElevatedCard(
                            onClick = {
                                editing = bell
                                showDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.large
                                ) {
                                    Text(
                                        bell.lessonNumber.toString().padStart(2, '0'),
                                        Modifier.padding(
                                            horizontal = 14.dp,
                                            vertical = 12.dp
                                        ),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }

                                Spacer(Modifier.width(16.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${bellFormat(bell.start)} — ${bellFormat(bell.end)}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        "${bell.lessonNumber}-й урок",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                TextButton(
                                    onClick = {
                                        onSave(
                                            bells.filterNot {
                                                it.dayOfWeek == day &&
                                                        it.lessonNumber == bell.lessonNumber
                                            }
                                        )
                                    }
                                ) {
                                    Text(
                                        "Удалить",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        var number by remember(editing?.lessonNumber, day) {
            mutableIntStateOf(
                editing?.lessonNumber ?: run {
                    (1..20).firstOrNull { n ->
                        dayBells.none { it.lessonNumber == n }
                    } ?: 20
                }
            )
        }

        var start by remember(editing?.lessonNumber, day) {
            mutableStateOf(
                editing?.start ?: LocalTime.of(8, 0)
            )
        }

        var end by remember(editing?.lessonNumber, day) {
            mutableStateOf(
                editing?.end ?: LocalTime.of(8, 40)
            )
        }

        var numberExpanded by remember { mutableStateOf(false) }
        var timeTarget by remember { mutableStateOf<String?>(null) }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = {
                Text(if (editing == null) "Новый звонок" else "Изменить звонок")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box {
                        OutlinedButton(
                            onClick = { numberExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("$number-й урок")
                        }

                        DropdownMenu(
                            expanded = numberExpanded,
                            onDismissRequest = { numberExpanded = false }
                        ) {
                            (1..12).forEach { n ->
                                DropdownMenuItem(
                                    text = { Text("$n-й урок") },
                                    onClick = {
                                        number = n
                                        numberExpanded = false
                                        error = null
                                    }
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { timeTarget = "start" },
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("НАЧАЛО", style = MaterialTheme.typography.labelSmall)
                                Text(bellFormat(start), style = MaterialTheme.typography.titleLarge)
                            }
                        }

                        OutlinedButton(
                            onClick = { timeTarget = "end" },
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("КОНЕЦ", style = MaterialTheme.typography.labelSmall)
                                Text(bellFormat(end), style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }

                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val collision = dayBells.any {
                        it.lessonNumber == number &&
                                it.lessonNumber != editing?.lessonNumber
                    }

                    val overlap = dayBells.any {
                        it.lessonNumber != editing?.lessonNumber &&
                                start.isBefore(it.end) &&
                                it.start.isBefore(end)
                    }

                    when {
                        !start.isBefore(end) ->
                            error = "Конец должен быть позже начала"

                        collision ->
                            error = "Для этого урока звонок уже существует"

                        overlap ->
                            error = "Время пересекается с другим уроком"

                        else -> {
                            val result = BellTime(
                                dayOfWeek = day,
                                lessonNumber = number,
                                start = start,
                                end = end
                            )

                            onSave(
                                bells.filterNot {
                                    it.dayOfWeek == day &&
                                            it.lessonNumber == editing?.lessonNumber
                                } + result
                            )

                            showDialog = false
                        }
                    }
                }) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Отмена")
                }
            }
        )

        timeTarget?.let { target ->
            BellTimePicker(
                title = if (target == "start") "Начало урока" else "Конец урока",
                initial = if (target == "start") start else end,
                onDismiss = { timeTarget = null },
                onConfirm = {
                    if (target == "start") start = it else end = it
                    error = null
                    timeTarget = null
                }
            )
        }
    }

    if (copyDialog) {
        var targetDay by remember { mutableIntStateOf((day + 1) % 5) }

        AlertDialog(
            onDismissRequest = { copyDialog = false },
            title = { Text("Копировать звонки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Выбери день, в который нужно скопировать время.")
                    bellDays.forEachIndexed { index, name ->
                        if (index != day) {
                            FilterChip(
                                selected = targetDay == index,
                                onClick = { targetDay = index },
                                label = { Text(name) }
                            )
                        }
                    }
                    Text(
                        "Существующие звонки целевого дня будут заменены.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val copied = dayBells.map {
                        it.copy(dayOfWeek = targetDay)
                    }
                    onSave(
                        bells.filterNot { it.dayOfWeek == targetDay } + copied
                    )
                    day = targetDay
                    copyDialog = false
                }) {
                    Text("Заменить")
                }
            },
            dismissButton = {
                TextButton(onClick = { copyDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BellTimePicker(
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TimePicker(state = state)
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(LocalTime.of(state.hour, state.minute))
            }) {
                Text("Выбрать")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
