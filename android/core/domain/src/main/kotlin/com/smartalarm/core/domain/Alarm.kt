package com.smartalarm.core.domain

/** Stable identity of an alarm. Zero means "not saved yet". */
@JvmInline
value class AlarmId(val value: Long) {
    val isNew: Boolean get() = value == 0L

    companion object {
        val NEW = AlarmId(0L)
    }
}

/** Vibration while ringing (F1). */
enum class VibrationPattern { OFF, STANDARD, PULSE }

/** Smart window per alarm (F4). Unused until P2, stored from v1 so the schema does not change. */
enum class SmartWindow(val minutes: Int) {
    OFF(0),
    TEN(10),
    TWENTY(20),
    THIRTY(30)
    ;

    companion object {
        fun ofMinutes(minutes: Int): SmartWindow = entries.firstOrNull { it.minutes == minutes }
            ?: throw IllegalArgumentException("Unsupported smart window: $minutes min")
    }
}

/** Snooze length and maximum count (F3). */
data class SnoozePolicy(val lengthMinutes: Int, val maxCount: Int) {
    init {
        require(lengthMinutes in LENGTH_RANGE) { "Snooze length must be in $LENGTH_RANGE min" }
        require(maxCount in COUNT_RANGE) { "Snooze count must be in $COUNT_RANGE" }
    }

    fun canSnooze(snoozesSoFar: Int): Boolean = snoozesSoFar < maxCount

    companion object {
        val LENGTH_RANGE = 1..30
        val COUNT_RANGE = 0..10
        val DEFAULT = SnoozePolicy(lengthMinutes = 9, maxCount = 3)
    }
}

/**
 * An alarm as the user configured it (F1). Invariants are enforced here so every layer can trust the value.
 * It holds no health data.
 */
data class Alarm(
    val id: AlarmId = AlarmId.NEW,
    val label: String = "",
    val category: String? = null,
    val schedule: Schedule,
    val soundUri: String? = null,
    val vibration: VibrationPattern = VibrationPattern.STANDARD,
    val smartWindow: SmartWindow = SmartWindow.OFF,
    val enabled: Boolean = true,
    val snooze: SnoozePolicy = SnoozePolicy.DEFAULT
) {
    init {
        require(label.length <= MAX_LABEL_LENGTH) { "Label longer than $MAX_LABEL_LENGTH characters" }
        require(category == null || category.length <= MAX_LABEL_LENGTH) { "Category too long" }
    }

    val isOneOff: Boolean get() = schedule.repeat.isOneOff

    /** State after this alarm's deadline has fired: one-off alarms switch themselves off. */
    fun afterFired(): Alarm = if (isOneOff) copy(enabled = false) else this

    companion object {
        const val MAX_LABEL_LENGTH = 60
    }
}
