package com.smartalarm.core.data

import com.smartalarm.core.database.entity.AlarmEntity
import com.smartalarm.core.database.entity.AlarmOccurrenceEntity
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.SmartWindow
import com.smartalarm.core.domain.SnoozePolicy
import com.smartalarm.core.domain.VibrationPattern
import com.smartalarm.core.domain.WallTime
import java.time.Instant

internal fun AlarmEntity.toDomain(): Alarm = Alarm(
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

internal fun Alarm.toEntity(): AlarmEntity = AlarmEntity(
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
    snoozeMax = snooze.maxCount
)

internal fun AlarmOccurrenceEntity.toDomain(): AlarmOccurrence = AlarmOccurrence(
    id = id,
    alarmId = AlarmId(alarmId),
    deadline = Instant.ofEpochMilli(deadlineUtc),
    windowStart = windowStartUtc?.let(Instant::ofEpochMilli),
    state = OccurrenceState.valueOf(state),
    snoozeUntil = snoozeUntilUtc?.let(Instant::ofEpochMilli),
    snoozeCount = snoozeCount
)

internal fun AlarmOccurrence.toEntity(): AlarmOccurrenceEntity = AlarmOccurrenceEntity(
    id = id,
    alarmId = alarmId.value,
    deadlineUtc = deadline.toEpochMilli(),
    windowStartUtc = windowStart?.toEpochMilli(),
    osRequestCode = requestCodeFor(alarmId),
    state = state.name,
    snoozeUntilUtc = snoozeUntil?.toEpochMilli(),
    snoozeCount = snoozeCount
)

/** One OS alarm slot per alarm: re-arming replaces the previous PendingIntent instead of adding a second one. */
fun requestCodeFor(alarmId: AlarmId): Int = alarmId.value.toInt()

/** Every state that still has an OS alarm behind it. Saving an alarm supersedes all of them. */
internal val PENDING_STATES = OccurrenceState.entries.filter { it.isPending }.map { it.name }

/** States of a deadline that has not rung yet. Arming the next deadline supersedes only these, never a snooze. */
internal val DEADLINE_PENDING_STATES = listOf(OccurrenceState.SCHEDULED.name, OccurrenceState.SCHEDULE_FAILED.name)
