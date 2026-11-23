
package ru.hamster768.uroki.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.hamster768.uroki.data.Lesson
import ru.hamster768.uroki.data.Subject

private val baseSubjects = listOf(
    "Русский язык",
    "Литература",
    "Алгебра",
    "Геометрия",
    "История",
    "Обществознание",
    "География",
    "Физика",
    "Химия",
    "Биология",
    "Английский язык",
    "Информатика",
    "Физическая культура",
    "Технология",
    "Музыка",
    "Изобразительное искусство",
    "ОБЗР"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubjectCatalogScreen(
    subjects: List<Subject>,
    lessons: List<Lesson>,
    onBack: () -> Unit,
    onSave: (List<Subject>) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<Subject?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("Мои предметы")
                },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("←")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingSubject = null
                    showDialog = true
                }
            ) {
                Text(
                    "+",
                    style = MaterialTheme.typography.headlineMedium
                )
            }
        }
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {

            Text(
                text = "Каталог предметов",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp
                )
            )

            Text(
                text = "Предметы, которые можно добавлять в расписание.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = 20.dp,
                    vertical = 6.dp
                )
            )

            if (subjects.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Здесь пока пусто",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Text(
                        text = "Создай собственный каталог или воспользуйся готовым набором.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(20.dp))

                    Button(
                        onClick = {
                            onSave(
                                baseSubjects.map {
                                    Subject(name = it)
                                }
                            )
                        }
                    ) {
                        Text("Создать базовый набор")
                    }

                    TextButton(
                        onClick = {
                            showDialog = true
                        }
                    ) {
                        Text("Создать свой предмет")
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        horizontal = 16.dp,
                        vertical = 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = subjects,
                        key = { it.id }
                    ) { subject ->

                        val usageCount = lessons.count {
                            it.subjectId == subject.id
                        }

                        ElevatedCard(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 12.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = subject.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium
                                    )

                                    Text(
                                        text = buildString {
                                            append(if (usageCount == 0) "Пока не используется" else "В расписании: $usageCount")
                                            if (subject.defaultClassroom.isNotBlank()) append(" · каб. ${subject.defaultClassroom}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                TextButton(
                                    onClick = {
                                        editingSubject = subject
                                        showDialog = true
                                    }
                                ) {
                                    Text("Изменить")
                                }

                                IconButton(
                                    enabled = usageCount == 0,
                                    onClick = {
                                        onSave(
                                            subjects.filterNot {
                                                it.id == subject.id
                                            }
                                        )
                                    }
                                ) {
                                    Text(
                                        text = "×",
                                        color = if (usageCount == 0) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                        style = MaterialTheme.typography.titleLarge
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
        SubjectDialog(
            subject = editingSubject,
            existingSubjects = subjects,
            onDismiss = {
                showDialog = false
                editingSubject = null
            },
            onSave = { updatedSubject ->
                val updated = if (editingSubject == null) {
                    subjects + updatedSubject
                } else {
                    subjects.map {
                        if (it.id == updatedSubject.id) {
                            updatedSubject
                        } else {
                            it
                        }
                    }
                }

                onSave(updated)

                showDialog = false
                editingSubject = null
            }
        )
    }
}

@Composable
private fun SubjectDialog(
    subject: Subject?,
    existingSubjects: List<Subject>,
    onDismiss: () -> Unit,
    onSave: (Subject) -> Unit
) {
    var name by remember(subject?.id) {
        mutableStateOf(subject?.name ?: "")
    }
    var classroom by remember(subject?.id) {
        mutableStateOf(subject?.defaultClassroom ?: "")
    }
    var aliases by remember(subject?.id) {
        mutableStateOf(subject?.scanAliases?.joinToString(", ") ?: "")
    }
    var usePriority by remember(subject?.id) { mutableStateOf(subject?.scanPriorityEnabled ?: false) }
    var priorityDays by remember(subject?.id) { mutableStateOf(subject?.scanPriorityDays ?: emptyList()) }
    var priority by remember(subject?.id) { mutableStateOf((subject?.scanPriority ?: 1).toString()) }

    var error by remember {
        mutableStateOf<String?>(null)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (subject == null) {
                    "Новый предмет"
                } else {
                    "Изменить предмет"
                }
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = {
                        Text("Название предмета")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = classroom,
                    onValueChange = { classroom = it },
                    label = { Text("Кабинет по умолчанию") },
                    placeholder = { Text("например, 204") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = aliases,
                    onValueChange = { aliases = it },
                    label = { Text("Названия в таблице") },
                    placeholder = { Text("алгебра, алг.") },
                    supportingText = { Text("Через запятую — для распознавания расписания") },
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = usePriority, onCheckedChange = { usePriority = it })
                    Text("Назначать по приоритету при повторе")
                }
                Text("Дни недели")
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ").forEachIndexed { index, day ->
                        FilterChip(
                            selected = index in priorityDays,
                            onClick = { priorityDays = if (index in priorityDays) priorityDays - index else priorityDays + index },
                            label = { Text(day) }
                        )
                    }
                }
                OutlinedTextField(
                    value = priority,
                    onValueChange = { priority = it.filter(Char::isDigit) },
                    label = { Text("Числовой приоритет") },
                    supportingText = { Text("Меньшее число выбирается первым") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanName = name.trim()

                    when {
                        cleanName.isBlank() -> {
                            error = "Укажи название предмета"
                        }

                        existingSubjects.any {
                            it.id != subject?.id &&
                                    it.name.equals(cleanName, ignoreCase = true)
                        } -> {
                            error = "Такой предмет уже существует"
                        }

                        else -> {
                            onSave(
                                Subject(
                                    id = subject?.id
                                        ?: java.util.UUID.randomUUID().toString(),
                                    name = cleanName,
                                    defaultClassroom = classroom.trim(),
                                    scanAliases = aliases.split(",")
                                        .map { it.trim() }
                                        .filter { it.isNotBlank() }
                                        .distinct(),
                                    scanPriorityEnabled = usePriority,
                                    scanPriorityDays = priorityDays,
                                    scanPriority = priority.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                )
                            )
                        }
                    }
                }
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
