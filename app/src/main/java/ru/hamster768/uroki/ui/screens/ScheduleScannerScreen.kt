package ru.hamster768.uroki.ui.screens

import android.app.Activity
import android.app.Activity.RESULT_OK
import android.content.IntentSender
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.util.OpenCVUtils
import ru.hamster768.uroki.data.*
import java.util.UUID
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.hamster768.uroki.ui.screens.table.RecognizedTable
import ru.hamster768.uroki.ui.screens.table.RecognizedCell
import ru.hamster768.uroki.ui.screens.table.TableStructureDetector
import ru.hamster768.uroki.ui.screens.table.TableTextBox

private data class ScannedLesson(
    val number: Int,
    val subjectId: String,
    val classroom: String,
    val start: LocalTime?,
    val end: LocalTime?,
    val confidence: Float = 1f,
    val cellText: String = "",
    val cropLeft: Int = 0,
    val cropTop: Int = 0,
    val cropRight: Int = 0,
    val cropBottom: Int = 0,
)

private data class ScannedBell(val number: Int, val start: LocalTime, val end: LocalTime)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScannerScreen(
    data: ScheduleData,
    onBack: () -> Unit,
    onImport: (List<Lesson>, List<BellTime>, Boolean, Int) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var day by remember { mutableIntStateOf(0) }
    var permanent by remember { mutableStateOf(false) }
    var className by remember {
        mutableStateOf(context.getSharedPreferences("scanner", 0).getString("class", "").orEmpty())
    }
    var status by remember { mutableStateOf("Выбери фотографию таблицы") }
    var scanned by remember { mutableStateOf<List<ScannedLesson>>(emptyList()) }
    var scannedBells by remember { mutableStateOf<List<ScannedBell>>(emptyList()) }
    var rawText by remember { mutableStateOf("") }
    var ocrDocument by remember { mutableStateOf<OcrDocument?>(null) }
    var detectedClasses by remember { mutableStateOf<List<String>>(emptyList()) }
    DisposableEffect(Unit) {
        onDispose { ocrDocument?.image?.takeIf { !it.isRecycled }?.recycle() }
    }

    fun scanPhoto(uri: Uri, alternate: Boolean = false) {
        status = if (alternate) "Повторно обрабатываю изображение с другими параметрами…" else "Обрабатываю изображение: ориентация, перспектива и контраст…"
        scanned = emptyList()
        scannedBells = emptyList()
        rawText = ""
        ocrDocument?.image?.takeIf { !it.isRecycled }?.recycle()
        ocrDocument = null
        detectedClasses = emptyList()
        coroutineScope.launch {
            runCatching { recognizeScheduleImage(context, uri, alternate) }
                .onSuccess { ocr ->
                    ocrDocument = ocr
                    rawText = ocr.text
                    detectedClasses = findClassHeaders(ocr.lines)
                    Log.d("ScheduleScanner", "Detected ${ocr.tables.size} table regions; dimensions=${ocr.tables.map { "${it.rowCount}x${it.columnCount}" }}")
                    Log.d("ScheduleScanner", "PaddleOCR text:\n${ocr.text}")
                    Log.d("ScheduleScanner", "Detected class headers=$detectedClasses; OCR lines=${ocr.lines}")
                    val selectedClass = className.takeIf { it in detectedClasses }
                        ?: detectedClasses.singleOrNull().orEmpty()
                    if (selectedClass.isNotBlank()) {
                        className = selectedClass
                        context.getSharedPreferences("scanner", 0).edit().putString("class", selectedClass).apply()
                        val parsed = parseSchedule(ocr, data.subjects, selectedClass, day)
                        status = "Проверяю отдельные ячейки…"
                        scanned = refineLowConfidenceCells(context, ocr, parsed.lessons, data.subjects)
                        scannedBells = parsed.bells
                        status = when {
                            !parsed.classColumnFound -> "Не удалось определить столбец $selectedClass."
                            scanned.isEmpty() && scannedBells.isNotEmpty() -> "Звонки распознаны, но предметы не сопоставились."
                            scanned.isEmpty() -> "Столбец $selectedClass найден, но уроки не извлечены."
                            else -> "Проверь найденные уроки"
                        }
                    } else {
                        className = ""
                        status = if (detectedClasses.isEmpty()) {
                            "Не распознал заголовки классов. Выбери фото всей таблицы."
                        } else {
                            "Нашёл классы в таблице. Выбери свой столбец."
                        }
                    }
                }
                .onFailure {
                    Log.e("ScheduleScanner", "PaddleOCR failed", it)
                    status = "Ошибка распознавания: ${it.message.orEmpty()}"
                }
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::scanPhoto) }
    val documentScanner = remember {
        GmsDocumentScanning.getClient(
            GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(1)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
        )
    }
    val documentScanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages?.firstOrNull()?.imageUri
            if (uri != null) scanPhoto(uri) else status = "Сканер документа не вернул изображение."
        } else if (result.resultCode != Activity.RESULT_CANCELED) {
            status = "Не удалось получить отсканированное изображение."
        }
    }

    fun launchDocumentScanner() {
        val activity = context as? Activity
        if (activity == null) {
            status = "Не удалось открыть сканер документа."
            return
        }
        status = "Открываю сканер документа…"
        documentScanner.getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                documentScanLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener { error -> status = "Сканер документа недоступен: ${error.message.orEmpty()}" }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Сканер таблицы · Бета") },
            navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } }
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Выбери фото всей таблицы. Сканер найдёт заголовки классов — затем выбери нужный столбец.")
            if (detectedClasses.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(detectedClasses) { detectedClass ->
                        FilterChip(
                            selected = className == detectedClass,
                            onClick = {
                                className = detectedClass
                                context.getSharedPreferences("scanner", 0).edit().putString("class", detectedClass).apply()
                                ocrDocument?.let { ocr ->
                                    coroutineScope.launch {
                                        status = "Проверяю отдельные ячейки…"
                                        val parsed = parseSchedule(ocr, data.subjects, detectedClass, day)
                                        scanned = refineLowConfidenceCells(context, ocr, parsed.lessons, data.subjects)
                                        scannedBells = parsed.bells
                                        status = if (scanned.isEmpty()) "Не удалось извлечь уроки из столбца $detectedClass." else "Проверь распознанные уроки перед импортом"
                                    }
                                }
                            },
                            label = { Text(detectedClass) }
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !permanent,
                    onClick = { permanent = false },
                    label = { Text("На день") }
                )
                FilterChip(
                    selected = permanent,
                    onClick = { permanent = true },
                    label = { Text("Постоянно") }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ").forEachIndexed { index, label ->
                    FilterChip(selected = day == index, onClick = { day = index }, label = { Text(label) })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::launchDocumentScanner, modifier = Modifier.weight(1f)) {
                    Text("Сканировать документ")
                }
                OutlinedButton(onClick = { launcher.launch("image/*") }, modifier = Modifier.weight(1f)) {
                    Text("Выбрать фото")
                }
            }
            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (scanned.isNotEmpty() || scannedBells.isNotEmpty()) {
                Text("Найдено уроков: ${scanned.size} · звонков: ${scannedBells.size}", style = MaterialTheme.typography.titleMedium)
                if (scanned.any { it.subjectId.isBlank() }) {
                    Text("Для строк с «Выбери предмет» укажи предмет перед импортом.", color = MaterialTheme.colorScheme.error)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    scanned.forEach { item ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                var subjectMenuExpanded by remember(item.number) { mutableStateOf(false) }
                                Column(Modifier.weight(1f)) {
                                    TextButton(onClick = { subjectMenuExpanded = true }) {
                                        Text("${item.number}. ${data.subjects.firstOrNull { it.id == item.subjectId }?.name ?: "Выбери предмет"}")
                                    }
                                    DropdownMenu(
                                        expanded = subjectMenuExpanded,
                                        onDismissRequest = { subjectMenuExpanded = false }
                                    ) {
                                        data.subjects.forEach { subject ->
                                            DropdownMenuItem(
                                                text = { Text(subject.name) },
                                                onClick = {
                                                    scanned = scanned.map { if (it.number == item.number) it.copy(subjectId = subject.id) else it }
                                                    subjectMenuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = item.classroom,
                                        onValueChange = { value -> scanned = scanned.map { if (it.number == item.number) it.copy(classroom = value) else it } },
                                        label = { Text("Кабинет") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (item.confidence < 0.60f) {
                                        Text("Низкая уверенность · проверь ячейку: ${item.cellText}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                val time = if (item.start != null && item.end != null) {
                                    "${item.start}–${item.end}"
                                } else "Урок ${item.number}"
                                Text(time)
                            }
                        }
                    }
                }
                Button(onClick = {
                    val imported = scanned.filter { it.subjectId.isNotBlank() }.map {
                        Lesson(UUID.randomUUID().toString(), it.subjectId, day, it.number, it.classroom)
                    }
                    val importedBells = scannedBells.map { bell ->
                        BellTime(day, bell.number, bell.start, bell.end)
                    }
                    onImport(imported, importedBells, permanent, day)
                }, enabled = scanned.any { it.subjectId.isNotBlank() } || scannedBells.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text("Импортировать этот день")
                }
            } else if (rawText.isNotBlank() && status.contains("нет распознанных предметов")) {
                Text("Текст распознан, но предметы не сопоставились. Добавь варианты названий в каталоге.", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun TableReviewDialog(
    tables: List<RecognizedTable>,
    editedCells: MutableMap<String, String>,
    editedLessonRooms: MutableMap<String, List<Pair<String, String>>>,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
) {
    var selected by remember { mutableStateOf<Pair<Int, RecognizedCell>?>(null) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.94f),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("Электронная таблица", style = MaterialTheme.typography.titleLarge)
                        Text("Щипок — масштаб, перетаскивание — обзор. Нажми ячейку, чтобы исправить.")
                    }
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    tables.forEachIndexed { tableIndex, table ->
                        ZoomableScheduleTable(
                            table = table,
                            tableIndex = tableIndex,
                            editedCells = editedCells,
                            editedLessonRooms = editedLessonRooms,
                            onCellClick = { index, cell -> selected = index to cell },
                        )
                    }
                }
                Button(onClick = onApply, modifier = Modifier.fillMaxWidth()) { Text("Применить исправления") }
            }
        }
    }

    selected?.let { (tableIndex, cell) ->
        val key = "$tableIndex:${cell.row}:${cell.column}"
        val isClassLessonCell = cell.column > 0 && cell.row > 0 && cell.columnSpan == 1
        var lessonRooms by remember(key) {
            mutableStateOf(editedLessonRooms[key] ?: listOf((editedCells[key] ?: cell.text) to ""))
        }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Исправить ячейку ${cell.row + 1}:${cell.column + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isClassLessonCell) {
                        lessonRooms.forEachIndexed { index, pair ->
                            OutlinedTextField(
                                value = pair.first,
                                onValueChange = { value -> lessonRooms = lessonRooms.mapIndexed { i, old -> if (i == index) value to old.second else old } },
                                label = { Text("Урок ${index + 1}") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 1,
                                maxLines = 3,
                            )
                            OutlinedTextField(
                                value = pair.second,
                                onValueChange = { value -> lessonRooms = lessonRooms.mapIndexed { i, old -> if (i == index) old.first to value else old } },
                                label = { Text("Кабинет ${index + 1}") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                        }
                        TextButton(onClick = { lessonRooms = lessonRooms + ("" to "") }) { Text("Добавить ещё урок") }
                        Text("OCR не распределяет текст сам. Проверь пары уроков и кабинетов.")
                    } else {
                        OutlinedTextField(
                            value = lessonRooms.firstOrNull()?.first.orEmpty(),
                            onValueChange = { value -> lessonRooms = listOf(value to "") },
                            label = { Text("Текст ячейки") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 1,
                            maxLines = 5,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val validPairs = lessonRooms.filter { it.first.isNotBlank() || it.second.isNotBlank() }
                    editedLessonRooms[key] = validPairs
                    editedCells[key] = if (isClassLessonCell) {
                        validPairs.joinToString("\n") { pair -> listOf(pair.first, pair.second).filter { it.isNotBlank() }.joinToString(" ") }
                    } else validPairs.firstOrNull()?.first.orEmpty()
                    selected = null
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ZoomableScheduleTable(
    table: RecognizedTable,
    tableIndex: Int,
    editedCells: Map<String, String>,
    editedLessonRooms: Map<String, List<Pair<String, String>>>,
    onCellClick: (Int, RecognizedCell) -> Unit,
) {
    var zoom by remember(tableIndex) { mutableFloatStateOf(1f) }
    var translation by remember(tableIndex) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val panZoom = rememberTransformableState { zoomChange, panChange, _ ->
        zoom = (zoom * zoomChange).coerceIn(0.75f, 2.5f)
        translation += panChange
    }
    Column(
        Modifier.fillMaxWidth().transformable(panZoom).graphicsLayer {
            scaleX = zoom
            scaleY = zoom
            translationX = translation.x
            translationY = translation.y
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            "Таблица ${tableIndex + 1} · ${table.rowCount - 1} строк · ${table.columnCount - 1} классов",
            style = MaterialTheme.typography.titleSmall,
        )
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Column {
                Row {
                    TableCellBox("Время", 140.dp, 44.dp, false) {}
                    for (column in 1 until table.columnCount) {
                        val header = table.cells.firstOrNull { it.row == 0 && it.column == column }
                        val className = editedCells["$tableIndex:0:$column"] ?: header?.text.orEmpty()
                        Column {
                            TableCellBox(className, 224.dp, 44.dp, header?.requiresReview == true) {
                                if (header != null) onCellClick(tableIndex, header)
                            }
                            Row {
                                TableCellBox("Урок", 112.dp, 30.dp, false) {}
                                TableCellBox("Кабинет", 112.dp, 30.dp, false) {}
                            }
                        }
                    }
                }
                for (row in 1 until table.rowCount) {
                    Row {
                        val timeCell = table.cells.firstOrNull { it.row == row && it.column == 0 }
                        TableCellBox(editedCells["$tableIndex:$row:0"] ?: timeCell?.text.orEmpty(), 140.dp, 66.dp, timeCell?.requiresReview == true) {
                            if (timeCell != null) onCellClick(tableIndex, timeCell)
                        }
                        var column = 1
                        while (column < table.columnCount) {
                            val cell = table.cells.firstOrNull { it.row == row && it.column == column }
                            if (cell != null && cell.columnSpan > 1) {
                                TableCellBox(
                                    editedCells["$tableIndex:$row:$column"] ?: cell.text,
                                    224.dp * cell.columnSpan,
                                    66.dp,
                                    cell.requiresReview,
                                ) { onCellClick(tableIndex, cell) }
                                column += cell.columnSpan
                            } else {
                                val key = "$tableIndex:$row:$column"
                                val pairs = editedLessonRooms[key].orEmpty()
                                val lessonText = pairs.map { it.first }.filter { it.isNotBlank() }.joinToString("\\n")
                                    .ifBlank { editedCells[key] ?: cell?.text.orEmpty() }
                                val roomText = pairs.map { it.second }.filter { it.isNotBlank() }.joinToString("\\n")
                                Row {
                                    TableCellBox(lessonText, 112.dp, 66.dp, cell?.requiresReview == true) {
                                        if (cell != null) onCellClick(tableIndex, cell)
                                    }
                                    TableCellBox(roomText, 112.dp, 66.dp, cell?.requiresReview == true) {
                                        if (cell != null) onCellClick(tableIndex, cell)
                                    }
                                }
                                column++
                            }
                        }
                    }
                }
            }
        }
        if (!table.hasVisibleGrid) {
            Text("Сетка восстановлена приблизительно — проверь пустые места и границы.", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun TableCellBox(
    text: String,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    warning: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.width(width).height(height).border(
            0.5.dp,
            if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
        ).clickable(onClick = onClick),
        color = if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface,
    ) {
        Box(Modifier.padding(4.dp), contentAlignment = Alignment.CenterStart) {
            Text(text, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

private data class OcrDocument(
    val text: String,
    val lines: List<OcrLine>,
    val words: List<OcrLine>,
    val image: android.graphics.Bitmap? = null,
    val tables: List<RecognizedTable> = emptyList(),
)

private data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val confidence: Float = 1f) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

private data class ScheduleParseResult(
    val classColumnFound: Boolean,
    val lessons: List<ScannedLesson>,
    val bells: List<ScannedBell> = emptyList(),
)

private fun decodeScaledImage(context: android.content.Context, uri: Uri): android.graphics.Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val boundsStream = context.contentResolver.openInputStream(uri)
        ?: error("Не удалось открыть изображение (URI: $uri)")
    boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
    check(bounds.outWidth > 0 && bounds.outHeight > 0) {
        "Не удалось определить формат изображения (URI: $uri)"
    }
    var sampleSize = 1
    while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > 2400 ||
        (bounds.outWidth.toLong() / sampleSize) * (bounds.outHeight.toLong() / sampleSize) > 6_000_000L) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize; inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: error("Изображение не удалось декодировать")
}

private suspend fun recognizeScheduleImage(
    context: android.content.Context,
    uri: Uri,
    alternate: Boolean = false,
): OcrDocument = withContext(Dispatchers.Default) {
    val source = withContext(Dispatchers.IO) {
        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            android.media.ExifInterface(stream).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
        } ?: android.media.ExifInterface.ORIENTATION_NORMAL
        val decoded = decodeScaledImage(context, uri)
        applyExifOrientation(decoded, orientation)
    }
    if (!OpenCVUtils.init(context)) {
        source.recycle()
        error("Не удалось инициализировать OpenCV")
    }
    val normalized = try {
        enhanceScheduleBitmap(source, alternate)
    } catch (error: Throwable) {
        source.recycle()
        throw error
    }
    val ocr = try {
        PaddleOCR.create(context, PaddleOCRConfig(detLimitSideLen = if (alternate) 1920 else 1600, detLimitType = "max", detMaxSideLimit = 4096, detThresh = if (alternate) 0.25f else 0.30f, detBoxThresh = if (alternate) 0.55f else 0.60f, recScoreThresh = 0.20f), EngineConfig(numThreads = 4), "models/det/inference.onnx", "models/rec/inference.onnx", "models/rec/inference.yml")
    } catch (error: Throwable) {
        normalized.recycle()
        source.recycle()
        throw error
    }
    var keepImageForReview = false
    try {
        val first = ocr.recognize(normalized)
        val retryEngine = PaddleOCR.create(context, PaddleOCRConfig(detLimitSideLen = if (alternate) 1600 else 1920, detLimitType = "max", detMaxSideLimit = 4096, detThresh = if (alternate) 0.30f else 0.22f, detBoxThresh = if (alternate) 0.60f else 0.48f, detUseDilation = !alternate, recScoreThresh = 0.15f), EngineConfig(numThreads = 4), "models/det/inference.onnx", "models/rec/inference.onnx", "models/rec/inference.yml")
        val second = try { retryEngine.recognize(normalized) } finally { retryEngine.release() }
        fun convert(items: List<com.paddle.ocr.model.OCRResult>) = items.mapNotNull { item ->
            val p = item.box.points
            OcrLine(item.text.trim(), p.minOf { it.x }.toInt(), p.minOf { it.y }.toInt(), p.maxOf { it.x }.toInt(), p.maxOf { it.y }.toInt(), item.confidence).takeIf { it.text.isNotBlank() }
        }
        val candidates = convert(first.results) + convert(second.results)
        val merged = candidates.sortedByDescending { it.confidence }.fold(mutableListOf<OcrLine>()) { kept, candidate ->
            if (kept.none { old -> kotlin.math.abs(old.centerX - candidate.centerX) < maxOf(old.right - old.left, candidate.right - candidate.left) * 0.45f && kotlin.math.abs(old.centerY - candidate.centerY) < maxOf(old.bottom - old.top, candidate.bottom - candidate.top) }) kept += candidate
            kept
        }.sortedWith(compareBy({ it.centerY }, { it.left }))
        val tables = TableStructureDetector.detect(
            normalized,
            merged.map { TableTextBox(it.text, it.left, it.top, it.right, it.bottom, it.confidence) }
        )
        keepImageForReview = true
        OcrDocument(merged.joinToString("\n") { it.text }, merged, merged, normalized, tables)
    } finally {
        ocr.release()
        if (!keepImageForReview) normalized.recycle()
        if (normalized !== source) source.recycle()
    }
}

private fun applyExifOrientation(bitmap: android.graphics.Bitmap, orientation: Int): android.graphics.Bitmap {
    val matrix = android.graphics.Matrix().apply {
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        }
    }
    if (matrix.isIdentity) return bitmap
    return android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}

private fun enhanceScheduleBitmap(source: android.graphics.Bitmap, alternate: Boolean = false): android.graphics.Bitmap {
    val scale = (1800f / maxOf(source.width, source.height)).coerceIn(1f, 1.35f)
    val enlarged = if (scale > 1f) android.graphics.Bitmap.createScaledBitmap(source, (source.width * scale).toInt(), (source.height * scale).toInt(), true) else source
    val input = org.opencv.core.Mat()
    val gray = org.opencv.core.Mat()
    val denoised = org.opencv.core.Mat()
    val enhanced = org.opencv.core.Mat()
    var rectified: org.opencv.core.Mat? = null
    return try {
        org.opencv.android.Utils.bitmapToMat(enlarged, input)
        rectified = rectifyTablePerspective(input)
        org.opencv.imgproc.Imgproc.cvtColor(rectified, gray, org.opencv.imgproc.Imgproc.COLOR_RGBA2GRAY)
        org.opencv.imgproc.Imgproc.bilateralFilter(gray, denoised, if (alternate) 5 else 7, if (alternate) 35.0 else 45.0, if (alternate) 35.0 else 45.0)
        org.opencv.imgproc.Imgproc.createCLAHE(if (alternate) 3.0 else 2.0, org.opencv.core.Size(8.0, 8.0)).apply(denoised, enhanced)
        android.graphics.Bitmap.createBitmap(enhanced.cols(), enhanced.rows(), android.graphics.Bitmap.Config.ARGB_8888).also { org.opencv.android.Utils.matToBitmap(enhanced, it) }
    } finally {
        input.release(); gray.release(); denoised.release(); enhanced.release()
        rectified?.takeIf { it !== input }?.release()
        if (enlarged !== source) enlarged.recycle()
    }
}

private fun rectifyTablePerspective(input: org.opencv.core.Mat): org.opencv.core.Mat {
    val gray = org.opencv.core.Mat()
    val binary = org.opencv.core.Mat()
    val hierarchy = org.opencv.core.Mat()
    val contours = mutableListOf<org.opencv.core.MatOfPoint>()
    return try {
        org.opencv.imgproc.Imgproc.cvtColor(input, gray, org.opencv.imgproc.Imgproc.COLOR_RGBA2GRAY)
        org.opencv.imgproc.Imgproc.GaussianBlur(gray, gray, org.opencv.core.Size(5.0, 5.0), 0.0)
        org.opencv.imgproc.Imgproc.adaptiveThreshold(
            gray, binary, 255.0, org.opencv.imgproc.Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
            org.opencv.imgproc.Imgproc.THRESH_BINARY_INV, 31, 10.0
        )
        org.opencv.imgproc.Imgproc.findContours(
            binary, contours, hierarchy, org.opencv.imgproc.Imgproc.RETR_LIST,
            org.opencv.imgproc.Imgproc.CHAIN_APPROX_SIMPLE
        )
        val imageArea = input.cols().toDouble() * input.rows()
        val quadrilateral = contours.asSequence().mapNotNull { contour ->
            val area = org.opencv.imgproc.Imgproc.contourArea(contour)
            // Rectify only a page-sized contour. A large individual table must not crop away a second table.
            if (area < imageArea * 0.70 || area > imageArea * 0.99) return@mapNotNull null
            val curve = org.opencv.core.MatOfPoint2f(*contour.toArray())
            try {
                val approx = org.opencv.core.MatOfPoint2f()
                org.opencv.imgproc.Imgproc.approxPolyDP(
                    curve, approx, org.opencv.imgproc.Imgproc.arcLength(curve, true) * 0.02, true
                )
                try {
                    if (approx.total() == 4L) area to approx.toArray() else null
                } finally {
                    approx.release()
                }
            } finally {
                curve.release()
            }
        }.maxByOrNull { it.first }?.second ?: return input

        val topLeft = quadrilateral.minBy { it.x + it.y }
        val bottomRight = quadrilateral.maxBy { it.x + it.y }
        val topRight = quadrilateral.maxBy { it.x - it.y }
        val bottomLeft = quadrilateral.minBy { it.x - it.y }
        val width = maxOf(
            kotlin.math.hypot(topRight.x - topLeft.x, topRight.y - topLeft.y),
            kotlin.math.hypot(bottomRight.x - bottomLeft.x, bottomRight.y - bottomLeft.y),
        ).toInt().coerceIn(1, input.cols())
        val height = maxOf(
            kotlin.math.hypot(bottomLeft.x - topLeft.x, bottomLeft.y - topLeft.y),
            kotlin.math.hypot(bottomRight.x - topRight.x, bottomRight.y - topRight.y),
        ).toInt().coerceIn(1, input.rows())
        if (width < input.cols() * 0.35 || height < input.rows() * 0.35) return input

        val sourcePoints = org.opencv.core.MatOfPoint2f(topLeft, topRight, bottomRight, bottomLeft)
        val targetPoints = org.opencv.core.MatOfPoint2f(
            org.opencv.core.Point(0.0, 0.0),
            org.opencv.core.Point(width.toDouble(), 0.0),
            org.opencv.core.Point(width.toDouble(), height.toDouble()),
            org.opencv.core.Point(0.0, height.toDouble()),
        )
        val transform = org.opencv.imgproc.Imgproc.getPerspectiveTransform(sourcePoints, targetPoints)
        val output = org.opencv.core.Mat()
        try {
            org.opencv.imgproc.Imgproc.warpPerspective(
                input, output, transform, org.opencv.core.Size(width.toDouble(), height.toDouble()),
                org.opencv.imgproc.Imgproc.INTER_CUBIC
            )
        } finally {
            sourcePoints.release()
            targetPoints.release()
            transform.release()
        }
        output
    } catch (_: Exception) {
        input
    } finally {
        gray.release()
        binary.release()
        hierarchy.release()
        contours.forEach { it.release() }
    }
}

private fun detectGridLines(bitmap: android.graphics.Bitmap): Pair<List<Int>, List<Int>> {
    val rgba = org.opencv.core.Mat()
    val gray = org.opencv.core.Mat()
    val binary = org.opencv.core.Mat()
    val horizontal = org.opencv.core.Mat()
    val vertical = org.opencv.core.Mat()
    return try {
        org.opencv.android.Utils.bitmapToMat(bitmap, rgba)
        org.opencv.imgproc.Imgproc.cvtColor(rgba, gray, org.opencv.imgproc.Imgproc.COLOR_RGBA2GRAY)
        org.opencv.imgproc.Imgproc.adaptiveThreshold(
            gray, binary, 255.0, org.opencv.imgproc.Imgproc.ADAPTIVE_THRESH_MEAN_C,
            org.opencv.imgproc.Imgproc.THRESH_BINARY_INV, 31, 9.0
        )
        val horizontalKernel = org.opencv.imgproc.Imgproc.getStructuringElement(
            org.opencv.imgproc.Imgproc.MORPH_RECT,
            org.opencv.core.Size((bitmap.width / 28).coerceAtLeast(18).toDouble(), 1.0)
        )
        val verticalKernel = org.opencv.imgproc.Imgproc.getStructuringElement(
            org.opencv.imgproc.Imgproc.MORPH_RECT,
            org.opencv.core.Size(1.0, (bitmap.height / 28).coerceAtLeast(18).toDouble())
        )
        try {
            org.opencv.imgproc.Imgproc.morphologyEx(binary, horizontal, org.opencv.imgproc.Imgproc.MORPH_OPEN, horizontalKernel)
            org.opencv.imgproc.Imgproc.morphologyEx(binary, vertical, org.opencv.imgproc.Imgproc.MORPH_OPEN, verticalKernel)
        } finally {
            horizontalKernel.release()
            verticalKernel.release()
        }
        fun coordinates(lines: org.opencv.core.Mat, horizontalLines: Boolean): List<Int> {
            val contours = mutableListOf<org.opencv.core.MatOfPoint>()
            val hierarchy = org.opencv.core.Mat()
            return try {
                org.opencv.imgproc.Imgproc.findContours(lines, contours, hierarchy, org.opencv.imgproc.Imgproc.RETR_EXTERNAL, org.opencv.imgproc.Imgproc.CHAIN_APPROX_SIMPLE)
                val centers = contours.mapNotNull { contour ->
                    val rect = org.opencv.imgproc.Imgproc.boundingRect(contour)
                    if (horizontalLines && rect.width >= bitmap.width / 28) rect.y + rect.height / 2
                    else if (!horizontalLines && rect.height >= bitmap.height / 28) rect.x + rect.width / 2
                    else null
                }.sorted()
                centers.fold(mutableListOf<Int>()) { unique, value ->
                    if (unique.isEmpty() || value - unique.last() > 8) unique += value
                    unique
                }
            } finally {
                contours.forEach { it.release() }
                hierarchy.release()
            }
        }
        coordinates(vertical, false) to coordinates(horizontal, true)
    } finally {
        rgba.release()
        gray.release()
        binary.release()
        horizontal.release()
        vertical.release()
    }
}

private fun findClassHeaders(lines: List<OcrLine>): List<String> =
    lines.mapNotNull { line -> normalizeClassHeader(line.text)?.let { it to line } }
        .sortedWith(compareBy({ it.second.centerY }, { it.second.centerX }))
        .map { it.first }
        .distinct()

private fun normalizeClassHeader(value: String): String? {
    val normalized = normalizeCell(value)
    val corrected = when {
        // In a compact heading, "11" can be read as Cyrillic П.
        Regex("^П[А-ЯЁ]$").matches(normalized) -> "11${normalized.drop(1)}"
        // A printed Б is often recognized as 5 by OCR.
        Regex("^[0-9]5$").matches(normalized) -> "${normalized.first()}Б"
        // PP-OCR can confuse a printed 9 with Cyrillic Э.
        Regex("^Э[А-ЯЁ]$").matches(normalized) -> "9${normalized.drop(1)}"
        else -> normalized
    }
    return corrected.takeIf { Regex("^[0-9]{1,2}[А-ЯЁ]$").matches(it) }
}

private fun parseSchedule(ocr: OcrDocument, subjects: List<Subject>, className: String, day: Int): ScheduleParseResult {
    val wantedClass = normalizeClassHeader(className) ?: normalizeCell(className)
    val lineUnits = ocr.lines
    val wordUnits = ocr.words
    // Keep both line-level and word-level OCR boxes. Word boxes can omit short
    // subjects when OCR splits a cell into several detections; line boxes preserve
    // the complete cell text and are useful as a fallback for those cases.
    val cellUnits = (wordUnits + lineUnits).distinctBy {
        "${normalizeCell(it.text)}:${it.left}:${it.top}:${it.right}:${it.bottom}"
    }
    val headerUnits = (wordUnits + lineUnits).groupBy { normalizeCell(it.text) }
        .values.mapNotNull { units -> units.minByOrNull { it.right - it.left } }
    // Prefer complete recognized text lines before falling back to individual regions.
    val classHeader = lineUnits.firstOrNull { normalizeClassHeader(it.text) == wantedClass }
        ?: headerUnits.firstOrNull { normalizeClassHeader(it.text) == wantedClass }
        ?: run {
            Log.w("ScheduleScanner", "Class header '$className' not found. OCR lines=${lineUnits.map { it.text }}; words=${wordUnits.map { it.text }}")
            return ScheduleParseResult(false, emptyList())
        }
    Log.d("ScheduleScanner", "Matched class header '${classHeader.text}' at x=${classHeader.left}..${classHeader.right}, y=${classHeader.top}..${classHeader.bottom}; lines=${lineUnits.map { it.text }}")

    val sameHeaderRow = headerUnits.filter {
        normalizeClassHeader(it.text) != null &&
            kotlin.math.abs(it.centerY - classHeader.centerY) <= maxOf(classHeader.bottom - classHeader.top, 12)
    }.sortedBy { it.centerX }
    // A line-level header and its word-level counterpart often have slightly
    // different bounds. Match by normalized label and nearest horizontal center,
    // otherwise the old exact-coordinate lookup returned -1 and expanded the
    // selected class into neighboring columns.
    val headerIndex = sameHeaderRow.indices
        .filter { normalizeClassHeader(sameHeaderRow[it].text) == wantedClass }
        .minByOrNull { kotlin.math.abs(sameHeaderRow[it].centerX - classHeader.centerX) }
        ?: -1
    val gridLines = ocr.image?.let(::detectGridLines) ?: (emptyList<Int>() to emptyList())
    val detectedVerticals = gridLines.first
    val detectedHorizontals = gridLines.second
    val leftBoundary = if (headerIndex > 0) {
        (sameHeaderRow[headerIndex - 1].centerX + classHeader.centerX) / 2f
    } else detectedVerticals.firstOrNull()?.toFloat()
        ?: (classHeader.left - (classHeader.right - classHeader.left) * 1.5f)
    val rightBoundary = if (headerIndex >= 0 && headerIndex < sameHeaderRow.lastIndex) {
        (classHeader.centerX + sameHeaderRow[headerIndex + 1].centerX) / 2f
    } else detectedVerticals.lastOrNull()?.toFloat()
        ?: (classHeader.right + (classHeader.right - classHeader.left) * 1.5f)
    // A class header can cover two physical subcolumns (subject and room). Snap
    // to the outer grid lines around the full header slot, not the nearest lines
    // to the header center, which may be the divider between those subcolumns.
    val slotWidth = (rightBoundary - leftBoundary).coerceAtLeast(1f)
    val columnLeft = detectedVerticals
        .filter { it < classHeader.centerX && kotlin.math.abs(it - leftBoundary) <= slotWidth * 0.45f }
        .minByOrNull { kotlin.math.abs(it - leftBoundary) }?.toFloat() ?: leftBoundary
    val columnRight = detectedVerticals
        .filter { it > classHeader.centerX && kotlin.math.abs(it - rightBoundary) <= slotWidth * 0.45f }
        .minByOrNull { kotlin.math.abs(it - rightBoundary) }?.toFloat() ?: rightBoundary

    val headerTolerance = maxOf((classHeader.bottom - classHeader.top).toFloat(), 12f)
    val nextHeaderRowTop = headerUnits
        .filter { normalizeClassHeader(it.text) != null && it.centerY > classHeader.centerY + headerTolerance }
        .minOfOrNull { it.top.toFloat() } ?: Float.POSITIVE_INFINITY

    // Schedule tables for different shifts are often stacked vertically. Keep this
    // class column inside the section below its header and above the next class row.
    val timePattern = Regex("[0-9]{1,2}\\s*[.:]\\s*[0-9]{2}\\s*[-–—]\\s*[0-9]{1,2}\\s*[.:]\\s*[0-9]{2}")
    val timeRows = lineUnits.filter {
        it.centerX < classHeader.centerX &&
            it.centerY > classHeader.centerY &&
            it.centerY < nextHeaderRowTop &&
            timePattern.containsMatchIn(it.text)
    }
        .sortedBy { it.centerY }
        .fold(mutableListOf<OcrLine>()) { rows, line ->
            if (rows.none { kotlin.math.abs(it.centerY - line.centerY) < 8f }) rows += line
            rows
        }
    Log.d("ScheduleScanner", "Selected table section y=${classHeader.centerY}..$nextHeaderRowTop; time rows=${timeRows.map { "${it.text}@${it.centerY}" }}")
    if (timeRows.isEmpty()) {
        Log.w("ScheduleScanner", "Class column found but no time rows left of it. headerX=${classHeader.centerX}; OCR lines=${lineUnits.map { it.text }}")
        return ScheduleParseResult(true, emptyList())
    }

    fun lessonNumber(rowIndex: Int, row: OcrLine): Int {
        val explicit = Regex("""^\s*([0-9]{1,2})\s+(?=[0-9]{1,2}\s*[.:]\s*[0-9]{2}\s*[-–—])""")
            .find(row.text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return explicit ?: rowIndex + 1
    }
    val parsedBells = timeRows.mapIndexedNotNull { index, row ->
        parseLessonTime(row.text)?.let { (start, end) -> ScannedBell(lessonNumber(index, row), start, end) }
    }
    val aliases = subjects.flatMap { subject ->
        (listOf(subject.name) + subject.scanAliases + builtInScanAliases(subject.name))
            .map { it.trim() to subject }
            .filter { it.first.isNotBlank() }
    }.sortedByDescending { it.first.length }
    val repeatedAliasCounts = mutableMapOf<String, Int>()
    val result = mutableListOf<ScannedLesson>()
    val rowGaps = timeRows.zipWithNext { first, second -> second.centerY - first.centerY }
        .filter { it > 0f }
        .sorted()
    // Large blank breaks in a photographed table must not stretch the row above
    // or below the break across the empty area.
    val typicalRowSpacing = rowGaps.firstOrNull()?.coerceAtLeast(24f) ?: 48f

    timeRows.forEachIndexed { rowIndex, timeRow ->
        val halfRow = typicalRowSpacing / 2f
        val inferredTop = maxOf(timeRow.centerY - halfRow, timeRow.top.toFloat() - 4f)
        val inferredBottom = minOf(timeRow.centerY + halfRow, timeRow.bottom.toFloat() + typicalRowSpacing * 0.35f)
        val maxGridDistance = typicalRowSpacing * 1.15f
        val top = detectedHorizontals.lastOrNull {
            it < timeRow.centerY && timeRow.centerY - it <= maxGridDistance
        }?.toFloat() ?: inferredTop
        val bottom = detectedHorizontals.firstOrNull {
            it > timeRow.centerY && it - timeRow.centerY <= maxGridDistance
        }?.toFloat() ?: inferredBottom
        val columnWidth = columnRight - columnLeft
        val cellText = cellUnits.asSequence()
            .filter { unit ->
                val centerInsideColumn = unit.centerX > columnLeft && unit.centerX < columnRight
                // OCR often returns one box spanning several class columns for a merged lesson.
                val mergedCellOverlapsColumn = unit.right - unit.left >= columnWidth * 1.35f &&
                    unit.right > columnLeft && unit.left < columnRight
                (centerInsideColumn || mergedCellOverlapsColumn) && unit.centerY >= top && unit.centerY < bottom
            }
            .sortedBy { it.top }
            .joinToString("\n") { it.text }
            .trim()
        val normalizedCellText = normalizeCell(cellText)
        val candidates = aliases.filter { isLikelyAliasMatch(normalizedCellText, normalizeCell(it.first)) }
        Log.d("ScheduleScanner", "Row ${lessonNumber(rowIndex, timeRow)}: y=$top..$bottom x=$columnLeft..$columnRight cell='$cellText', matches=${candidates.map { it.first }}")
        if (cellText.isBlank()) return@forEachIndexed
        if (candidates.isEmpty()) {
            val mergedTextBox = cellUnits.firstOrNull { unit ->
                unit.centerY >= top && unit.centerY < bottom &&
                    unit.right - unit.left >= columnWidth * 1.35f &&
                    unit.right > columnLeft && unit.left < columnRight
            }
            val (startTime, endTime) = parseLessonTime(timeRow.text) ?: (null to null)
            result += ScannedLesson(
                number = lessonNumber(rowIndex, timeRow),
                subjectId = "",
                classroom = "",
                start = startTime,
                end = endTime,
                confidence = 0f,
                cellText = cellText,
                cropLeft = (mergedTextBox?.left ?: columnLeft.toInt()).coerceAtLeast(0),
                cropTop = top.toInt().coerceAtLeast(0),
                cropRight = (mergedTextBox?.right ?: columnRight.toInt()).coerceAtMost(ocr.image?.width ?: Int.MAX_VALUE),
                cropBottom = bottom.toInt().coerceAtMost(ocr.image?.height ?: Int.MAX_VALUE),
            )
            return@forEachIndexed
        }
        val prioritized = candidates.filter { (_, subject) ->
            subject.scanPriorityEnabled && day in subject.scanPriorityDays
        }.distinctBy { it.second.id }.sortedBy { it.second.scanPriority }
        val match = if (prioritized.isEmpty()) candidates.first() else {
            val duplicatedAlias = candidates.groupBy { normalizeCell(it.first) }
                .entries.maxByOrNull { it.value.map { candidate -> candidate.second.id }.distinct().size }
            val priorityKey = duplicatedAlias?.key ?: normalizeCell(candidates.first().first)
            val occurrence = repeatedAliasCounts.getOrDefault(priorityKey, 0)
            repeatedAliasCounts[priorityKey] = occurrence + 1
            prioritized.getOrElse(occurrence) { prioritized.last() }
        }

        val configuredRoom = match.second.defaultClassroom.trim()
        val roomOrPlace = extractRoomOrPlace(cellText, match.first, configuredRoom)
        val (startTime, endTime) = parseLessonTime(timeRow.text) ?: (null to null)
        val cellUnitsInRow = cellUnits.filter { unit ->
            unit.centerY >= top && unit.centerY < bottom &&
                (unit.centerX in columnLeft..columnRight ||
                    (unit.right - unit.left >= columnWidth * 1.35f && unit.right > columnLeft && unit.left < columnRight))
        }
        val cellConfidence = cellUnitsInRow.map { it.confidence }.average().toFloat().takeIf { it.isFinite() } ?: 0f
        val mergedTextBox = cellUnitsInRow.filter { it.right - it.left >= columnWidth * 1.35f }
            .maxByOrNull { it.right - it.left }
        result += ScannedLesson(
            number = lessonNumber(rowIndex, timeRow),
            subjectId = match.second.id,
            classroom = roomOrPlace,
            start = startTime,
            end = endTime,
            confidence = cellConfidence,
            cellText = cellText,
            cropLeft = (mergedTextBox?.left ?: columnLeft.toInt()).coerceAtLeast(0),
            cropTop = top.toInt().coerceAtLeast(0),
            cropRight = (mergedTextBox?.right ?: columnRight.toInt()).coerceAtMost(ocr.image?.width ?: Int.MAX_VALUE),
            cropBottom = bottom.toInt().coerceAtMost(ocr.image?.height ?: Int.MAX_VALUE),
        )
    }

    return ScheduleParseResult(true, result.distinctBy { it.number }, parsedBells)
}

private suspend fun refineLowConfidenceCells(
    context: android.content.Context,
    document: OcrDocument,
    lessons: List<ScannedLesson>,
    subjects: List<Subject>,
): List<ScannedLesson> = withContext(Dispatchers.Default) {
    val image = document.image ?: return@withContext lessons
    val targets = lessons.filter {
        it.cropRight > it.cropLeft && it.cropBottom > it.cropTop
    }
    if (targets.isEmpty()) return@withContext lessons

    val primary = PaddleOCR.create(
        context,
        PaddleOCRConfig(detLimitSideLen = 640, detLimitType = "max", detMaxSideLimit = 1600, recScoreThresh = 0.1f),
        EngineConfig(numThreads = 2),
        "models/det/inference.onnx",
        "models/rec/inference.onnx",
        "models/rec/inference.yml",
    )
    try {
        val updates = targets.associate { lesson ->
            val left = lesson.cropLeft.coerceIn(0, image.width - 1)
            val top = lesson.cropTop.coerceIn(0, image.height - 1)
            val right = lesson.cropRight.coerceIn(left + 1, image.width)
            val bottom = lesson.cropBottom.coerceIn(top + 1, image.height)
            fun makeCrop(): android.graphics.Bitmap {
                val crop = android.graphics.Bitmap.createBitmap(image, left, top, right - left, bottom - top)
                return android.graphics.Bitmap.createScaledBitmap(crop, crop.width * 3, crop.height * 3, true).also {
                    if (it !== crop) crop.recycle()
                }
            }
            val firstBitmap = makeCrop()
            val first = try { primary.recognize(firstBitmap).results.maxByOrNull { it.confidence } }
                finally { firstBitmap.recycle() }
            val best = if (first == null || first.confidence < 0.62f) {
                val retry = PaddleOCR.create(
                    context,
                    PaddleOCRConfig(detLimitSideLen = 800, detLimitType = "max", detMaxSideLimit = 1800, detThresh = 0.22f, detBoxThresh = 0.45f, detUseDilation = true, recScoreThresh = 0.05f),
                    EngineConfig(numThreads = 2),
                    "models/det/inference.onnx",
                    "models/rec/inference.onnx",
                    "models/rec/inference.yml",
                )
                try {
                    val retryBitmap = makeCrop()
                    val second = try { retry.recognize(retryBitmap).results.maxByOrNull { it.confidence } }
                        finally { retryBitmap.recycle() }
                    if (second != null && (first == null || second.confidence > first.confidence)) second else first
                } finally { retry.release() }
            } else first

            val text = best?.text?.trim().orEmpty()
            val normalized = normalizeCell(text)
            val selected = subjects.flatMap { subject ->
                (listOf(subject.name) + subject.scanAliases + builtInScanAliases(subject.name))
                    .filter { it.isNotBlank() }
                    .map { alias -> Triple(alias, subject, normalizeCell(alias)) }
            }.filter { (_, _, alias) -> isLikelyAliasMatch(normalized, alias) }
                .maxByOrNull { it.first.length }?.second
            lesson.number to lesson.copy(
                subjectId = selected?.id ?: lesson.subjectId,
                classroom = selected?.let { extractRoomOrPlace(text, it.name, it.defaultClassroom) } ?: lesson.classroom,
                confidence = if (selected != null) best?.confidence ?: lesson.confidence
                    else minOf(best?.confidence ?: lesson.confidence, lesson.confidence),
                cellText = text.ifBlank { lesson.cellText },
            )
        }
        lessons.map { updates[it.number] ?: it }
    } finally {
        primary.release()
    }
}

private fun parseLessonTime(text: String): Pair<LocalTime, LocalTime>? {
    val match = Regex(
        """([0-9]{1,2})\s*[:.]\s*([0-9]{2})\s*[-–—]\s*([0-9]{1,2})\s*[:.]\s*([0-9]{2})"""
    ).find(text) ?: return null
    return runCatching {
        LocalTime.of(match.groupValues[1].toInt(), match.groupValues[2].toInt()) to
            LocalTime.of(match.groupValues[3].toInt(), match.groupValues[4].toInt())
    }.getOrNull()
}

private fun extractRoomOrPlace(cellText: String, matchedAlias: String, defaultClassroom: String): String {
    val roomPair = Regex("""(?<![0-9])[0-9]{2,3}(?:\s*[/／∕\\]\s*|\s+)[0-9]{2,3}(?![0-9])""")
        .find(cellText)?.value
        ?.replace(Regex("\\s+"), "")
        ?.replace('／', '/')
        ?.replace('∕', '/')
    if (!roomPair.isNullOrBlank()) return roomPair

    val numericRoom = Regex("""(?<![0-9])[0-9]{2,3}(?![0-9])""")
        .find(cellText)?.value
    if (!numericRoom.isNullOrBlank()) return numericRoom

    val parentheticalPlace = Regex("""[(][^()]*[А-Яа-яA-Za-z][^()]{0,49}[)]""")
        .find(cellText)?.value?.removePrefix("(")?.removeSuffix(")")?.trim()
    if (!parentheticalPlace.isNullOrBlank()) return parentheticalPlace

    val remainder = cellText.replaceFirst(
        Regex(Regex.escape(matchedAlias), RegexOption.IGNORE_CASE),
        " "
    ).trim(' ', '-', '–', '—', '.', ',', ';', ':', '(', ')')
    val placeWords = listOf("зал", "аудитор", "лаборатор", "спорт", "площад", "бассейн", "мастерская", "кабинет")
    if (remainder.isNotBlank() && placeWords.any { remainder.contains(it, ignoreCase = true) }) {
        return remainder
    }
    return defaultClassroom
}

private fun isLikelyAliasMatch(cell: String, alias: String): Boolean =
    alias.isNotBlank() && cell.contains(alias)

private fun levenshteinDistance(first: String, second: String, cutoff: Int): Int {
    if (kotlin.math.abs(first.length - second.length) > cutoff) return cutoff + 1
    var previous = IntArray(second.length + 1) { it }
    for (i in first.indices) {
        val current = IntArray(second.length + 1)
        current[0] = i + 1
        var rowMinimum = current[0]
        for (j in second.indices) {
            current[j + 1] = minOf(
                current[j] + 1,
                previous[j + 1] + 1,
                previous[j] + if (first[i] == second[j]) 0 else 1
            )
            rowMinimum = minOf(rowMinimum, current[j + 1])
        }
        if (rowMinimum > cutoff) return cutoff + 1
        previous = current
    }
    return previous[second.length]
}

private fun normalizeCell(value: String): String {
    val tokens = value.trim().uppercase()
        .replace('Ё', 'Е')
        .replace('A', 'А')
        .replace('B', 'Б')
        .replace('C', 'С')
        .replace('D', 'Д')
        .replace('E', 'Е')
        .replace('F', 'Ф')
        .replace('G', 'Г')
        .replace('H', 'Н')
        .replace('I', 'И')
        .replace('J', 'Л')
        .replace('K', 'К')
        .replace('L', 'Л')
        .replace('M', 'М')
        .replace('N', 'П')
        .replace('O', 'О')
        .replace('P', 'Р')
        .replace('Q', 'О')
        .replace('R', 'Р')
        .replace('S', 'С')
        .replace('T', 'Т')
        .replace('U', 'И')
        .replace('V', 'У')
        .replace('W', 'Ш')
        .replace('X', 'Х')
        .replace('Y', 'У')
        .replace('Z', 'З')
        .replace('3', 'З')
        .replace("ФИЗП", "ФИЗРА")
        .split(Regex("[^А-ЯЁ0-9]+"))
        .filter { it.isNotBlank() }
        .toMutableList()

    // Joined cells are frequently returned as the same lesson text once per covered class column.
    var changed: Boolean
    do {
        changed = false
        for (phraseLength in 1..tokens.size / 2) {
            var index = 0
            while (index + phraseLength * 2 <= tokens.size) {
                val first = tokens.subList(index, index + phraseLength)
                val second = tokens.subList(index + phraseLength, index + phraseLength * 2)
                if (first == second) {
                    repeat(phraseLength) { tokens.removeAt(index + phraseLength) }
                    changed = true
                } else {
                    index++
                }
            }
        }
    } while (changed)
    return tokens.joinToString("")
}
