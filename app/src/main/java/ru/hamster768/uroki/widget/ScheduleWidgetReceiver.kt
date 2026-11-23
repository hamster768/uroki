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
    val todayBells = data.bellTimes.filter { it.dayOfWeek == now.dayOfWeek.value - 1 }
    val firstStart = todayBells.minOfOrNull { it.start }
    val lastEnd = todayBells.maxOfOrNull { it.end }
    val nowTime = now.toLocalTime()
    val minuteRefresh = if (
        firstStart != null && lastEnd != null &&
        !nowTime.isBefore(firstStart.minusMinutes(30)) && nowTime.isBefore(lastEnd)
    ) now.withSecond(0).withNano(0).plusMinutes(1) else null

    val candidates = buildList {
        minuteRefresh?.let(::add)
        for (offset in 0..6) {
            val date = LocalDate.now().plusDays(offset.toLong())
            val day = date.dayOfWeek.value - 1
            data.bellTimes.filter { it.dayOfWeek == day }.forEach { bell ->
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
    (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).set(
        AlarmManager.RTC,
        triggerAtMillis,
        pendingIntent
    )
}
