
package ru.hamster768.uroki.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.hamster768.uroki.data.*
import java.util.UUID

private val scheduleDays = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditorScreen(
    subjects: List<Subject>,
    lessons: List<Lesson>,
    onBack: () -> Unit,
    onSubjects: () -> Unit,
    onSave: (List<Lesson>) -> Unit
) {
    var selectedDay by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Lesson?>(null) }
    var showDialog by remember { mutableStateOf(false) }
    var showCopy by remember { mutableStateOf(false) }

    val dayLessons = lessons
        .filter { it.dayOfWeek == selectedDay }
        .sortedBy { it.lessonNumber }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Учебная сетка") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Назад") }
                },
                actions = {
                    TextButton(onClick = onSubjects) {
                        Text("Предметы")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                if (subjects.isNotEmpty()) {
                    editing = null
                    showDialog = true
                } else {
                    onSubjects()
                }
            }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                scheduleDays.forEachIndexed { index, day ->
                    FilterChip(
                        selected = selectedDay == index,
                        onClick = { selectedDay = index },
                        label = { Text(day) }
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${scheduleDays[selectedDay]} · ${dayLessons.size} уроков",
                    style = MaterialTheme.typography.titleLarge
                )

                TextButton(
                    enabled = dayLessons.isNotEmpty(),
                    onClick = { showCopy = true }
                ) {
                    Text("Копировать день")
                }
            }

            if (subjects.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Сначала добавь предметы")
                        Button(onClick = onSubjects) {
                            Text("Открыть каталог")
                        }
                    }
                }
            } else if (dayLessons.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Здесь пока пусто. Добавь первый урок.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(dayLessons, key = { it.id }) { lesson ->
                        val subject = subjects.firstOrNull {
                            it.id == lesson.subjectId
                        }

                        ElevatedCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                editing = lesson
                                showDialog = true
                            }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.large
                                ) {
                                    Text(
                                        lesson.lessonNumber.toString().padStart(2, '0'),
                                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }

                                Spacer(Modifier.width(14.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        subject?.name ?: "Предмет не найден",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        "Кабинет ${lesson.classroom.ifBlank { "не указан" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                TextButton(onClick = {
                                    editing = lesson
                                    showDialog = true
                                }) {
                                    Text("Изменить")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        var subjectId by remember(editing?.id) {
            mutableStateOf(editing?.subjectId ?: subjects.first().id)
        }
        var classroom by remember(editing?.id) {
            mutableStateOf(
                editing?.let { lesson ->
                    lesson.classroom.ifBlank {
                        subjects.firstOrNull { it.id == lesson.subjectId }?.defaultClassroom.orEmpty()
                    }
                } ?: subjects.first().defaultClassroom
            )
        }
        var number by remember(editing?.id) {
            mutableIntStateOf(
                editing?.lessonNumber ?: (1..20).first {
                        n -> dayLessons.none { it.lessonNumber == n }
                }
            )
        }
        var subjectExpanded by remember { mutableStateOf(false) }
        var numberExpanded by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(if (editing == null) "Добавить урок" else "Изменить урок") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box {
                        OutlinedButton(
                            onClick = { subjectExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(subjects.firstOrNull { it.id == subjectId }?.name ?: "Предмет")
                        }
                        DropdownMenu(
                            expanded = subjectExpanded,
                            onDismissRequest = { subjectExpanded = false }
                        ) {
                            subjects.forEach { subject ->
                                DropdownMenuItem(
                                    text = { Text(subject.name) },
                                    onClick = {
                                        subjectId = subject.id
                                        if (classroom.isBlank()) classroom = subject.defaultClassroom
                                        subjectExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Box {
                        OutlinedButton(
                            onClick = { numberExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Номер урока: $number")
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
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = classroom,
                        onValueChange = { classroom = it },
                        label = { Text("Кабинет или место (необязательно)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val conflict = dayLessons.any {
                        it.id != editing?.id && it.lessonNumber == number
                    }

                    if (conflict) {
                        error = "Этот номер урока уже занят"
                    } else {
                        val result = Lesson(
                            id = editing?.id ?: UUID.randomUUID().toString(),
                            subjectId = subjectId,
                            dayOfWeek = selectedDay,
                            lessonNumber = number,
                            classroom = classroom.trim()
                        )

                        onSave(
                            lessons.filterNot { it.id == result.id } + result
                        )
                        showDialog = false
                    }
                }) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                Row {
                    if (editing != null) {
                        TextButton(onClick = {
                            onSave(lessons.filterNot { it.id == editing!!.id })
                            showDialog = false
                        }) {
                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showDialog = false }) {
                        Text("Отмена")
                    }
                }
            }
        )
    }

    if (showCopy) {
        var targetDay by remember { mutableIntStateOf((selectedDay + 1) % 5) }

        AlertDialog(
            onDismissRequest = { showCopy = false },
            title = { Text("Копировать расписание") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Куда скопировать ${scheduleDays[selectedDay]}?")
                    scheduleDays.forEachIndexed { index, day ->
                        if (index != selectedDay) {
                            FilterChip(
                                selected = targetDay == index,
                                onClick = { targetDay = index },
                                label = { Text(day) }
                            )
                        }
                    }
                    Text(
                        "Уроки выбранного дня будут заменены.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val copied = dayLessons.map {
                        it.copy(
                            id = UUID.randomUUID().toString(),
                            dayOfWeek = targetDay
                        )
                    }

                    onSave(
                        lessons.filterNot { it.dayOfWeek == targetDay } + copied
                    )
                    selectedDay = targetDay
                    showCopy = false
                }) {
                    Text("Заменить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCopy = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}
