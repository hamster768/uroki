package ru.hamster768.uroki.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.hamster768.uroki.data.ScheduleRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private const val ACTION_REFRESH_AT_BELL = "ru.hamster768.uroki.widget.REFRESH_AT_BELL"

class ScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScheduleWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        CoroutineScope(Dispatchers.IO).launch {
            scheduleNextBellRefresh(context.applicationContext)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REFRESH_AT_BELL) {
            super.onReceive(context, intent)
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ScheduleWidget().updateAll(context.applicationContext)
                scheduleNextBellRefresh(context.applicationContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

internal suspend fun scheduleNextBellRefresh(context: Context) {
    val data = ScheduleRepository(context).data.first()
    val now = LocalDateTime.now()

    val candidates = buildList {
        for (offset in 0..6) {
            val date = LocalDate.now().plusDays(offset.toLong())
            val day = date.dayOfWeek.value - 1
            val bells = data.temporarySchedules
                .firstOrNull { it.date == date.toString() }
                ?.bellTimes
                ?.takeIf { it.isNotEmpty() }
                ?: data.bellTimes.filter { it.dayOfWeek == day }
            bells.forEach { bell ->
                add(LocalDateTime.of(date, bell.start))
                add(LocalDateTime.of(date, bell.end))
            }
        }
    }.filter { it.isAfter(now) }
    val next = candidates.minOrNull() ?: return
    val intent = Intent(context, ScheduleWidgetReceiver::class.java).setAction(ACTION_REFRESH_AT_BELL)
    val pendingIntent = PendingIntent.getBroadcast(
        context,
        7301,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val triggerAtMillis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    try {
        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC,
            triggerAtMillis,
            pendingIntent
        )
    } catch (_: SecurityException) {
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC,
            triggerAtMillis,
            pendingIntent
        )
    }
}
