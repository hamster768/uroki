package ru.hamster768.uroki.widget

import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.appwidget.cornerRadius
import androidx.glance.layout.*
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.flow.first
import ru.hamster768.uroki.MainActivity
import ru.hamster768.uroki.R
import ru.hamster768.uroki.data.*
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val widgetSizes = setOf(
    DpSize(180.dp, 110.dp),
    DpSize(180.dp, 260.dp),
    DpSize(250.dp, 300.dp)
)

private data class WidgetLesson(val lesson: Lesson, val subject: String, val room: String, val bell: BellTime)
private data class WidgetInfo(
    val status: String, val title: String, val subtitle: String, val number: Int?,
    val target: LocalTime?, val start: LocalTime?, val end: LocalTime?,
    val previous: WidgetLesson?, val next: WidgetLesson?, val current: WidgetLesson?,
    val noSchedule: Boolean = false, val noBells: Boolean = false, val finished: Boolean = false
)

class ScheduleWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(widgetSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = ScheduleRepository(context).data.first()
        provideContent { WidgetContent(data) }
    }
}

private fun createWidgetInfo(data: ScheduleData, date: LocalDate, now: LocalTime): WidgetInfo {
    val day = date.dayOfWeek.value - 1
    val temporarySchedule = data.temporarySchedules.firstOrNull { it.date == date.toString() }
    val lessons = (temporarySchedule?.lessons ?: data.lessons.filter { it.dayOfWeek == day })
        .sortedBy { it.lessonNumber }
    if (lessons.isEmpty()) return WidgetInfo(
        "РАСПИСАНИЕ", "На сегодня уроков нет", "Нажмите, чтобы открыть приложение",
        null, null, null, null, null, null, null, noSchedule = true
    )

    val bells = temporarySchedule?.bellTimes?.takeIf { it.isNotEmpty() } ?: data.bellTimes
    val indices = calculateLessonOverviewIndices(lessons, bells, now)
    fun item(index: Int): WidgetLesson? {
        val lesson = lessons.getOrNull(index) ?: return null
        val bell = lesson.bellTime(bells) ?: return null
        val subject = data.subjects.firstOrNull { it.id == lesson.subjectId }?.name ?: "Предмет"
        return WidgetLesson(lesson, subject, lesson.classroom, bell)
    }

    val previous = item(indices.previousIndex)
    val current = item(indices.currentIndex)
    val next = item(indices.nextIndex)
    if (current != null) return WidgetInfo(
        "СЕЙЧАС", current.subject, roomText(current.room), current.lesson.lessonNumber,
        current.bell.end, current.bell.start, current.bell.end, previous, next, current
    )
    if (next != null) {
        val beforeFirst = indices.previousIndex < 0
        return WidgetInfo(
            if (beforeFirst) "СКОРО" else "ПЕРЕМЕНА",
            if (beforeFirst) "До начала занятий" else "Перемена",
            "Далее: ${next.subject}${roomText(next.room)}",
            next.lesson.lessonNumber, next.bell.start, next.bell.start, next.bell.end,
            previous, next, null
        )
    }
    if (bells.none { it.dayOfWeek == day }) return WidgetInfo(
        "НАСТРОЙТЕ ЗВОНКИ", "Время звонков не задано", "Нажмите, чтобы открыть настройки",
        null, null, null, null, previous, null, null, noBells = true
    )
    return WidgetInfo("ГОТОВО", "Занятия закончились", "", null, null, null, null,
        previous, null, null, finished = true)
}

private fun roomText(room: String) = room.takeIf { it.isNotBlank() }?.let { " · каб. $it" }.orEmpty()

@Composable
private fun WidgetContent(data: ScheduleData) {
    val context = androidx.glance.LocalContext.current
    val now = LocalTime.now()
    val info = createWidgetInfo(data, LocalDate.now(), now)
    val isDark = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val scheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val surface = ColorProvider(scheme.surface)
    val onSurface = ColorProvider(scheme.onSurface)
    val muted = ColorProvider(scheme.onSurfaceVariant)
    val container = ColorProvider(scheme.secondaryContainer)
    val onContainer = ColorProvider(scheme.onSecondaryContainer)
    val primary = ColorProvider(scheme.primary)

    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(surface)
            .padding(8.dp)
            .clickable(actionStartActivity(ComponentName(context, MainActivity::class.java))),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        SideLesson("ПРОШЕДШИЙ", info.previous, muted, onSurface)
        Spacer(GlanceModifier.height(3.dp))
        FocusCard(info, container, onContainer, onSurface, primary, context, now)
        Spacer(GlanceModifier.height(3.dp))
        SideLesson("СЛЕДУЮЩИЙ", info.next, muted, onSurface)
    }
}

@Composable
private fun FocusCard(
    info: WidgetInfo,
    container: ColorProvider,
    onContainer: ColorProvider,
    onSurface: ColorProvider,
    primary: ColorProvider,
    context: Context,
    now: LocalTime
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth()
            .background(container)
            .cornerRadius(24.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(info.status, style = TextStyle(color = onContainer, fontSize = 9.sp), maxLines = 1)
            Text(info.title, style = TextStyle(color = onSurface, fontSize = 15.sp), maxLines = 1)
            if (info.number != null) {
                Text(
                    "№${info.number} · ${info.subtitle}",
                    style = TextStyle(color = onContainer, fontSize = 10.sp),
                    maxLines = 1
                )
            } else if (info.subtitle.isNotBlank()) {
                Text(info.subtitle, style = TextStyle(color = onContainer, fontSize = 10.sp), maxLines = 1)
            }
            if (info.start != null && info.end != null) {
                Text(
                    "${info.start.format(timeFormat)} – ${info.end.format(timeFormat)}",
                    style = TextStyle(color = onContainer, fontSize = 9.sp),
                    maxLines = 1
                )
            }
        }

        info.target?.let { target ->
            Spacer(GlanceModifier.width(4.dp))
            CountdownChronometer(target, now, context, primary)
        }
    }
}

@Composable
private fun SideLesson(
    label: String,
    item: WidgetLesson?,
    muted: ColorProvider,
    onSurface: ColorProvider
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Column(modifier = GlanceModifier.width(76.dp)) {
            Text(label, style = TextStyle(color = muted, fontSize = 8.sp), maxLines = 1)
            Text(
                item?.let { "№${it.lesson.lessonNumber}" } ?: "—",
                style = TextStyle(color = muted, fontSize = 10.sp),
                maxLines = 1
            )
        }
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                item?.subject ?: "Нет урока",
                style = TextStyle(color = onSurface, fontSize = 12.sp),
                maxLines = 1
            )
            Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                item?.let {
                    Text(
                        "${it.bell.start.format(timeFormat)} – ${it.bell.end.format(timeFormat)}",
                        style = TextStyle(color = muted, fontSize = 9.sp),
                        maxLines = 1
                    )
                    if (it.room.isNotBlank()) {
                        Text(
                            " · ${it.room}",
                            style = TextStyle(color = muted, fontSize = 9.sp),
                            maxLines = 1
                        )
                    }
                } ?: Text("Время не задано", style = TextStyle(color = muted, fontSize = 9.sp))
            }
        }
    }
}

@Composable
private fun CountdownChronometer(
    target: LocalTime,
    now: LocalTime,
    context: Context,
    primary: ColorProvider
) {
    val remainingMillis = Duration.between(now, target).toMillis().coerceAtLeast(0)
    val chronometerBase = SystemClock.elapsedRealtime() + remainingMillis
    val remoteViews = RemoteViews(context.packageName, R.layout.widget_countdown).apply {
        setChronometer(R.id.widget_countdown, chronometerBase, "%s", remainingMillis > 0)
        setChronometerCountDown(R.id.widget_countdown, true)
        setTextColor(R.id.widget_countdown, primary.getColor(context).toArgb())
    }
    AndroidRemoteViews(
        remoteViews = remoteViews,
        modifier = GlanceModifier.width(100.dp).height(34.dp)
    )
}
