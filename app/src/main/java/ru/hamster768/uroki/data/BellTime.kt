
package ru.hamster768.uroki.data

import java.time.LocalTime

data class BellTime(
    val dayOfWeek: Int,
    val lessonNumber: Int,
    val start: LocalTime,
    val end: LocalTime
)
