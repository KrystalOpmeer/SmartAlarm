package com.smartalarm.core.alarm

import android.content.Intent
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.SnoozePolicy
import com.smartalarm.core.domain.VibrationPattern
import java.time.Instant

/**
 * Everything needed to ring, snooze and dismiss, carried in the alarm's intent. Ringing never reads the database
 * on its critical path (D9), and it works before the first unlock, when the encrypted database cannot open.
 */
data class RingContext(
    val alarmId: AlarmId,
    /** Database occurrence id, or 0 when armed before unlock without a database row. */
    val occurrenceId: Long,
    val kind: ExecutionKind,
    val triggerAt: Instant,
    val label: String,
    val soundUri: String?,
    val vibration: VibrationPattern,
    val snooze: SnoozePolicy,
    val snoozeCount: Int
) {
    val canSnooze: Boolean get() = snooze.canSnooze(snoozeCount)

    fun writeTo(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_ALARM_ID, alarmId.value)
        putExtra(EXTRA_OCCURRENCE_ID, occurrenceId)
        putExtra(EXTRA_KIND, kind.name)
        putExtra(EXTRA_TRIGGER_AT, triggerAt.toEpochMilli())
        putExtra(EXTRA_LABEL, label)
        putExtra(EXTRA_SOUND_URI, soundUri)
        putExtra(EXTRA_VIBRATION, vibration.name)
        putExtra(EXTRA_SNOOZE_MIN, snooze.lengthMinutes)
        putExtra(EXTRA_SNOOZE_MAX, snooze.maxCount)
        putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
    }

    companion object {
        private const val PREFIX = "com.smartalarm.extra."
        const val EXTRA_ALARM_ID = PREFIX + "ALARM_ID"
        const val EXTRA_OCCURRENCE_ID = PREFIX + "OCCURRENCE_ID"
        const val EXTRA_KIND = PREFIX + "KIND"
        const val EXTRA_TRIGGER_AT = PREFIX + "TRIGGER_AT"
        const val EXTRA_LABEL = PREFIX + "LABEL"
        const val EXTRA_SOUND_URI = PREFIX + "SOUND_URI"
        const val EXTRA_VIBRATION = PREFIX + "VIBRATION"
        const val EXTRA_SNOOZE_MIN = PREFIX + "SNOOZE_MIN"
        const val EXTRA_SNOOZE_MAX = PREFIX + "SNOOZE_MAX"
        const val EXTRA_SNOOZE_COUNT = PREFIX + "SNOOZE_COUNT"

        /** Reads a context from [intent]; null if the intent is not one of ours (never throws). */
        fun from(intent: Intent?): RingContext? {
            if (intent == null || !intent.hasExtra(EXTRA_ALARM_ID)) return null
            return runCatching {
                RingContext(
                    alarmId = AlarmId(intent.getLongExtra(EXTRA_ALARM_ID, 0)),
                    occurrenceId = intent.getLongExtra(EXTRA_OCCURRENCE_ID, 0),
                    kind = ExecutionKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: ExecutionKind.DEADLINE.name),
                    triggerAt = Instant.ofEpochMilli(intent.getLongExtra(EXTRA_TRIGGER_AT, 0)),
                    label = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
                    soundUri = intent.getStringExtra(EXTRA_SOUND_URI),
                    vibration = VibrationPattern.valueOf(
                        intent.getStringExtra(EXTRA_VIBRATION) ?: VibrationPattern.STANDARD.name
                    ),
                    snooze = SnoozePolicy(
                        intent.getIntExtra(EXTRA_SNOOZE_MIN, SnoozePolicy.DEFAULT.lengthMinutes),
                        intent.getIntExtra(EXTRA_SNOOZE_MAX, SnoozePolicy.DEFAULT.maxCount)
                    ),
                    snoozeCount = intent.getIntExtra(EXTRA_SNOOZE_COUNT, 0)
                )
            }.getOrNull()
        }

        fun deadline(alarm: Alarm, occurrence: AlarmOccurrence): RingContext = RingContext(
            alarmId = alarm.id,
            occurrenceId = occurrence.id,
            kind = ExecutionKind.DEADLINE,
            triggerAt = occurrence.deadline,
            label = alarm.label,
            soundUri = alarm.soundUri,
            vibration = alarm.vibration,
            snooze = alarm.snooze,
            snoozeCount = occurrence.snoozeCount
        )
    }
}
