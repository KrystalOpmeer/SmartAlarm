package com.smartalarm.core.alarm.scheduler

import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.domain.AlarmId
import java.time.Instant

/** What the OS reports as the next alarm clock (any app's), for the self-check (task 1.10). */
data class SystemAlarmClock(val triggerAt: Instant, val creatorPackage: String?)

/**
 * Arms and cancels OS alarm clocks (D4 module 9). Each alarm has two OS slots: its next deadline and its pending
 * snooze, so a snooze never displaces tomorrow's deadline. Arming a slot again replaces it.
 */
interface AlarmScheduler {
    /** @throws SecurityException if the app may not schedule exact alarms. */
    fun armDeadline(context: RingContext)

    /** @throws SecurityException if the app may not schedule exact alarms. */
    fun armSnooze(context: RingContext)

    /** Only for the user's disable, edit and delete paths (rule 1). */
    fun cancelDeadline(alarmId: AlarmId)
    fun cancelSnooze(alarmId: AlarmId)
    fun canScheduleExactAlarms(): Boolean
    fun nextSystemAlarmClock(): SystemAlarmClock?
}
