
package ru.hamster768.uroki.data

data class ScheduleData(
    val subjects: List<Subject> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val bellTimes: List<BellTime> = emptyList(),
    val scanRules: List<ScheduleScanRule> = emptyList(),
    val temporarySchedules: List<TemporarySchedule> = emptyList()
)
