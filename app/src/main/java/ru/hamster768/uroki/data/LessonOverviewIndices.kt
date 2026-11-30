package ru.hamster768.uroki.data

data class LessonOverviewIndices(
    val previousIndex: Int,
    val currentIndex: Int,
    val nextIndex: Int
)

fun calculateLessonOverviewIndices(
    lessons: List<Lesson>,
    bells: List<BellTime>,
    now: java.time.LocalTime
): LessonOverviewIndices {
    fun bellFor(lesson: Lesson): BellTime? = bells.firstOrNull {
        it.dayOfWeek == lesson.dayOfWeek && it.lessonNumber == lesson.lessonNumber
    }
    return LessonOverviewIndices(
        previousIndex = lessons.indexOfLast { bellFor(it)?.let { b -> !now.isBefore(b.end) } == true },
        currentIndex = lessons.indexOfFirst { bellFor(it)?.let { b -> !now.isBefore(b.start) && now.isBefore(b.end) } == true },
        nextIndex = lessons.indexOfFirst { bellFor(it)?.let { b -> now.isBefore(b.start) } == true }
    )
}

fun Lesson.bellTime(bells: List<BellTime>): BellTime? =
    bells.firstOrNull { it.dayOfWeek == dayOfWeek && it.lessonNumber == lessonNumber }
