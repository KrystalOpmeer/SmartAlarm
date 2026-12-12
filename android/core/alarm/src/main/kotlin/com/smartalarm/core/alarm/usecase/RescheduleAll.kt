package com.smartalarm.core.alarm.usecase

import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.data.mirror.MirrorRestorer
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.TimeSource
import java.time.Instant
import javax.inject.Inject

enum class RescheduleReason {
    BOOT,
    TIME_SET,
    TIME_ZONE,
    PACKAGE_REPLACED,
    EXACT_ALARM_PERMISSION,
    APP_START,
    SELF_CHECK
}

data class RescheduleReport(
    val armed: Int,
    val failed: Int,
    val missed: Int,
    val snoozesRearmed: Int,
    val restoredFromMirror: Int
)

/**
 * Re-arms every enabled alarm from the database (D10 "Alarm guarantees"): after boot, a clock or time-zone change,
 * an app update, an exact-alarm permission change, at app start and from the self-check. Idempotent: arming a slot
 * again replaces it.
 *
 * - Next deadlines are recomputed in the current zone (wall-clock semantics). A changed deadline supersedes the
 *   stored one.
 * - A deadline that passed while nothing could ring (phone off) is marked `MISSED`. One-off alarms then switch off.
 * - Active snoozes are re-armed if still in the future, else marked `MISSED`.
 */
class RescheduleAll @Inject constructor(
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val arm: ArmOccurrence,
    private val restorer: MirrorRestorer,
    private val time: TimeSource
) {
    suspend operator fun invoke(reason: RescheduleReason): RescheduleReport {
        val restored = restorer.restoreIfDatabaseEmpty()
        val now = time.now()
        val tally = Tally()
        val pending = repository.pendingOccurrences().groupBy { it.alarmId }
        for (alarm in repository.alarms()) {
            val occurrences = pending[alarm.id].orEmpty()
            reconcileSnooze(alarm, occurrences.firstOrNull { it.state == OccurrenceState.SNOOZED }, now, tally)
            reconcileDeadline(alarm, occurrences.lastOrNull { it.state != OccurrenceState.SNOOZED }, now, tally)
        }
        AlarmLog.event(
            "RESCHEDULE_${reason.name}",
            "armed" to tally.armed,
            "failed" to tally.failed,
            "missed" to tally.missed,
            "snoozes" to tally.snoozes,
            "restored" to restored
        )
        return RescheduleReport(tally.armed, tally.failed, tally.missed, tally.snoozes, restored)
    }

    /** Snoozes belong to an occurrence that already rang: re-arm if still ahead, else it was missed. */
    private suspend fun reconcileSnooze(alarm: Alarm, snooze: AlarmOccurrence?, now: Instant, tally: Tally) {
        if (snooze == null) return
        val until = snooze.snoozeUntil
        if (until == null || !until.isAfter(now)) {
            repository.updateOccurrence(snooze.copy(state = OccurrenceState.MISSED))
            tally.missed++
            return
        }
        runCatching {
            scheduler.armSnooze(
                RingContext.deadline(alarm, snooze).copy(kind = ExecutionKind.SNOOZE, triggerAt = until)
            )
        }.onSuccess { tally.snoozes++ }.onFailure { tally.failed++ }
    }

    private suspend fun reconcileDeadline(alarm: Alarm, current: AlarmOccurrence?, now: Instant, tally: Tally) {
        if (!alarm.enabled) {
            scheduler.cancelDeadline(alarm.id) // the user switched it off
            return
        }
        val passed = current != null && !current.deadline.isAfter(now)
        if (passed) tally.missed++
        if (passed && alarm.isOneOff) {
            // The one-off's only ring is over (rang before unlock, or the phone was off): switch it off.
            repository.replacePending(alarm.id, null, OccurrenceState.MISSED)
            repository.save(alarm.afterFired()) { null }
            scheduler.cancelDeadline(alarm.id)
            return
        }
        val expected = AlarmOccurrence.next(alarm, now, time.zone())
        val target = if (current != null && !passed && current.deadline == expected.deadline) {
            current
        } else {
            val superseded = if (passed) OccurrenceState.MISSED else OccurrenceState.CANCELLED
            repository.replacePending(alarm.id, expected, superseded) ?: expected
        }
        if (arm(alarm, target)) tally.armed++ else tally.failed++
    }

    private class Tally {
        var armed = 0
        var failed = 0
        var missed = 0
        var snoozes = 0
    }
}
