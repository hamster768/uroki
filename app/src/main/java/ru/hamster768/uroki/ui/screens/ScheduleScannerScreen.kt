package ru.hamster768.uroki.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    var showCamera by remember { mutableStateOf(false) }
    var cameraGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(Unit) {
        onDispose { ocrDocument?.image?.takeIf { !it.isRecycled }?.recycle() }
    }

    fun scanPhoto(uri: Uri) {
        status = "PaddleOCR сканирует таблицу…"
        scanned = emptyList()
        scannedBells = emptyList()
        rawText = ""
        ocrDocument?.image?.takeIf { !it.isRecycled }?.recycle()
        ocrDocument = null
        detectedClasses = emptyList()
        coroutineScope.launch {
            runCatching { recognizeScheduleImage(context, uri) }
                .onSuccess { ocr ->
                    ocrDocument = ocr
                    rawText = ocr.text
                    detectedClasses = findClassHeaders(ocr.lines)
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
                Button(onClick = { launcher.launch("image/*") }, modifier = Modifier.weight(1f)) { Text("Выбрать фото") }
                Button(onClick = { showCamera = !showCamera }, modifier = Modifier.weight(1f)) { Text(if (showCamera) "Скрыть камеру" else "Снять фото") }
            }
            if (showCamera) {
                if (!cameraGranted) {
                    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        cameraGranted = granted
                        if (!granted) status = "Разреши доступ к камере, чтобы снять таблицу."
                    }
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Разрешить камеру") }
                } else {
                    CameraPreview(
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        lifecycleOwner = lifecycleOwner,
                        onCaptureReady = { imageCapture = it },
                    )
                    Button(
                        onClick = {
                            val capture = imageCapture ?: return@Button
                            val photo = java.io.File(context.cacheDir, "schedule-${System.currentTimeMillis()}.jpg")
                            val options = ImageCapture.OutputFileOptions.Builder(photo).build()
                            capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                    showCamera = false
                                    scanPhoto(Uri.fromFile(photo))
                                }
                                override fun onError(error: ImageCaptureException) {
                                    status = "Не удалось снять фото: ${error.message.orEmpty()}"
                                }
                            })
                        },
                        enabled = imageCapture != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сфотографировать таблицу") }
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
private fun CameraPreview(
    modifier: Modifier,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCaptureReady: (ImageCapture) -> Unit,
) {
    val context = LocalContext.current
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(lifecycleOwner) {
        onDispose { boundProvider?.unbindAll() }
    }
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            val previewView = PreviewView(viewContext).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val providerFuture = ProcessCameraProvider.getInstance(viewContext)
            providerFuture.addListener({
                val provider = providerFuture.get()
                boundProvider = provider
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                try {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                    onCaptureReady(capture)
                } catch (error: Exception) {
                    Log.e("ScheduleScanner", "Camera binding failed", error)
                }
            }, ContextCompat.getMainExecutor(context))
            previewView
        },
    )
}

private data class OcrDocument(
    val text: String,
    val lines: List<OcrLine>,
    val words: List<OcrLine>,
    val image: android.graphics.Bitmap? = null,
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

private suspend fun recognizeScheduleImage(context: android.content.Context, uri: Uri): OcrDocument = withContext(Dispatchers.Default) {
    val source = withContext(Dispatchers.IO) {
        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            android.media.ExifInterface(stream).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
        } ?: android.media.ExifInterface.ORIENTATION_NORMAL
        val decoded = context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
            ?: error("Не удалось прочитать изображение")
        applyExifOrientation(decoded, orientation)
    }
    check(OpenCVUtils.init(context)) { "Не удалось инициализировать OpenCV" }
    val normalized = enhanceScheduleBitmap(source)
    val ocr = try {
        PaddleOCR.create(context, PaddleOCRConfig(detLimitSideLen = 1600, detLimitType = "max", detMaxSideLimit = 4096, recScoreThresh = 0.25f), EngineConfig(numThreads = 4), "models/det/inference.onnx", "models/rec/inference.onnx", "models/rec/inference.yml")
    } catch (error: Throwable) {
        normalized.recycle()
        source.recycle()
        throw error
    }
    var keepImageForReview = false
    try {
        val first = ocr.recognize(normalized)
        val retryEngine = PaddleOCR.create(context, PaddleOCRConfig(detLimitSideLen = 1920, detLimitType = "max", detMaxSideLimit = 4096, detThresh = 0.22f, detBoxThresh = 0.48f, detUseDilation = true, recScoreThresh = 0.15f), EngineConfig(numThreads = 4), "models/det/inference.onnx", "models/rec/inference.onnx", "models/rec/inference.yml")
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
        keepImageForReview = true
        OcrDocument(merged.joinToString("\n") { it.text }, merged, merged, normalized)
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

private fun enhanceScheduleBitmap(source: android.graphics.Bitmap): android.graphics.Bitmap {
    val scale = (1800f / maxOf(source.width, source.height)).coerceIn(1f, 2f)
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
        org.opencv.imgproc.Imgproc.bilateralFilter(gray, denoised, 7, 45.0, 45.0)
        org.opencv.imgproc.Imgproc.createCLAHE(2.0, org.opencv.core.Size(8.0, 8.0)).apply(denoised, enhanced)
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
            if (area < imageArea * 0.18 || area > imageArea * 0.97) return@mapNotNull null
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
    val cellUnits = wordUnits.ifEmpty { lineUnits }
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
    val headerIndex = sameHeaderRow.indexOfFirst { it.centerX == classHeader.centerX }
    val gridLines = ocr.image?.let(::detectGridLines) ?: (emptyList<Int>() to emptyList())
    val detectedVerticals = gridLines.first
    val detectedHorizontals = gridLines.second
    val leftBoundary = if (headerIndex > 0) {
        (sameHeaderRow[headerIndex - 1].centerX + classHeader.centerX) / 2f
    } else classHeader.left - (classHeader.right - classHeader.left) * 1.5f
    val rightBoundary = if (headerIndex >= 0 && headerIndex < sameHeaderRow.lastIndex) {
        (classHeader.centerX + sameHeaderRow[headerIndex + 1].centerX) / 2f
    } else classHeader.right + (classHeader.right - classHeader.left) * 1.5f
    val leftGridBoundary = detectedVerticals.lastOrNull { it < classHeader.centerX.toInt() }?.toFloat()
    val rightGridBoundary = detectedVerticals.firstOrNull { it > classHeader.centerX.toInt() }?.toFloat()
    val columnLeft = leftGridBoundary ?: leftBoundary
    val columnRight = rightGridBoundary ?: rightBoundary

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

    timeRows.forEachIndexed { rowIndex, timeRow ->
        val inferredTop = if (rowIndex == 0) classHeader.bottom.toFloat()
            else (timeRows[rowIndex - 1].centerY + timeRow.centerY) / 2f
        val inferredBottom = if (rowIndex == timeRows.lastIndex) {
            timeRow.centerY + (timeRow.centerY - (timeRows.getOrNull(rowIndex - 1)?.centerY ?: (timeRow.centerY - 30f))) / 2f
        } else (timeRow.centerY + timeRows[rowIndex + 1].centerY) / 2f
        val top = detectedHorizontals.lastOrNull { it < timeRow.centerY && it >= inferredTop - 8 }?.toFloat() ?: inferredTop
        val bottom = detectedHorizontals.firstOrNull { it > timeRow.centerY && it <= inferredBottom + 8 }?.toFloat() ?: inferredBottom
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
            .joinToString(" ") { it.text }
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
    val roomPair = Regex("""(?<![0-9])[0-9]{2,3}\s*[/／∕\\]\s*[0-9]{2,3}(?![0-9])""")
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

private fun isLikelyAliasMatch(cell: String, alias: String): Boolean {
    if (alias.isBlank()) return false
    if (cell.contains(alias)) return true
    if (alias.length < 4 || cell.length < alias.length - 1) return false

    val maxDistance = if (alias.length >= 8) 2 else 1
    val minLength = (alias.length - maxDistance).coerceAtLeast(1)
    val maxLength = alias.length + maxDistance
    for (start in cell.indices) {
        for (length in minLength..maxLength) {
            val end = start + length
            if (end <= cell.length && levenshteinDistance(cell.substring(start, end), alias, maxDistance) <= maxDistance) {
                return true
            }
        }
    }
    return false
}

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
