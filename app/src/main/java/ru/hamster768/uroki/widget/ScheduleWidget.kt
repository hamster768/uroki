package ru.hamster768.uroki.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.flow.first
import ru.hamster768.uroki.MainActivity
import ru.hamster768.uroki.data.*
import java.time.LocalDate
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val purpleColor = Color(0xFFB7A6FF)
private val mutedColor = Color(0xFFB9B9C5)
private val whiteColor = Color.White

private data class WidgetLesson(val title: String, val number: Int, val room: String, val start: String, val end: String)
private data class WidgetInfo(
    val status: String,
    val current: WidgetLesson?,
    val previous: WidgetLesson?,
    val next: WidgetLesson?,
    val following: WidgetLesson?,
    val remaining: String
)

class ScheduleWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = ScheduleRepository(context).data.first()
        provideContent { WidgetContent(data) }
    }
}

private fun createWidgetInfo(data: ScheduleData): WidgetInfo {
    val day = LocalDate.now().dayOfWeek.value - 1
    val now = LocalTime.now()
    val subjects = data.subjects.associateBy { it.id }
    val date = LocalDate.now().toString()
    val todaysLessons = data.temporarySchedules.firstOrNull { it.date == date }?.lessons
        ?: data.lessons.filter { it.dayOfWeek == day }
    val lessons = todaysLessons.mapNotNull { lesson ->
        val bell = data.bellTimes.firstOrNull { it.dayOfWeek == day && it.lessonNumber == lesson.lessonNumber }
            ?: return@mapNotNull null
        WidgetLesson(
            title = subjects[lesson.subjectId]?.name ?: "Предмет",
            number = lesson.lessonNumber,
            room = lesson.classroom.ifBlank { subjects[lesson.subjectId]?.defaultClassroom.orEmpty() },
            start = bell.start.format(timeFormat),
            end = bell.end.format(timeFormat)
        ) to bell
    }.sortedBy { it.second.start }

    if (lessons.isEmpty()) return WidgetInfo("СЕГОДНЯ", null, null, null, null, "")

    val current = lessons.firstOrNull { (_, bell) -> !now.isBefore(bell.start) && now.isBefore(bell.end) }
    val next = lessons.firstOrNull { (_, bell) -> now.isBefore(bell.start) }
    val previous = lessons.lastOrNull { (_, bell) -> !now.isBefore(bell.end) }
    val focusStart = current?.second?.start ?: next?.second?.start
    val following = focusStart?.let { start ->
        lessons.firstOrNull { (_, bell) -> bell.start.isAfter(start) }?.first
    }
    val status = when {
        current != null -> "СЕЙЧАС · ${current.first.number}-Й УРОК"
        next != null && previous == null -> "СКОРО НАЧАЛО"
        next != null -> "ПЕРЕМЕНА"
        else -> "ЗАНЯТИЯ ЗАКОНЧИЛИСЬ"
    }
    val remaining = current?.second?.let { bell ->
        val seconds = Duration.between(now, bell.end).seconds.coerceAtLeast(0)
        "%02d:%02d".format(seconds / 60, seconds % 60)
    }.orEmpty()
    return WidgetInfo(status, current?.first, previous?.first, next?.first, following, remaining)
}

@Composable
private fun WidgetContent(data: ScheduleData) {
    val info = createWidgetInfo(data)
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier.fillMaxSize().background(ColorProvider(Color(0xFF202127))).padding(10.dp)
            .clickable(actionStartActivity(android.content.ComponentName(context, MainActivity::class.java))),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Column(modifier = GlanceModifier.defaultWeight(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            LessonMini("ПРОШЕДШИЙ", info.previous)
            Spacer(GlanceModifier.height(4.dp))
            CurrentLesson(info)
            Spacer(GlanceModifier.height(4.dp))
            LessonMini("СЛЕДУЮЩИЙ", info.following)
        }
        Spacer(GlanceModifier.width(12.dp))
        Column(modifier = GlanceModifier.width(90.dp), horizontalAlignment = Alignment.Horizontal.End, verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(info.status, style = TextStyle(color = ColorProvider(purpleColor), fontSize = 11.sp), maxLines = 1)
            info.current?.let {
                Text("ОСТАЛОСЬ", style = TextStyle(color = ColorProvider(mutedColor), fontSize = 10.sp))
                Text(info.remaining, style = TextStyle(color = ColorProvider(purpleColor), fontSize = 30.sp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun CurrentLesson(info: WidgetInfo) {
    val lesson = info.current ?: info.next
    Text(lesson?.let { "${it.number}. ${it.title}" } ?: "Уроков нет", style = TextStyle(color = ColorProvider(whiteColor), fontSize = 18.sp), maxLines = 1)
    lesson?.let {
        Text("${it.start}–${it.end}${roomText(it)}", style = TextStyle(color = ColorProvider(purpleColor), fontSize = 13.sp), maxLines = 1)
    }
}

@Composable
private fun LessonMini(label: String, lesson: WidgetLesson?) {
    Text(label, style = TextStyle(color = ColorProvider(mutedColor), fontSize = 10.sp))
    Text(lesson?.let { "${it.number}. ${it.title}" } ?: "—", style = TextStyle(color = ColorProvider(whiteColor), fontSize = 14.sp), maxLines = 1)
    lesson?.let { Text("${it.start}–${it.end}${roomText(it)}", style = TextStyle(color = ColorProvider(mutedColor), fontSize = 9.sp), maxLines = 1) }
}

private fun roomText(lesson: WidgetLesson): String =
    lesson.room.takeIf { it.isNotBlank() }?.let { " · каб. $it" } ?: ""
