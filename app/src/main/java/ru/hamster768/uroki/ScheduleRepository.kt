
package ru.hamster768.uroki.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.util.UUID
import android.util.Log
import androidx.glance.appwidget.updateAll
import ru.hamster768.uroki.widget.ScheduleWidget
import ru.hamster768.uroki.widget.scheduleNextBellRefresh

private val Context.scheduleDataStore by preferencesDataStore(
    name = "schedule"
)

class ScheduleRepository(context: Context) {

    private val appContext = context.applicationContext
    private val store = appContext.scheduleDataStore

    val data: Flow<ScheduleData> = store.data.map { prefs ->
        val lessons = decodeLessons(prefs[LESSONS_KEY])

        val subjects = decodeSubjects(prefs[SUBJECTS_KEY]).map { subject ->
            if (subject.defaultClassroom.isNotBlank()) {
                subject
            } else {
                // Автоматически определяем кабинет из старых уроков.
                // Если он всегда один и тот же — делаем его кабинетом по умолчанию.
                val classrooms = lessons
                    .filter { it.subjectId == subject.id }
                    .map { it.classroom.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()

                subject.copy(
                    defaultClassroom = classrooms.singleOrNull().orEmpty()
                )
            }
        }

        ScheduleData(
            subjects = subjects,
            lessons = lessons,
            bellTimes = decodeBellTimes(prefs[BELLS_KEY]),
            scanRules = decodeScanRules(prefs[SCAN_RULES_KEY]),
            temporarySchedules = decodeTemporarySchedules(prefs[TEMPORARY_KEY])
        )
    }

    suspend fun saveSubjects(items: List<Subject>) {
        store.edit {
            it[SUBJECTS_KEY] = encodeSubjects(items)
        }

        updateWidget()
    }

    suspend fun saveLessons(items: List<Lesson>) {
        store.edit {
            it[LESSONS_KEY] = encodeLessons(items)
        }

        updateWidget()
    }

    suspend fun saveBellTimes(items: List<BellTime>) {
        store.edit {
            it[BELLS_KEY] = encodeBellTimes(items)
        }

        updateWidget()
    }

    suspend fun saveScanRules(items: List<ScheduleScanRule>) {
        store.edit { it[SCAN_RULES_KEY] = encodeScanRules(items) }
    }

    suspend fun saveTemporarySchedule(item: TemporarySchedule) {
        store.edit { prefs ->
            val current = decodeTemporarySchedules(prefs[TEMPORARY_KEY])
                .filterNot { schedule -> schedule.date == item.date }
            prefs[TEMPORARY_KEY] = encodeTemporarySchedules(current + item)
        }
        updateWidget()
    }

    suspend fun deleteTemporarySchedule(date: String) {
        store.edit { prefs ->
            val remaining = decodeTemporarySchedules(prefs[TEMPORARY_KEY])
                .filterNot { schedule -> schedule.date == date }
            prefs[TEMPORARY_KEY] = encodeTemporarySchedules(remaining)
        }
        updateWidget()
    }

    suspend fun replaceAll(data: ScheduleData) {
        store.edit {
            it[SUBJECTS_KEY] = encodeSubjects(data.subjects)
            it[LESSONS_KEY] = encodeLessons(data.lessons)
            it[BELLS_KEY] = encodeBellTimes(data.bellTimes)
        }

        updateWidget()
    }

    // Однократная миграция старого формата
    suspend fun migrateLegacyData() {
        store.edit { prefs ->
            if (prefs[SCHEMA_KEY] == 2) {
                return@edit
            }

            val legacy = prefs[LEGACY_KEY]

            if (!legacy.isNullOrBlank()) {
                val subjects = linkedMapOf<String, Subject>()
                val lessons = mutableListOf<Lesson>()
                val bells = linkedMapOf<Pair<Int, Int>, BellTime>()

                runCatching {
                    val array = JSONArray(legacy)

                    for (i in 0 until array.length()) {
                        val item = array.getJSONObject(i)

                        val name = item.optString("name").trim()
                        val day = item.optInt("day", -1)
                        val number = item.optInt("number", i + 1)

                        if (name.isBlank() ||
                            day !in 0..4 ||
                            number !in 1..20
                        ) continue

                        val subject = subjects.getOrPut(
                            name.lowercase()
                        ) {
                            Subject(name = name)
                        }

                        lessons.add(
                            Lesson(
                                id = item.optString("id").ifBlank {
                                    UUID.randomUUID().toString()
                                },
                                subjectId = subject.id,
                                dayOfWeek = day,
                                lessonNumber = number,
                                classroom = item.optString("classroom")
                            )
                        )

                        val start = LocalTime.parse(
                            item.getString("start")
                        )

                        val end = LocalTime.parse(
                            item.getString("end")
                        )

                        if (start.isBefore(end)) {
                            bells.putIfAbsent(day to number,
                                BellTime(
                                    dayOfWeek = day,
                                    lessonNumber = number,
                                    start = start,
                                    end = end
                                )
                            )
                        }
                    }

                    prefs[SUBJECTS_KEY] =
                        encodeSubjects(subjects.values.toList())

                    prefs[LESSONS_KEY] = encodeLessons(lessons)
                    prefs[BELLS_KEY] =
                        encodeBellTimes(bells.values.toList())
                }
            }

            if (prefs[SUBJECTS_KEY] == null) {
                prefs[SUBJECTS_KEY] = "[]"
            }

            if (prefs[LESSONS_KEY] == null) {
                prefs[LESSONS_KEY] = "[]"
            }

            if (prefs[BELLS_KEY] == null) {
                prefs[BELLS_KEY] = "[]"
            }

            prefs[SCHEMA_KEY] = 2
        }

        updateWidget()
    }

    private fun encodeSubjects(items: List<Subject>): String =
        JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("defaultClassroom", item.defaultClassroom)

                    put("scanAliases", JSONArray().apply {
                        item.scanAliases.forEach { alias -> put(alias) }
                    })
                    put("scanPriorityEnabled", item.scanPriorityEnabled)
                    put("scanPriorityDays", JSONArray(item.scanPriorityDays))
                    put("scanPriority", item.scanPriority)
                })
            }
        }.toString()

    private fun decodeSubjects(json: String?): List<Subject> =
        decodeArray(json) { item ->
            val aliases = item.optJSONArray("scanAliases")

            Subject(
                id = item.getString("id"),
                name = item.getString("name"),
                defaultClassroom = item.optString("defaultClassroom", ""),
                scanAliases = aliases?.let { array ->
                    buildList {
                        for (i in 0 until array.length()) {
                            val alias = array.optString(i).trim()
                            if (alias.isNotBlank()) add(alias)
                        }
                    }
                } ?: emptyList(),
                scanPriorityEnabled = item.optBoolean("scanPriorityEnabled", false),
                scanPriorityDays = item.optJSONArray("scanPriorityDays").toIntList(),
                scanPriority = item.optInt("scanPriority", 1).coerceAtLeast(1)
            )
        }

    private fun encodeLessons(items: List<Lesson>): String =
        JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("subjectId", item.subjectId)
                    put("day", item.dayOfWeek)
                    put("number", item.lessonNumber)
                    put("classroom", item.classroom)
                })
            }
        }.toString()

    private fun decodeLessons(json: String?): List<Lesson> =
        decodeArray(json) { item ->
            Lesson(
                id = item.getString("id"),
                subjectId = item.getString("subjectId"),
                dayOfWeek = item.getInt("day"),
                lessonNumber = item.getInt("number"),
                classroom = item.optString("classroom")
            )
        }

    private fun encodeBellTimes(items: List<BellTime>): String =
        JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("day", item.dayOfWeek)
                    put("number", item.lessonNumber)
                    put("start", item.start.toString())
                    put("end", item.end.toString())
                })
            }
        }.toString()

    private fun decodeBellTimes(json: String?): List<BellTime> =
        decodeArray(json) { item ->
            BellTime(
                dayOfWeek = item.getInt("day"),
                lessonNumber = item.getInt("number"),
                start = LocalTime.parse(item.getString("start")),
                end = LocalTime.parse(item.getString("end"))
            )
        }

    private fun encodeScanRules(items: List<ScheduleScanRule>): String =
        JSONArray().apply {
            items.forEach { rule ->
                put(JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.scannedName)
                    put("days", JSONArray(rule.daysOfWeek))
                    put("priorities", JSONArray(rule.prioritySubjectIds))
                })
            }
        }.toString()

    private fun decodeScanRules(json: String?): List<ScheduleScanRule> =
        decodeArray(json) { item ->
            ScheduleScanRule(
                id = item.optString("id"),
                scannedName = item.optString("name"),
                daysOfWeek = item.optJSONArray("days").toIntList(),
                prioritySubjectIds = item.optJSONArray("priorities").toStringList()
            )
        }

    private fun encodeTemporarySchedules(items: List<TemporarySchedule>): String =
        JSONArray().apply {
            items.forEach { item ->
                put(JSONObject().apply {
                    put("date", item.date)
                    put("lessons", encodeLessons(item.lessons))
                    put("bells", encodeBellTimes(item.bellTimes))
                })
            }
        }.toString()

    private fun decodeTemporarySchedules(json: String?): List<TemporarySchedule> =
        decodeArray(json) { item ->
            TemporarySchedule(
                date = item.getString("date"),
                lessons = decodeLessons(item.optString("lessons")),
                bellTimes = decodeBellTimes(item.optString("bells"))
            )
        }

    private fun JSONArray?.toIntList(): List<Int> =
        if (this == null) emptyList() else buildList {
            for (i in 0 until length()) add(optInt(i))
        }

    private fun JSONArray?.toStringList(): List<String> =
        if (this == null) emptyList() else buildList {
            for (i in 0 until length()) add(optString(i))
        }

    private inline fun <T> decodeArray(
        json: String?,
        transform: (JSONObject) -> T
    ): List<T> {
        if (json.isNullOrBlank()) return emptyList()

        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    add(transform(array.getJSONObject(i)))
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private val SUBJECTS_KEY =
            stringPreferencesKey("subjects_v2")

        private val LESSONS_KEY =
            stringPreferencesKey("lessons_v2")

        private val BELLS_KEY =
            stringPreferencesKey("bells_v2")

        private val SCAN_RULES_KEY =
            stringPreferencesKey("scan_rules_v1")

        private val TEMPORARY_KEY =
            stringPreferencesKey("temporary_schedules_v1")

        private val LEGACY_KEY =
            stringPreferencesKey("lessons_json")

        private val SCHEMA_KEY =
            intPreferencesKey("schema_version")
    }

    private suspend fun updateWidget() {
        runCatching {
            ScheduleWidget().updateAll(appContext)
            scheduleNextBellRefresh(appContext)
        }.onFailure {
            Log.e("ScheduleRepository", "Не удалось обновить виджет", it)
        }
    }
}
