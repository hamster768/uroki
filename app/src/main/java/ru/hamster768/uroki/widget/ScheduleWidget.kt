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
private val surfaceColor = Color(0xFF202127)
private val panelColor = Color(0xFF2A2B33)
private val accentColor = Color(0xFFD0BCFF)
private val mutedColor = Color(0xFFB9B9C5)
private val whiteColor = Color.White

private data class WidgetLesson(val title: String, val number: Int, val room: String, val start: String, val end: String)
private data class WidgetInfo(val status: String, val current: WidgetLesson?, val previous: WidgetLesson?, val next: WidgetLesson?, val remaining: String)

class ScheduleWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = ScheduleRepository(context).data.first()
        provideContent { WidgetContent(data) }
    }
}

private fun createWidgetInfo(data: ScheduleData): WidgetInfo {
    val date = LocalDate.now()
    val day = date.dayOfWeek.value - 1
    val now = LocalTime.now()
    val subjects = data.subjects.associateBy { it.id }
    val lessons = (data.temporarySchedules.firstOrNull { it.date == date.toString() }?.lessons
        ?: data.lessons.filter { it.dayOfWeek == day })
        .mapNotNull { lesson ->
            val bell = data.bellTimes.firstOrNull { it.dayOfWeek == day && it.lessonNumber == lesson.lessonNumber }
                ?: return@mapNotNull null
            WidgetLesson(subjects[lesson.subjectId]?.name ?: "Предмет", lesson.lessonNumber,
                lesson.classroom.ifBlank { subjects[lesson.subjectId]?.defaultClassroom.orEmpty() },
                bell.start.format(timeFormat), bell.end.format(timeFormat)) to bell
        }.sortedBy { it.second.start }

    val currentIndex = lessons.indexOfFirst { (_, bell) -> !now.isBefore(bell.start) && now.isBefore(bell.end) }
    val previousIndex = lessons.indexOfLast { (_, bell) -> !now.isBefore(bell.end) }
    val nextIndex = lessons.indexOfFirst { (_, bell) -> now.isBefore(bell.start) }
    val current = lessons.getOrNull(currentIndex)
    val next = lessons.getOrNull(nextIndex)
    val previous = lessons.getOrNull(previousIndex)
    val status = when {
        current != null -> "СЕЙЧАС · УРОК ${current.first.number}"
        next != null && previous == null -> "СКОРО НАЧАЛО"
        next != null -> "ПЕРЕМЕНА"
        lessons.isNotEmpty() -> "ЗАНЯТИЯ ЗАКОНЧИЛИСЬ"
        else -> "СЕГОДНЯ"
    }
    val target = current?.second?.end ?: next?.second?.start
    val remaining = target?.let {
        val seconds = Duration.between(now, it).seconds.coerceAtLeast(0)
        "%02d:%02d".format(seconds / 60, seconds % 60)
    }.orEmpty()
    return WidgetInfo(status, current?.first, previous?.first, next?.first, remaining)
}

@Composable
private fun WidgetContent(data: ScheduleData) {
    val info = createWidgetInfo(data)
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.fillMaxSize().background(ColorProvider(surfaceColor)).padding(12.dp)
            .clickable(actionStartActivity(android.content.ComponentName(context, MainActivity::class.java))),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            Box(GlanceModifier.defaultWeight().background(ColorProvider(panelColor)).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(info.status, style = TextStyle(color = ColorProvider(accentColor), fontSize = 11.sp), maxLines = 1)
            }
            if (info.remaining.isNotBlank()) {
                Spacer(GlanceModifier.width(8.dp))
                Text(info.remaining, style = TextStyle(color = ColorProvider(accentColor), fontSize = 25.sp), maxLines = 1)
            }
        }
        Spacer(GlanceModifier.height(10.dp))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            LessonColumn("ПРОШЕДШИЙ", info.previous, GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(8.dp))
            Box(GlanceModifier.defaultWeight().background(ColorProvider(panelColor)).padding(horizontal = 9.dp, vertical = 8.dp)) {
                Column {
                    Text("ТЕКУЩИЙ", style = TextStyle(color = ColorProvider(accentColor), fontSize = 10.sp), maxLines = 1)
                    val focus = info.current ?: info.next
                    Text(focus?.let { "${it.number}. ${it.title}" } ?: "Уроков нет",
                        style = TextStyle(color = ColorProvider(whiteColor), fontSize = 14.sp), maxLines = 1)
                    focus?.let {
                        Text("${it.start}–${it.end}${roomText(it)}",
                            style = TextStyle(color = ColorProvider(mutedColor), fontSize = 10.sp), maxLines = 1)
                    }
                }
            }
            Spacer(GlanceModifier.width(8.dp))
            LessonColumn("СЛЕДУЮЩИЙ", info.next, GlanceModifier.defaultWeight())
        }
    }
}

@Composable
private fun LessonColumn(label: String, lesson: WidgetLesson?, modifier: GlanceModifier) {
    Column(modifier = modifier.padding(horizontal = 5.dp, vertical = 4.dp)) {
        Text(label, style = TextStyle(color = ColorProvider(mutedColor), fontSize = 9.sp), maxLines = 1)
        Text(lesson?.let { "${it.number}. ${it.title}" } ?: "—",
            style = TextStyle(color = ColorProvider(whiteColor), fontSize = 12.sp), maxLines = 1)
        lesson?.let {
            Text("${it.start}–${it.end}", style = TextStyle(color = ColorProvider(mutedColor), fontSize = 9.sp), maxLines = 1)
        }
    }
}

private fun roomText(lesson: WidgetLesson): String =
    lesson.room.takeIf { it.isNotBlank() }?.let { " · каб. $it" } ?: ""
