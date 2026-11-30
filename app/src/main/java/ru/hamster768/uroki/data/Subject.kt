package ru.hamster768.uroki.data

import java.util.UUID

data class Subject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val defaultClassroom: String = "",
    val scanAliases: List<String> = emptyList(),
    val scanPriorityEnabled: Boolean = false,
    val scanPriorityDays: List<Int> = emptyList(),
    val scanPriority: Int = 1
)

fun builtInScanAliases(subjectName: String): List<String> = when (subjectName.trim().lowercase()) {
    "русский язык" -> listOf("РУСС", "РУС")
    "литература" -> listOf("ЛИТ-РА", "ЛИТ")
    "алгебра", "геометрия" -> listOf("МАТ")
    "история" -> listOf("ИСТ", "НСТ")
    "география" -> listOf("ГЕОГ")
    "физика" -> listOf("ФИЗ")
    "химия" -> listOf("ХИМ")
    "биология" -> listOf("БИО")
    "английский язык", "английский", "англ", "english", "english language" ->
        listOf("АНГЛ", "АНГЛИЙСКИЙ", "ENGLISH", "ENG")
    "информатика" -> listOf("ИНФ")
    "физическая культура" -> listOf("ФИЗ-РА", "ФИЗРА", "ФИЗ РА", "ФИЗП", "ФИЗ П")
    "технология" -> listOf("ТРУД")
    "музыка" -> listOf("МУЗ")
    "изобразительное искусство" -> listOf("ИЗО")
    else -> emptyList()
}