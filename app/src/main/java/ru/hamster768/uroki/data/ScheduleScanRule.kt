package ru.hamster768.uroki.data

import java.util.UUID

data class ScheduleScanRule(
    val id: String = UUID.randomUUID().toString(),
    val scannedName: String,
    val daysOfWeek: List<Int>,
    val prioritySubjectIds: List<String>
)

data class TemporarySchedule(
    val date: String,
    val lessons: List<Lesson>,
    val bellTimes: List<BellTime> = emptyList()
)
