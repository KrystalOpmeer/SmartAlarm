package com.smartalarm.core.alarm.usecase

import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.DeviceState
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.ringing.RingingController
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.data.ExecutionRepository
import com.smartalarm.core.data.mirror.AlarmMirror
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.TimeSource
import dagger.Lazy
import javax.inject.Inject

/**
 * Bookkeeping after the OS fired an alarm. Ringing has already started from the intent; this keeps the alarm's
 * chain alive by arming the next deadline before anything else (one-off alarms switch off instead).
 *
 * Before the first unlock the database cannot open, so the next deadline is computed from the device-protected
 * mirror and the database is reconciled at `BOOT_COMPLETED` (RescheduleAll). Database-backed dependencies are
 * [Lazy] in every ring-path use case, so building one never opens the database before unlock.
 */
class HandleFire @Inject constructor(
    private val repositoryLazy: Lazy<AlarmRepository>,
    private val executionsLazy: Lazy<ExecutionRepository>,
    private val scheduler: AlarmScheduler,
    private val armLazy: Lazy<ArmOccurrence>,
    private val mirror: AlarmMirror,
    private val device: DeviceState,
    private val time: TimeSource
) {
    suspend operator fun invoke(ring: RingContext) {
        val now = time.now()
        AlarmLog.event(
            "FIRE_${ring.kind.name}",
            "alarm" to ring.alarmId.value,
            "latencyMs" to (now.toEpochMilli() - ring.triggerAt.toEpochMilli())
        )
        if (!device.isUserUnlocked()) {
            armNextFromMirror(ring)
            return
        }
        val repository = repositoryLazy.get()
        if (ring.kind == ExecutionKind.DEADLINE) armNextFromDatabase(repository, ring)
        val occurrence = if (ring.occurrenceId != 0L) repository.occurrence(ring.occurrenceId) else null
        if (occurrence != null) {
            repository.updateOccurrence(occurrence.copy(state = OccurrenceState.RINGING))
            executionsLazy.get().recordFire(occurrence.id, ring.kind, ring.triggerAt, now, ring.snoozeCount)
        }
    }

    private suspend fun armNextFromDatabase(repository: AlarmRepository, ring: RingContext) {
        val alarm = repository.alarm(ring.alarmId) ?: return
        when {
            alarm.isOneOff -> repository.save(alarm.afterFired()) { null }
            alarm.enabled -> {
                val next = AlarmOccurrence.next(alarm, time.now(), time.zone())
                val stored = repository.replacePending(alarm.id, next, OccurrenceState.CANCELLED) ?: next
                armLazy.get()(alarm, stored)
            }
        }
    }

    private fun armNextFromMirror(ring: RingContext) {
        if (ring.kind != ExecutionKind.DEADLINE) return
        val alarm = mirror.read().firstOrNull { it.alarm.id == ring.alarmId }?.alarm ?: return
        if (!alarm.enabled || alarm.isOneOff) return
        val next = AlarmOccurrence.next(alarm, time.now(), time.zone())
        runCatching { scheduler.armDeadline(RingContext.deadline(alarm, next)) }
            .onFailure { AlarmLog.event("SCHEDULE_FAILED_LOCKED", "alarm" to alarm.id.value) }
    }
}

/** Snooze from the ringing screen or notification. Works before the first unlock (OS alarm from intent data). */
class HandleSnooze @Inject constructor(
    private val repository: Lazy<AlarmRepository>,
    private val scheduler: AlarmScheduler,
    private val ringing: RingingController,
    private val device: DeviceState,
    private val time: TimeSource,
    private val dismiss: HandleDismiss
) {
    suspend operator fun invoke(ring: RingContext) {
        if (!ring.canSnooze) {
            dismiss(ring)
            return
        }
        val until = time.now().plusSeconds(ring.snooze.lengthMinutes * SECONDS_PER_MINUTE)
        val snoozed = ring.copy(kind = ExecutionKind.SNOOZE, triggerAt = until, snoozeCount = ring.snoozeCount + 1)
        // Arm first, then stop ringing: if arming throws, the alarm keeps ringing.
        scheduler.armSnooze(snoozed)
        ringing.stop()
        AlarmLog.event("SNOOZE", "alarm" to ring.alarmId.value, "count" to snoozed.snoozeCount)
        if (device.isUserUnlocked() && ring.occurrenceId != 0L) {
            val repo = repository.get()
            repo.occurrence(ring.occurrenceId)?.let {
                repo.updateOccurrence(
                    it.copy(state = OccurrenceState.SNOOZED, snoozeUntil = until, snoozeCount = snoozed.snoozeCount)
                )
            }
        }
    }

    private companion object {
        const val SECONDS_PER_MINUTE = 60L
    }
}

/** Dismiss: stops ringing and any snooze of this occurrence. The next deadline stays armed (rule 1). */
class HandleDismiss @Inject constructor(
    private val repository: Lazy<AlarmRepository>,
    private val executions: Lazy<ExecutionRepository>,
    private val scheduler: AlarmScheduler,
    private val ringing: RingingController,
    private val device: DeviceState,
    private val time: TimeSource
) {
    suspend operator fun invoke(ring: RingContext) {
        ringing.stop()
        scheduler.cancelSnooze(ring.alarmId)
        AlarmLog.event("DISMISS", "alarm" to ring.alarmId.value)
        if (device.isUserUnlocked() && ring.occurrenceId != 0L) {
            val repo = repository.get()
            repo.occurrence(ring.occurrenceId)?.let {
                repo.updateOccurrence(it.copy(state = OccurrenceState.DISMISSED, snoozeUntil = null))
            }
            executions.get().recordDismiss(ring.occurrenceId, time.now())
        }
    }
}

/** Ringing ran to its time limit without a user action. The next deadline is already armed. */
class HandleRingTimeout @Inject constructor(
    private val repository: Lazy<AlarmRepository>,
    private val ringing: RingingController,
    private val device: DeviceState
) {
    suspend operator fun invoke(ring: RingContext) {
        ringing.stop()
        AlarmLog.event("RING_TIMEOUT", "alarm" to ring.alarmId.value)
        if (device.isUserUnlocked() && ring.occurrenceId != 0L) {
            val repo = repository.get()
            repo.occurrence(ring.occurrenceId)?.let { repo.updateOccurrence(it.copy(state = OccurrenceState.MISSED)) }
        }
    }
}
