package com.smartalarm.core.data.mirror

import android.content.Context
import android.util.AtomicFile
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.SmartWindow
import com.smartalarm.core.domain.SnoozePolicy
import com.smartalarm.core.domain.VibrationPattern
import com.smartalarm.core.domain.WallTime
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** One alarm in the mirror. Alarm settings only: no health data, ever. */
@Serializable
data class MirrorAlarm(
    val id: Long,
    val label: String,
    val category: String? = null,
    val hour: Int,
    val minute: Int,
    val repeatMask: Int,
    val soundUri: String? = null,
    val vibration: String,
    val smartWindowMin: Int,
    val enabled: Boolean,
    val snoozeMin: Int,
    val snoozeMax: Int,
    /** A pending snooze re-ring, so a reboot during snooze still rings. */
    val snoozeUntilUtc: Long? = null
)

@Serializable
data class MirrorFile(val version: Int = VERSION, val alarms: List<MirrorAlarm>) {
    companion object {
        const val VERSION = 1
    }
}

/** An alarm restored from the mirror, with its pending snooze if any. */
data class MirroredAlarm(val alarm: Alarm, val snoozeUntil: Instant?)

/**
 * Small JSON copy of the `alarm` table (D6, D10), in device-protected storage so it is readable at
 * `LOCKED_BOOT_COMPLETED`, before the user unlocks and before the encrypted database can open. It is also the
 * source for rebuilding the `alarm` table if the database is lost or corrupt.
 */
@Singleton
class AlarmMirror internal constructor(private val file: AtomicFile) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(mirrorFile(context))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun write(alarms: List<Alarm>, snoozes: Map<AlarmId, Instant?>) {
        val content = MirrorFile(alarms = alarms.map { it.toMirror(snoozes[it.id]) })
        val bytes = json.encodeToString(MirrorFile.serializer(), content).toByteArray(Charsets.UTF_8)
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    /** Alarms from the mirror; empty if it is missing or unreadable (never throws). */
    @Synchronized
    fun read(): List<MirroredAlarm> {
        val bytes = try {
            file.readFully()
        } catch (_: IOException) {
            return emptyList()
        }
        val parsed = try {
            json.decodeFromString(MirrorFile.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (_: SerializationException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return parsed.alarms.mapNotNull { m ->
            runCatching { MirroredAlarm(m.toDomain(), m.snoozeUntilUtc?.let(Instant::ofEpochMilli)) }.getOrNull()
        }
    }

    @Synchronized
    fun delete() {
        file.delete()
    }

    companion object {
        const val FILE_NAME = "alarm-mirror.json"

        /** For tests and tools: a mirror at an explicit file. */
        fun forFile(file: AtomicFile): AlarmMirror = AlarmMirror(file)

        fun mirrorFile(context: Context): AtomicFile =
            AtomicFile(File(context.createDeviceProtectedStorageContext().filesDir, FILE_NAME))
    }
}

private fun Alarm.toMirror(snoozeUntil: Instant?) = MirrorAlarm(
    id = id.value,
    label = label,
    category = category,
    hour = schedule.time.hour,
    minute = schedule.time.minute,
    repeatMask = schedule.repeat.mask,
    soundUri = soundUri,
    vibration = vibration.name,
    smartWindowMin = smartWindow.minutes,
    enabled = enabled,
    snoozeMin = snooze.lengthMinutes,
    snoozeMax = snooze.maxCount,
    snoozeUntilUtc = snoozeUntil?.toEpochMilli()
)

private fun MirrorAlarm.toDomain() = Alarm(
    id = AlarmId(id),
    label = label,
    category = category,
    schedule = Schedule(WallTime(hour, minute), RepeatDays(repeatMask)),
    soundUri = soundUri,
    vibration = runCatching { VibrationPattern.valueOf(vibration) }.getOrDefault(VibrationPattern.STANDARD),
    smartWindow = runCatching { SmartWindow.ofMinutes(smartWindowMin) }.getOrDefault(SmartWindow.OFF),
    enabled = enabled,
    snooze = SnoozePolicy(snoozeMin, snoozeMax)
)
