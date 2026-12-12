package com.smartalarm.core.domain

import java.time.Instant

/**
 * Life of one scheduled ring of an alarm (`alarm_occurrence.state`).
 * P1 subset; P2 adds the smart-wake states from D8.
 */
enum class OccurrenceState {
    /** Armed with the OS. */
    SCHEDULED,

    /** The OS call failed; the user sees a warning and the app retries. */
    SCHEDULE_FAILED,
    RINGING,
    SNOOZED,
    DISMISSED,

    /** Rang until the ringing timeout without a user action. */
    MISSED,

    /** The user disabled or deleted the alarm before it rang. */
    CANCELLED
    ;

    val isPending: Boolean get() = this == SCHEDULED || this == SCHEDULE_FAILED || this == SNOOZED
}

/** Why the phone rang (`alarm_execution.kind`). */
enum class ExecutionKind { EARLY, DEADLINE, SNOOZE }

data class AlarmOccurrence(
    val id: Long = 0,
    val alarmId: AlarmId,
    val deadline: Instant,
    /** Start of the smart window, or null when smart wake is off. */
    val windowStart: Instant?,
    val state: OccurrenceState,
    /** When a snooze re-ring is due, if the occurrence is snoozed. */
    val snoozeUntil: Instant? = null,
    val snoozeCount: Int = 0
) {
    init {
        require(windowStart == null || !windowStart.isAfter(deadline)) { "window must start before the deadline" }
        require(snoozeCount >= 0) { "negative snooze count" }
    }

    companion object {
        /** The next occurrence of [alarm] after [now] in [zone]. */
        fun next(alarm: Alarm, now: Instant, zone: java.time.ZoneId): AlarmOccurrence {
            val deadline = alarm.schedule.nextOccurrence(now, zone)
            val window = alarm.smartWindow.takeIf { it != SmartWindow.OFF }
                ?.let { deadline.minusSeconds(it.minutes * 60L) }
            return AlarmOccurrence(
                alarmId = alarm.id,
                deadline = deadline,
                windowStart = window,
                state = OccurrenceState.SCHEDULED
            )
        }
    }
}
