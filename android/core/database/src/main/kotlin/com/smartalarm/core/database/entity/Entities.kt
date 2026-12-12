package com.smartalarm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** `alarm` (D6). Columns hold primitives only; mapping to the domain lives in `core:data`. */
@Entity(tableName = "alarm", indices = [Index("enabled")])
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val category: String?,
    val hour: Int,
    val minute: Int,
    @ColumnInfo(name = "repeat_mask") val repeatMask: Int,
    @ColumnInfo(name = "sound_uri") val soundUri: String?,
    val vibration: String,
    @ColumnInfo(name = "smart_window_min") val smartWindowMin: Int,
    val enabled: Boolean,
    @ColumnInfo(name = "snooze_min") val snoozeMin: Int,
    @ColumnInfo(name = "snooze_max") val snoozeMax: Int
)

/** `alarm_occurrence` (D6), plus the snooze columns needed to re-arm a snooze after a reboot. */
@Entity(
    tableName = "alarm_occurrence",
    foreignKeys = [
        ForeignKey(
            entity = AlarmEntity::class,
            parentColumns = ["id"],
            childColumns = ["alarm_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("state", "deadline_utc"), Index("alarm_id")]
)
data class AlarmOccurrenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "alarm_id") val alarmId: Long,
    @ColumnInfo(name = "deadline_utc") val deadlineUtc: Long,
    @ColumnInfo(name = "window_start_utc") val windowStartUtc: Long?,
    @ColumnInfo(name = "os_request_code") val osRequestCode: Int,
    val state: String,
    @ColumnInfo(name = "snooze_until_utc") val snoozeUntilUtc: Long?,
    @ColumnInfo(name = "snooze_count") val snoozeCount: Int
)

/**
 * `alarm_execution` (D6). No foreign key: executions are kept 365 days, occurrences only 30.
 * Holds timing only, no health data.
 */
@Entity(tableName = "alarm_execution", indices = [Index("fired_at"), Index("occurrence_id")])
data class AlarmExecutionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "occurrence_id") val occurrenceId: Long,
    @ColumnInfo(name = "fired_at") val firedAt: Long,
    val kind: String,
    @ColumnInfo(name = "dismissed_at") val dismissedAt: Long?,
    @ColumnInfo(name = "snooze_count") val snoozeCount: Int,
    @ColumnInfo(name = "latency_ms") val latencyMs: Long
)

/** `user_prefs` (D6). */
@Entity(tableName = "user_prefs")
data class UserPrefEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "value_json") val valueJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
