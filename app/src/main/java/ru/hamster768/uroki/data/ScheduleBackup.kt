
package ru.hamster768.uroki.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime

object ScheduleBackup {

    fun encode(data: ScheduleData): String {
        val root = JSONObject()

        root.put("format", "uroki_schedule")
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())

        root.put("subjects", JSONArray().apply {
            data.subjects.forEach {
                put(JSONObject().apply {
                    put("id", it.id)
                    put("name", it.name)
                    put("defaultClassroom", it.defaultClassroom)
                    put("scanAliases", JSONArray(it.scanAliases))
                    put("scanPriorityEnabled", it.scanPriorityEnabled)
                    put("scanPriorityDays", JSONArray(it.scanPriorityDays))
                    put("scanPriority", it.scanPriority)
                })
            }
        })

        root.put("lessons", JSONArray().apply {
            data.lessons.forEach {
                put(JSONObject().apply {
                    put("id", it.id)
                    put("subjectId", it.subjectId)
                    put("day", it.dayOfWeek)
                    put("number", it.lessonNumber)
                    put("classroom", it.classroom)
                })
            }
        })

        root.put("bellTimes", JSONArray().apply {
            data.bellTimes.forEach {
                put(JSONObject().apply {
                    put("day", it.dayOfWeek)
                    put("number", it.lessonNumber)
                    put("start", it.start.toString())
                    put("end", it.end.toString())
                })
            }
        })

        return root.toString(2)
    }

    fun decode(json: String): ScheduleData {
        val root = JSONObject(json)

        require(root.getString("format") == "uroki_schedule") {
            "Это не файл расписания Uroki"
        }

        require(root.getInt("version") == 1) {
            "Неподдерживаемая версия файла"
        }

        val subjectsArray = root.getJSONArray("subjects")

        val subjects = buildList {
            for (i in 0 until subjectsArray.length()) {
                val item = subjectsArray.getJSONObject(i)

                val name = item.getString("name").trim()

                require(name.isNotBlank()) {
                    "У предмета отсутствует название"
                }

                add(
                    Subject(
                        id = item.getString("id"),
                        name = name,
                        defaultClassroom = item.optString("defaultClassroom"),
                        scanAliases = item.optJSONArray("scanAliases")?.let { values ->
                            buildList { for (index in 0 until values.length()) add(values.optString(index)) }
                        }.orEmpty(),
                        scanPriorityEnabled = item.optBoolean("scanPriorityEnabled", false),
                        scanPriorityDays = item.optJSONArray("scanPriorityDays")?.let { values ->
                            buildList { for (index in 0 until values.length()) add(values.optInt(index)) }
                        }.orEmpty(),
                        scanPriority = item.optInt("scanPriority", 1).coerceAtLeast(1)
                    )
                )
            }
        }

        require(subjects.map { it.id }.toSet().size == subjects.size) {
            "В каталоге повторяются ID предметов"
        }

        require(
            subjects.map { it.name.lowercase() }.toSet().size == subjects.size
        ) {
            "В каталоге есть повторяющиеся предметы"
        }

        val subjectIds = subjects.map { it.id }.toSet()
        val lessonsArray = root.getJSONArray("lessons")

        val lessons = buildList {
            for (i in 0 until lessonsArray.length()) {
                val item = lessonsArray.getJSONObject(i)

                val lesson = Lesson(
                    id = item.getString("id"),
                    subjectId = item.getString("subjectId"),
                    dayOfWeek = item.getInt("day"),
                    lessonNumber = item.getInt("number"),
                    classroom = item.optString("classroom")
                )

                require(lesson.subjectId in subjectIds) {
                    "Урок ссылается на отсутствующий предмет"
                }

                require(lesson.dayOfWeek in 0..4) {
                    "Неверный день недели"
                }

                require(lesson.lessonNumber in 1..20) {
                    "Неверный номер урока"
                }

                add(lesson)
            }
        }

        require(lessons.map { it.id }.toSet().size == lessons.size) {
            "Повторяются ID занятий"
        }

        require(
            lessons.map { it.dayOfWeek to it.lessonNumber }
                .toSet().size == lessons.size
        ) {
            "На один номер урока назначено несколько предметов"
        }

        val bellsArray = root.getJSONArray("bellTimes")

        val bells = buildList {
            for (i in 0 until bellsArray.length()) {
                val item = bellsArray.getJSONObject(i)

                val bell = BellTime(
                    dayOfWeek = item.getInt("day"),
                    lessonNumber = item.getInt("number"),
                    start = LocalTime.parse(item.getString("start")),
                    end = LocalTime.parse(item.getString("end"))
                )

                require(bell.dayOfWeek in 0..4) {
                    "Неверный день в расписании звонков"
                }

                require(bell.lessonNumber in 1..20) {
                    "Неверный номер звонка"
                }

                require(bell.start.isBefore(bell.end)) {
                    "Время окончания должно быть позже начала"
                }

                add(bell)
            }
        }

        require(
            bells.map { it.dayOfWeek to it.lessonNumber }
                .toSet().size == bells.size
        ) {
            "В расписании звонков есть повторяющиеся номера"
        }

        for (day in 0..4) {
            val sorted = bells
                .filter { it.dayOfWeek == day }
                .sortedBy { it.start }

            sorted.zipWithNext().forEach { (first, second) ->
                require(!first.end.isAfter(second.start)) {
                    "Время звонков пересекается"
                }
            }
        }

        return ScheduleData(
            subjects = subjects,
            lessons = lessons,
            bellTimes = bells
        )
    }
}
