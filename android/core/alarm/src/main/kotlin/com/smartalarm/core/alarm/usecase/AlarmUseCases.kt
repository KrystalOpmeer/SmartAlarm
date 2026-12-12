package com.smartalarm.core.alarm.usecase

import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.TimeSource
import javax.inject.Inject

data class SaveResult(val alarm: Alarm, val occurrence: AlarmOccurrence?, val armed: Boolean)

/**
 * Arms the deadline of a stored occurrence with the OS. On failure the occurrence is marked `SCHEDULE_FAILED`
 * (the UI shows a warning; the self-check and the next reschedule retry) and false is returned.
 */
@Suppress("SwallowedException") // the denial is recorded as SCHEDULE_FAILED and shown to the user
class ArmOccurrence @Inject constructor(
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler
) {
    suspend operator fun invoke(alarm: Alarm, occurrence: AlarmOccurrence): Boolean = try {
        scheduler.armDeadline(RingContext.deadline(alarm, occurrence))
        if (occurrence.state == OccurrenceState.SCHEDULE_FAILED) {
            repository.updateOccurrence(occurrence.copy(state = OccurrenceState.SCHEDULED))
        }
        true
    } catch (e: SecurityException) {
        AlarmLog.event("SCHEDULE_FAILED", "alarm" to alarm.id.value)
        repository.updateOccurrence(occurrence.copy(state = OccurrenceState.SCHEDULE_FAILED))
        false
    }
}

/**
 * Saves an alarm (create, edit, enable, disable). D6: the alarm row and its next occurrence commit in one
 * transaction; only after commit does the scheduler call the OS. Editing or disabling cancels this alarm's OS
 * alarms first: this is the user's disable path, the only place a deadline is cancelled (rule 1).
 */
class SaveAlarm @Inject constructor(
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val arm: ArmOccurrence,
    private val time: TimeSource
) {
    suspend operator fun invoke(alarm: Alarm): SaveResult {
        val now = time.now()
        val zone = time.zone()
        val (saved, occurrence) = repository.save(alarm) {
            if (it.enabled) AlarmOccurrence.next(it, now, zone) else null
        }
        scheduler.cancelSnooze(saved.id)
        if (occurrence == null) {
            scheduler.cancelDeadline(saved.id)
            return SaveResult(saved, null, armed = false)
        }
        return SaveResult(saved, occurrence, armed = arm(saved, occurrence))
    }
}

class SetAlarmEnabled @Inject constructor(private val repository: AlarmRepository, private val saveAlarm: SaveAlarm) {
    suspend operator fun invoke(id: AlarmId, enabled: Boolean): SaveResult? {
        val alarm = repository.alarm(id) ?: return null
        return saveAlarm(alarm.copy(enabled = enabled))
    }
}

/** Deletes an alarm and its OS alarms (the user's delete path). */
class DeleteAlarm @Inject constructor(private val repository: AlarmRepository, private val scheduler: AlarmScheduler) {
    suspend operator fun invoke(id: AlarmId) {
        scheduler.cancelDeadline(id)
        scheduler.cancelSnooze(id)
        repository.delete(id)
    }
}
