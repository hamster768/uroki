
package ru.hamster768.uroki.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.hamster768.uroki.data.*
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val mainDays = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ")

private val mainTimeFormat =
    DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember {
        ScheduleRepository(context.applicationContext)
    }

    var data by remember { mutableStateOf(ScheduleData()) }
    var screen by rememberSaveable { mutableStateOf("home") }
    var showTutorial by rememberSaveable { mutableStateOf(false) }
    val preferences = remember {
        context.getSharedPreferences("app_preferences", android.content.Context.MODE_PRIVATE)
    }

    LaunchedEffect(Unit) {
        if (!preferences.getBoolean("tutorial_completed", false)) {
            showTutorial = true
        }
    }

    fun finishTutorial() {
        preferences.edit().putBoolean("tutorial_completed", true).apply()
        showTutorial = false
    }
    val screenHistory = remember { mutableStateListOf<String>() }
    fun navigateTo(destination: String) {
        if (destination != screen) {
            screenHistory.add(screen)
            screen = destination
        }
    }
    fun navigateBack() {
        if (screenHistory.isNotEmpty()) {
            screen = screenHistory.removeAt(screenHistory.lastIndex)
        }
    }
    BackHandler(enabled = screenHistory.isNotEmpty(), onBack = ::navigateBack)

    var temporaryDate by remember { mutableStateOf(LocalDate.now()) }

    var now by remember { mutableStateOf(LocalTime.now()) }

    // Миграция и получение данных
    LaunchedEffect(repository) {
        repository.migrateLegacyData()

        repository.data.collect {
            data = it
        }
    }

    // Обновление таймера
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(1000)
        }
    }

    // Системный экспорт JSON
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val json = ScheduleBackup.encode(data)

            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver
                            .openOutputStream(uri)
                            ?: error("Не удалось открыть файл")

                        output.use {
                            it.write(json.toByteArray(Charsets.UTF_8))
                        }
                    }
                }

                Toast.makeText(
                    context,
                    if (result.isSuccess) "Расписание экспортировано"
                    else "Ошибка экспорта: ${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Системный импорт JSON
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val input = context.contentResolver
                            .openInputStream(uri)
                            ?: error("Не удалось открыть файл")

                        input.use {
                            it.bufferedReader().readText()
                        }
                    }
                }.mapCatching { json ->
                    ScheduleBackup.decode(json)
                }

                if (result.isSuccess) {
                    repository.replaceAll(result.getOrThrow())
                    Toast.makeText(
                        context,
                        "Расписание успешно импортировано",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        "Не удалось импортировать: ${result.exceptionOrNull()?.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    when (screen) {
        "home" -> MainScheduleScreen(
            data = data,
            now = now,
            onSettings = { navigateTo("settings") },
            onScan = { navigateTo("scanner") },
            onEditTemporary = { date ->
                temporaryDate = date
                navigateTo("temporaryEditor")
            },
            onDeleteTemporary = { date ->
                scope.launch {
                    repository.deleteTemporarySchedule(date.toString())
                }
            }
        )

        "temporaryEditor" -> {
            val date = temporaryDate
            val weekday = date.dayOfWeek.value - 1
            val existing = data.temporarySchedules.firstOrNull { it.date == date.toString() }
            var pendingTemporaryBells by remember(date) {
                mutableStateOf(existing?.bellTimes ?: data.bellTimes.filter { it.dayOfWeek == weekday })
            }
            ScheduleEditorScreen(
                subjects = data.subjects,
                lessons = existing?.lessons ?: data.lessons.filter { it.dayOfWeek == weekday },
                initialDay = weekday,
                title = "Временное расписание · ${date.format(DateTimeFormatter.ofPattern("d MMMM", Locale("ru")))}",
                showWeekdays = false,
                isTemporarySchedule = true,
                temporaryBells = pendingTemporaryBells,
                onSaveTemporaryBells = { updated ->
                    scope.launch {
                        pendingTemporaryBells = updated
                        repository.saveTemporarySchedule(TemporarySchedule(date.toString(), existing?.lessons ?: data.lessons.filter { it.dayOfWeek == weekday }, updated))
                    }
                },
                onBack = ::navigateBack,
                onSubjects = { navigateTo("subjects") },
                onSave = { updated ->
                    scope.launch {
                        repository.saveTemporarySchedule(
                            TemporarySchedule(date.toString(), updated, pendingTemporaryBells)
                        )
                    }
                }
            )
        }

        "settings" -> SettingsScreen(
            onBack = ::navigateBack,
            onTutorial = { showTutorial = true },
            onSubjects = { navigateTo("subjects") },
            onSchedule = { navigateTo("editor") },
            onBells = { navigateTo("bells") },
            onScan = { navigateTo("scanner") },
            onExport = {
                exportLauncher.launch("uroki-backup.json")
            },
            onImport = {
                importLauncher.launch(
                    arrayOf("application/json", "text/json")
                )
            }
        )

        "subjects" -> SubjectCatalogScreen(
            subjects = data.subjects,
            lessons = data.lessons,
            onBack = ::navigateBack,
            onSave = { updated ->
                scope.launch {
                    repository.saveSubjects(updated)
                }
            }
        )

        "editor" -> ScheduleEditorScreen(
            subjects = data.subjects,
            lessons = data.lessons,
            onBack = ::navigateBack,
            onSubjects = { navigateTo("subjects") },
            onSave = { updated ->
                scope.launch {
                    repository.saveLessons(updated)
                }
            }
        )

        "bells" -> BellScheduleScreen(
            bells = data.bellTimes,
            onBack = ::navigateBack,
            onSave = { updated ->
                scope.launch {
                    repository.saveBellTimes(updated)
                }
            }
        )

        "scanner" -> ScheduleScannerScreen(
            data = data,
            onBack = ::navigateBack,
            onImport = { imported, importedBells, permanent, selectedDay ->
                scope.launch {
                    if (permanent) {
                        if (importedBells.isNotEmpty()) {
                            val importedNumbers = importedBells.map { it.lessonNumber }.toSet()
                            repository.saveBellTimes(
                                data.bellTimes.filterNot {
                                    it.dayOfWeek == selectedDay && it.lessonNumber in importedNumbers
                                } + importedBells
                            )
                        }
                        repository.saveLessons(
                            data.lessons.filterNot { it.dayOfWeek == selectedDay } + imported
                        )
                    } else {
                        val monday = LocalDate.now().with(
                            java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
                        )
                        val temporaryDate = monday.plusDays(selectedDay.toLong())
                        val currentTemp = data.temporarySchedules.firstOrNull { it.date == temporaryDate.toString() }
                        val temporaryBells = importedBells.map { BellTime(selectedDay, it.lessonNumber, it.start, it.end) }
                        repository.saveTemporarySchedule(
                            TemporarySchedule(
                                date = temporaryDate.toString(),
                                lessons = imported,
                                bellTimes = temporaryBells.ifEmpty { currentTemp?.bellTimes.orEmpty() }
                            )
                        )
                    }
                    screenHistory.clear()
                    screen = "home"
                }
            }
        )
    }

    if (showTutorial) {
        TutorialDialog(
            onDismiss = ::finishTutorial,
            onImport = {
                finishTutorial()
                navigateTo("settings")
                importLauncher.launch(arrayOf("application/json", "text/json"))
            }
        )
    }
}

@Composable
private fun TutorialDialog(onDismiss: () -> Unit, onImport: () -> Unit) {
    val pages = listOf(
        "Расписание на неделю" to "Листай дни недели и смотри уроки на каждый день. Чтобы добавить или изменить уроки, открой ⚙ → Учебная сетка.",
        "Уроки и звонки" to "В учебной сетке можно указать предмет и кабинет. В разделе «Расписание звонков» настрой время уроков для каждого дня.",
        "Изменения на один день" to "Нужно заменить расписание только сегодня? Открой нужный день и выбери временное расписание — обычная неделя останется без изменений.",
        "Сканирование и перенос" to "Кнопка «Сканер» распознаёт фото таблицы. А через импорт JSON можно перенести постоянное расписание целиком: все уроки, звонки и предметы."
    )
    var page by rememberSaveable { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (page == pages.lastIndex) "Готово!" else "Коротко о приложении · ${page + 1}/${pages.size}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(pages[page].first, style = MaterialTheme.typography.titleMedium)
                Text(pages[page].second)
                if (page == pages.lastIndex) {
                    Text("Импортируем постоянное расписание целиком: все уроки, звонки и предметы из файла JSON.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            if (page < pages.lastIndex) {
                TextButton(onClick = { page++ }) { Text("Дальше") }
            } else {
                TextButton(onClick = onDismiss) { Text("Начать") }
            }
        },
        dismissButton = {
            if (page == pages.lastIndex) {
                TextButton(onClick = onImport) { Text("Импортировать") }
            } else {
                TextButton(onClick = onDismiss) { Text("Пропустить") }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScheduleScreen(
    data: ScheduleData,
    now: LocalTime,
    onSettings: () -> Unit,
    onScan: () -> Unit,
    onEditTemporary: (LocalDate) -> Unit,
    onDeleteTemporary: (LocalDate) -> Unit
) {
    val todayIndex = (LocalDate.now().dayOfWeek.value - 1)
        .coerceIn(0, 4)

    val pagerState = rememberPagerState(
        initialPage = todayIndex,
        pageCount = { 5 }
    )

    val scope = rememberCoroutineScope()
    val monday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun lessonsFor(day: Int): List<Lesson> {
        val date = monday.plusDays(day.toLong()).toString()
        return data.temporarySchedules.firstOrNull { it.date == date }?.lessons
            ?: data.lessons.filter { it.dayOfWeek == day }
    }
    fun bellsFor(day: Int): List<BellTime> {
        val date = monday.plusDays(day.toLong()).toString()
        return data.temporarySchedules.firstOrNull { it.date == date }
            ?.bellTimes?.takeIf { it.isNotEmpty() }
            ?: data.bellTimes.filter { it.dayOfWeek == day }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Uroki",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    TextButton(onClick = onScan) {
                        Text("Сканер")
                    }
                    IconButton(onClick = onSettings) {
                        Text("⚙", style = MaterialTheme.typography.titleLarge)
                    }
                }
            )
        }
    ) { padding ->

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val day = pagerState.currentPage
            val overviewLessons = lessonsFor(day).sortedBy { it.lessonNumber }
            LessonOverview(
                lessons = overviewLessons,
                subjects = data.subjects,
                bells = bellsFor(day),
                isToday = day == todayIndex,
                now = now,
                onEditBells = onSettings
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                mainDays.forEachIndexed { index, name ->
                    FilterChip(
                        selected = day == index,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(index)
                            }
                        },
                        label = { Text(name) }
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                ScheduleList(
                    lessons = lessonsFor(page).sortedBy { it.lessonNumber },
                    subjects = data.subjects,
                    bells = bellsFor(page),
                    day = page,
                    temporary = data.temporarySchedules.any { it.date == monday.plusDays(page.toLong()).toString() },
                    onEdit = onSettings,
                    onEditTemporary = { onEditTemporary(monday.plusDays(page.toLong())) },
                    onDeleteTemporary = { onDeleteTemporary(monday.plusDays(page.toLong())) }
                )
            }
        }
    }
}

// Верхний блок

@Composable
private fun DayProgressBar(
    lessons: List<Lesson>,
    bells: List<BellTime>,
    now: LocalTime,
    isToday: Boolean
) {
    val lessonBells = lessons.mapNotNull { bellFor(it, bells) }
    val first = lessonBells.minByOrNull { it.start } ?: return
    val last = lessonBells.maxByOrNull { it.end } ?: return
    val total = Duration.between(first.start, last.end).seconds.coerceAtLeast(1)
    val elapsed = Duration.between(first.start, now).seconds.coerceIn(0, total)
    val progress = if (isToday) elapsed.toFloat() / total else 0f
    val remaining = Duration.between(now, last.end).seconds.coerceAtLeast(0)
    val remainingText = "%d ч %02d мин".format(remaining / 3600, (remaining % 3600) / 60)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Учебный день", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (!isToday) "Весь день впереди" else if (now < first.start) "До первого звонка" else if (now >= last.end) "Занятия закончились" else "Осталось $remainingText",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.secondaryContainer,
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(first.start.format(mainTimeFormat), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            Text(last.end.format(mainTimeFormat), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun BreakCard(start: LocalTime, end: LocalTime) {
    val minutes = Duration.between(start, end).toMinutes()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Перемена",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Medium
            )
            Text(
                "$minutes минут · ${start.format(mainTimeFormat)}–${end.format(mainTimeFormat)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

@Composable
private fun LessonOverview(
    lessons: List<Lesson>,
    subjects: List<Subject>,
    bells: List<BellTime>,
    isToday: Boolean,
    now: LocalTime,
    onEditBells: () -> Unit
) {
    val indices = calculateLessonOverviewIndices(lessons, bells, now)
    val previousIndex = indices.previousIndex
    val currentIndex = indices.currentIndex
    val nextIndex = indices.nextIndex

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (lessons.isEmpty()) {
            Text(
                "На этот день уроков нет",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }

        if (!isToday) {
            DayProgressBar(lessons, bells, now, isToday = false)
            OverviewRow(
                "ПЕРВЫЙ УРОК",
                lessons.first(),
                1,
                subjects,
                bells
            )
            OverviewRow(
                "ВТОРОЙ УРОК",
                lessons.getOrNull(1),
                if (lessons.size > 1) 2 else null,
                subjects,
                bells
            )
            return@Column
        }

        DayProgressBar(lessons, bells, now, isToday = true)

        OverviewRow(
            "ПРОШЕДШИЙ",
            lessons.getOrNull(previousIndex),
            if (previousIndex >= 0) previousIndex + 1 else null,
            subjects,
            bells
        )

        when {
            currentIndex >= 0 -> {
                val lesson = lessons[currentIndex]
                val bell = bellFor(lesson, bells)!!

                CurrentStatus(
                    title = subjects.firstOrNull {
                        it.id == lesson.subjectId
                    }?.name ?: "Предмет",
                    subtitle = "Кабинет ${lesson.classroom}",
                    number = currentIndex + 1,
                    time = countdown(now, bell.end),
                    start = bell.start,
                    end = bell.end,
                    status = "СЕЙЧАС"
                )
            }

            nextIndex >= 0 -> {
                val lesson = lessons[nextIndex]
                val bell = bellFor(lesson, bells)!!

                CurrentStatus(
                    title = if (previousIndex < 0) {
                        "До начала занятий"
                    } else {
                        "Перемена"
                    },
                    subtitle = "Далее: ${
                        subjects.firstOrNull {
                            it.id == lesson.subjectId
                        }?.name ?: "Предмет"
                    } · каб. ${lesson.classroom}",
                    number = nextIndex + 1,
                    time = countdown(now, bell.start),
                    start = bell.start,
                    end = bell.end,
                    status = if (previousIndex < 0) "СКОРО" else "ПЕРЕМЕНА"
                )
            }

            bells.none { it.dayOfWeek == LocalDate.now().dayOfWeek.value - 1 } -> {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Время звонков не настроено")
                        TextButton(onClick = onEditBells) {
                            Text("Открыть настройки")
                        }
                    }
                }
            }

            else -> {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    Text(
                        "Занятия закончились",
                        Modifier.padding(20.dp),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        OverviewRow(
            "СЛЕДУЮЩИЙ",
            lessons.getOrNull(nextIndex),
            if (nextIndex >= 0) nextIndex + 1 else null,
            subjects,
            bells
        )
    }
}

private fun bellFor(
    lesson: Lesson,
    bells: List<BellTime>
): BellTime? = bells.firstOrNull {
    it.dayOfWeek == lesson.dayOfWeek &&
            it.lessonNumber == lesson.lessonNumber
}

@Composable
private fun OverviewRow(
    label: String,
    lesson: Lesson?,
    number: Int?,
    subjects: List<Subject>,
    bells: List<BellTime>
) {
    val subject = subjects.firstOrNull {
        it.id == lesson?.subjectId
    }

    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(112.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                number?.toString() ?: "—",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(Modifier.weight(1f)) {
            Text(
                subject?.name ?: "Нет урока",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            lesson?.let {
                val bell = bellFor(it, bells)
                Text(
                    bell?.let {
                        "${it.start.format(mainTimeFormat)} – ${it.end.format(mainTimeFormat)}"
                    } ?: "Время не задано",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        if (lesson != null) {
            Text(
                lesson.classroom,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CurrentStatus(
    title: String,
    subtitle: String,
    number: Int,
    time: String,
    start: LocalTime,
    end: LocalTime,
    status: String
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    status,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "$number-й урок",
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        subtitle,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Text(
                    time,
                    modifier = Modifier.width(104.dp),
                    textAlign = TextAlign.End,
                    softWrap = false,
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                "${start.format(mainTimeFormat)} – ${end.format(mainTimeFormat)}",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

private fun countdown(
    now: LocalTime,
    target: LocalTime
): String {
    val seconds = Duration.between(now, target)
        .seconds
        .coerceAtLeast(0)

    return "%02d:%02d".format(seconds / 60, seconds % 60)
}

// Недельный список

@Composable
private fun ScheduleList(
    lessons: List<Lesson>,
    subjects: List<Subject>,
    bells: List<BellTime>,
    day: Int,
    temporary: Boolean,
    onEdit: () -> Unit,
    onEditTemporary: () -> Unit,
    onDeleteTemporary: () -> Unit
) {
        var confirmDelete by remember { mutableStateOf(false) }
        val monday = LocalDate.now().with(
            java.time.temporal.TemporalAdjusters.previousOrSame(
                DayOfWeek.MONDAY
            )
        )
        val date = monday.plusDays(day.toLong())

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "schedule-heading") {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Расписание", style = MaterialTheme.typography.titleLarge)
                            if (temporary) {
                                Text(
                                    "ВРЕМЕННОЕ",
                                    color = MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                date.format(DateTimeFormatter.ofPattern("d MMMM", Locale("ru"))),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onEditTemporary) { Text("Изменить") }
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                }
            }
            if (lessons.isEmpty()) {
                item(key = "empty-schedule") {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Пока нет уроков")
                        TextButton(onClick = onEdit) { Text("Добавить уроки") }
                    }
                }
            } else {
                itemsIndexed(lessons, key = { _, it -> it.id }) { index, lesson ->
                    val subject = subjects.firstOrNull {
                        it.id == lesson.subjectId
                    }
                    val bell = bellFor(lesson, bells)

                    ElevatedCard(
                        Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large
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
                                    Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    subject?.name ?: "Предмет",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    bell?.let {
                                        "${it.start.format(mainTimeFormat)} – ${it.end.format(mainTimeFormat)}"
                                    } ?: "Время не задано",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                lesson.classroom,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val nextLesson = lessons.getOrNull(index + 1)
                    val currentBell = bell
                    val nextBell = nextLesson?.let { bellFor(it, bells) }
                    if (currentBell != null && nextBell != null && nextBell.start > currentBell.end) {
                        BreakCard(start = currentBell.end, end = nextBell.start)
                    }
                }
            }
            if (temporary) {
                item(key = "delete-temporary-schedule") {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Удалить временное расписание")
                    }
                }
            }
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Удалить временное расписание?") },
                text = { Text("Для этого дня снова будет использоваться обычное расписание.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        onDeleteTemporary()
                    }) {
                        Text("Удалить")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) {
                        Text("Отмена")
                    }
                }
            )
        }
}
