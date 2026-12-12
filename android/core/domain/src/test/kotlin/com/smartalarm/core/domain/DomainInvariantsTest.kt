package com.smartalarm.core.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainInvariantsTest {

    private val daily = Schedule(WallTime(7, 0), RepeatDays.EVERY_DAY)

    @Test(expected = IllegalArgumentException::class)
    fun hourOutOfRange() {
        WallTime(24, 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun minuteOutOfRange() {
        WallTime(7, 60)
    }

    @Test(expected = IllegalArgumentException::class)
    fun maskOutOfRange() {
        RepeatDays(128)
    }

    @Test(expected = IllegalArgumentException::class)
    fun snoozeTooLong() {
        SnoozePolicy(lengthMinutes = 31, maxCount = 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun labelTooLong() {
        Alarm(label = "x".repeat(Alarm.MAX_LABEL_LENGTH + 1), schedule = daily)
    }

    @Test
    fun repeatDaysRoundTrip() {
        val days = RepeatDays.of(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)
        assertEquals(0b100_0001, days.mask)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), days.days())
        assertTrue(DayOfWeek.SUNDAY in days)
        assertFalse(DayOfWeek.TUESDAY in days)
        assertEquals(RepeatDays.of(DayOfWeek.SUNDAY), days.with(DayOfWeek.MONDAY, on = false))
        assertEquals(0b001_1111, RepeatDays.WEEKDAYS.mask)
    }

    @Test
    fun oneOffSwitchesOffAfterFiring() {
        val oneOff = Alarm(schedule = Schedule(WallTime(6, 30)))
        assertFalse(oneOff.afterFired().enabled)
        val repeating = Alarm(schedule = daily)
        assertTrue(repeating.afterFired().enabled)
    }

    @Test
    fun snoozeCountLimit() {
        val policy = SnoozePolicy(lengthMinutes = 5, maxCount = 2)
        assertTrue(policy.canSnooze(1))
        assertFalse(policy.canSnooze(2))
        assertFalse(SnoozePolicy(5, 0).canSnooze(0))
    }

    @Test
    fun occurrenceWindowStartsBeforeDeadline() {
        val alarm = Alarm(id = AlarmId(3), schedule = daily, smartWindow = SmartWindow.THIRTY)
        val now = Instant.parse("2027-01-04T00:00:00Z")
        val occurrence = AlarmOccurrence.next(alarm, now, ZoneId.of("UTC"))
        assertEquals(Instant.parse("2027-01-04T07:00:00Z"), occurrence.deadline)
        assertEquals(Instant.parse("2027-01-04T06:30:00Z"), occurrence.windowStart)
        assertEquals(OccurrenceState.SCHEDULED, occurrence.state)
    }

    @Test
    fun occurrenceWithoutWindow() {
        val occurrence = AlarmOccurrence.next(Alarm(schedule = daily), Instant.EPOCH, ZoneId.of("UTC"))
        assertNull(occurrence.windowStart)
    }

    @Test
    fun smartWindowLookup() {
        assertEquals(SmartWindow.TWENTY, SmartWindow.ofMinutes(20))
    }

    @Test(expected = IllegalArgumentException::class)
    fun smartWindowRejectsOtherLengths() {
        SmartWindow.ofMinutes(15)
    }
}
