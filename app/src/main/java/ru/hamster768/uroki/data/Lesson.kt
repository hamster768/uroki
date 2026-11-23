package ru.hamster768.uroki.data

import java.util.UUID

data class Lesson(
    val id: String = UUID.randomUUID().toString(),
    val subjectId: String,
    val dayOfWeek: Int,
    val lessonNumber: Int,
    val classroom: String = ""
)