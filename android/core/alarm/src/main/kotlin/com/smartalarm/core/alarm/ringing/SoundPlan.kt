package com.smartalarm.core.alarm.ringing

/**
 * Which sounds to try, in order (D10: "If the ringtone fails to load, ring with the default system alarm sound
 * plus maximum vibration"). Pure, so the fallback order is unit-tested.
 */
data class SoundPlan(val candidates: List<String>, val vibrateAtMaxIfFallback: Boolean = true) {
    companion object {
        fun of(customUri: String?, defaultAlarmUri: String?): SoundPlan =
            SoundPlan(listOfNotNull(customUri?.takeIf { it.isNotBlank() }, defaultAlarmUri).distinct())

        /** Volume ramp: from [START] to full over [RAMP_MILLIS], in [STEPS] steps. */
        const val START = 0.1f
        const val RAMP_MILLIS = 30_000L
        const val STEPS = 30

        fun volumeAt(step: Int): Float = (START + (1f - START) * step.coerceIn(0, STEPS) / STEPS).coerceAtMost(1f)
    }
}

/** Outcome of starting sound, for the vibration policy and reason-code logs. */
enum class SoundOutcome { CUSTOM, DEFAULT_FALLBACK, NONE }
