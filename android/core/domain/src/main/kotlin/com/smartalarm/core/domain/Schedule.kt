package com.smartalarm.core.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** A wall-clock time of day, minute precision. The alarm rings at second 0. */
data class WallTime(val hour: Int, val minute: Int) {
    init {
        require(hour in 0..23) { "hour out of range: $hour" }
        require(minute in 0..59) { "minute out of range: $minute" }
    }

    fun toLocalTime(): LocalTime = LocalTime.of(hour, minute)
}

/**
 * The set of ISO weekdays an alarm repeats on, as a bit mask (bit 0 = Monday … bit 6 = Sunday).
 * An empty set means a one-off alarm. The same mask is stored in the `alarm.repeat_mask` column.
 */
@JvmInline
value class RepeatDays(val mask: Int) {
    init {
        require(mask in 0..ALL_BITS) { "invalid repeat mask: $mask" }
    }

    val isOneOff: Boolean get() = mask == 0

    operator fun contains(day: DayOfWeek): Boolean = mask and bit(day) != 0

    fun days(): Set<DayOfWeek> = DayOfWeek.entries.filterTo(LinkedHashSet()) { it in this }

    fun with(day: DayOfWeek, on: Boolean): RepeatDays =
        RepeatDays(if (on) mask or bit(day) else mask and bit(day).inv())

    companion object {
        private const val ALL_BITS = 0b111_1111
        val NONE = RepeatDays(0)
        val EVERY_DAY = RepeatDays(ALL_BITS)
        val WEEKDAYS =
            of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

        fun of(vararg days: DayOfWeek): RepeatDays = of(days.toSet())

        fun of(days: Set<DayOfWeek>): RepeatDays = RepeatDays(days.fold(0) { acc, d -> acc or bit(d) })

        private fun bit(day: DayOfWeek): Int = 1 shl (day.value - 1)
    }
}

/**
 * When an alarm rings. Rules are specified in `shared-spec/recurrence-cases.json` and must match iOS exactly:
 *
 * - the result is the earliest instant strictly after `now`;
 * - candidate dates are local dates in `zone`, from the local date of `now` onwards;
 * - a wall time inside a DST gap rings at the instant the gap ends;
 * - a wall time inside a DST overlap rings at the earlier instant only.
 */
data class Schedule(val time: WallTime, val repeat: RepeatDays = RepeatDays.NONE) {

    fun nextOccurrence(now: Instant, zone: ZoneId): Instant {
        val today = LocalDate.ofInstant(now, zone)
        for (offset in 0L..SEARCH_DAYS) {
            val date = today.plusDays(offset)
            if (!repeat.isOneOff && date.dayOfWeek !in repeat) continue
            val candidate = resolve(LocalDateTime.of(date, time.toLocalTime()), zone)
            if (candidate.isAfter(now)) return candidate
        }
        // Unreachable: within 8 days every non-empty weekday set matches a date after `now`.
        error("no occurrence within $SEARCH_DAYS days")
    }

    private companion object {
        const val SEARCH_DAYS = 8L

        fun resolve(local: LocalDateTime, zone: ZoneId): Instant {
            val rules = zone.rules
            val offsets = rules.getValidOffsets(local)
            return when {
                // Gap: the wall time does not exist. Ring when the gap ends.
                offsets.isEmpty() -> rules.getTransition(local).instant
                // Normal (one offset) or overlap (two): the first listed offset is the earlier instant.
                else -> local.toInstant(offsets.first())
            }
        }
    }
}
