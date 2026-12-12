package com.smartalarm.core.alarm.usecase

import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.data.mirror.AlarmMirror
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.TimeSource
import javax.inject.Inject

/**
 * Re-arms alarms before the first unlock (`LOCKED_BOOT_COMPLETED`, or a clock change while locked) from the
 * device-protected mirror only. The database is reconciled later by [RescheduleAll] at `BOOT_COMPLETED`.
 */
class RearmFromMirror @Inject constructor(
    private val mirror: AlarmMirror,
    private val scheduler: AlarmScheduler,
    private val time: TimeSource
) {
    operator fun invoke(): Int {
        val now = time.now()
        var armed = 0
        for ((alarm, snoozeUntil) in mirror.read()) {
            val snoozed = snoozeUntil?.takeIf { it.isAfter(now) }
            runCatching {
                if (alarm.enabled) {
                    scheduler.armDeadline(RingContext.deadline(alarm, AlarmOccurrence.next(alarm, now, time.zone())))
                    armed++
                }
                if (snoozed != null) {
                    val base = RingContext.deadline(alarm, AlarmOccurrence.next(alarm, now, time.zone()))
                    scheduler.armSnooze(base.copy(kind = ExecutionKind.SNOOZE, triggerAt = snoozed))
                }
            }.onFailure { AlarmLog.event("SCHEDULE_FAILED_LOCKED", "alarm" to alarm.id.value) }
        }
        AlarmLog.event("REARM_FROM_MIRROR", "armed" to armed)
        return armed
    }
}
