package com.smartalarm.core.data.export

import com.smartalarm.core.data.toDomain
import com.smartalarm.core.database.dao.AlarmDao
import com.smartalarm.core.database.dao.ExecutionDao
import com.smartalarm.core.database.dao.OccurrenceDao
import com.smartalarm.core.database.dao.UserPrefDao
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
private data class ExportAlarm(
    val id: Long,
    val label: String,
    val category: String?,
    val time: String,
    val repeatDays: List<String>,
    val soundUri: String?,
    val vibration: String,
    val smartWindowMinutes: Int,
    val enabled: Boolean,
    val snoozeMinutes: Int,
    val snoozeMax: Int
)

@Serializable
private data class ExportPref(val key: String, val valueJson: String, val updatedAtUtc: String)

@Serializable
private data class ExportManifest(val format: Int, val exportedAtUtc: String, val files: List<String>)

/**
 * "Export my data" (F10, task 1.11): a ZIP with JSON and CSV. P1 holds alarms, occurrences, executions and
 * preferences. Sessions, decisions and feedback join the export when their tables arrive (P2).
 */
class DataExporter @Inject constructor(
    private val alarmDao: AlarmDao,
    private val occurrenceDao: OccurrenceDao,
    private val executionDao: ExecutionDao,
    private val prefDao: UserPrefDao
) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun writeZip(out: OutputStream, now: Instant) {
        val files = linkedMapOf(
            "alarms.json" to alarmsJson(),
            "preferences.json" to preferencesJson(),
            "alarm_occurrences.csv" to occurrencesCsv(),
            "alarm_executions.csv" to executionsCsv()
        )
        val manifest = json.encodeToString(
            ExportManifest.serializer(),
            ExportManifest(format = 1, exportedAtUtc = now.toString(), files = files.keys.toList())
        )
        ZipOutputStream(out).use { zip ->
            (files + ("manifest.json" to manifest)).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    private suspend fun alarmsJson(): String {
        val alarms = alarmDao.getAll().map { it.toDomain() }.map { a ->
            ExportAlarm(
                id = a.id.value,
                label = a.label,
                category = a.category,
                time = "%02d:%02d".format(a.schedule.time.hour, a.schedule.time.minute),
                repeatDays = a.schedule.repeat.days().map { it.name },
                soundUri = a.soundUri,
                vibration = a.vibration.name,
                smartWindowMinutes = a.smartWindow.minutes,
                enabled = a.enabled,
                snoozeMinutes = a.snooze.lengthMinutes,
                snoozeMax = a.snooze.maxCount
            )
        }
        return json.encodeToString(ListSerializer(ExportAlarm.serializer()), alarms)
    }

    private suspend fun preferencesJson(): String {
        val prefs = prefDao.getAll().map {
            ExportPref(it.key, it.valueJson, Instant.ofEpochMilli(it.updatedAt).toString())
        }
        return json.encodeToString(ListSerializer(ExportPref.serializer()), prefs)
    }

    private suspend fun occurrencesCsv(): String = csv(
        listOf("id", "alarm_id", "deadline_utc", "window_start_utc", "state", "snooze_until_utc", "snooze_count"),
        occurrenceDao.getAll().map {
            listOf(
                it.id.toString(),
                it.alarmId.toString(),
                iso(it.deadlineUtc),
                iso(it.windowStartUtc),
                it.state,
                iso(it.snoozeUntilUtc),
                it.snoozeCount.toString()
            )
        }
    )

    private suspend fun executionsCsv(): String = csv(
        listOf("id", "occurrence_id", "fired_at_utc", "kind", "dismissed_at_utc", "snooze_count", "latency_ms"),
        executionDao.getAll().map {
            listOf(
                it.id.toString(),
                it.occurrenceId.toString(),
                iso(it.firedAt),
                it.kind,
                iso(it.dismissedAt),
                it.snoozeCount.toString(),
                it.latencyMs.toString()
            )
        }
    )

    private fun iso(millis: Long?): String = millis?.let { Instant.ofEpochMilli(it).toString() } ?: ""

    companion object {
        const val MIME_TYPE = "application/zip"

        /** RFC 4180 CSV: fields with comma, quote or newline are quoted, quotes doubled. */
        fun csv(header: List<String>, rows: List<List<String>>): String = buildString {
            (listOf(header) + rows).forEach { row ->
                append(row.joinToString(",") { field -> escape(field) })
                append("\r\n")
            }
        }

        private val CSV_SPECIAL = setOf(',', '"', '\n', '\r')

        private fun escape(field: String): String = if (field.any { it in CSV_SPECIAL }) {
            "\"" + field.replace("\"", "\"\"") + "\""
        } else {
            field
        }
    }
}
