package ru.hamster768.uroki.data

fun ScheduleData.classroomFor(lesson: Lesson): String {
    return lesson.classroom.ifBlank {
        subjects
            .firstOrNull { it.id == lesson.subjectId }
            ?.defaultClassroom
            .orEmpty()
    }
}