
package ru.hamster768.uroki.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import java.time.LocalTime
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
    onSave: (List<Lesson>) -> Unit,
    initialDay: Int = 0,
    title: String = "Учебная сетка",
    showWeekdays: Boolean = true,
    isTemporarySchedule: Boolean = false,
    temporaryBells: List<BellTime> = emptyList(),
    onSaveTemporaryBells: (List<BellTime>) -> Unit = {}
) {
    var selectedDay by remember { mutableIntStateOf(initialDay) }
    val pageState = rememberPagerState(pageCount = { if (isTemporarySchedule) 2 else 1 })
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Lesson?>(null) }
    var showDialog by remember { mutableStateOf(false) }
    var showCopy by remember { mutableStateOf(false) }

    val dayLessons = lessons
        .filter { it.dayOfWeek == selectedDay }
        .sortedBy { it.lessonNumber }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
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
            if (!isTemporarySchedule || pageState.currentPage == 0) FloatingActionButton(onClick = {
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
            if (isTemporarySchedule) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.Center) {
                    listOf("Уроки", "Звонки").forEachIndexed { index, label ->
                        FilterChip(selected = pageState.currentPage == index, onClick = {
                            scope.launch { pageState.animateScrollToPage(index) }
                        }, label = { Text(label) }, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
            }
            HorizontalPager(state = pageState, modifier = Modifier.weight(1f), userScrollEnabled = isTemporarySchedule) { page ->
                if (page == 1 && isTemporarySchedule) {
                    TemporaryBellEditor(bells = temporaryBells, day = initialDay, onSave = onSaveTemporaryBells)
                } else Column(Modifier.fillMaxSize()) {
            if (isTemporarySchedule) {
                Surface(
                    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        "ВРЕМЕННОЕ РАСПИСАНИЕ",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            if (showWeekdays) {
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
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (showWeekdays) "${scheduleDays[selectedDay]} · ${dayLessons.size} уроков" else "${dayLessons.size} уроков",
                    style = MaterialTheme.typography.titleLarge
                )

                if (showWeekdays) {
                    TextButton(
                        enabled = dayLessons.isNotEmpty(),
                        onClick = { showCopy = true }
                    ) {
                        Text("Копировать день")
                    }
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
                                        classroom = subject.defaultClassroom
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemporaryBellEditor(
    bells: List<BellTime>,
    day: Int,
    onSave: (List<BellTime>) -> Unit
) {
    var showingPicker by remember { mutableStateOf(false) }
    var number by remember { mutableIntStateOf((1..12).firstOrNull { n -> bells.none { it.lessonNumber == n } } ?: 1) }
    var start by remember { mutableStateOf(LocalTime.of(8, 0)) }
    var end by remember { mutableStateOf(LocalTime.of(8, 40)) }
    var target by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Временные звонки", style = MaterialTheme.typography.titleLarge)
        Text("Эти интервалы действуют только для выбранного дня.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..12).forEach { n ->
                FilterChip(selected = number == n, onClick = { number = n }, label = { Text("$n") })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { target = false; showingPicker = true }) { Text("Начало  %02d:%02d".format(start.hour, start.minute)) }
            OutlinedButton(onClick = { target = true; showingPicker = true }) { Text("Конец  %02d:%02d".format(end.hour, end.minute)) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            if (!start.isBefore(end)) error = "Конец должен быть позже начала"
            else {
                val newBell = BellTime(day, number, start, end)
                onSave(bells.filterNot { it.lessonNumber == number } + newBell)
                number = (1..12).firstOrNull { n -> bells.none { it.lessonNumber == n } } ?: 1
                error = null
            }
        }) { Text("Добавить звонок") }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(bells.sortedBy { it.lessonNumber }, key = { it.lessonNumber }) { bell ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${bell.lessonNumber}-й урок · %02d:%02d–%02d:%02d".format(bell.start.hour, bell.start.minute, bell.end.hour, bell.end.minute))
                        TextButton(onClick = { onSave(bells.filterNot { it.lessonNumber == bell.lessonNumber }) }) { Text("Удалить") }
                    }
                }
            }
        }
    }
    if (showingPicker) {
        val initial = if (target) end else start
        val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
        AlertDialog(onDismissRequest = { showingPicker = false }, title = { Text(if (target) "Конец звонка" else "Начало звонка") },
            text = { TimePicker(state) }, confirmButton = {
                TextButton(onClick = {
                    val value = LocalTime.of(state.hour, state.minute)
                    if (target) end = value else start = value
                    showingPicker = false
                }) { Text("Выбрать") }
            }, dismissButton = { TextButton(onClick = { showingPicker = false }) { Text("Отмена") } })
    }
}
