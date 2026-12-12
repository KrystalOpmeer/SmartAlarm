package com.smartalarm.core.alarm

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.alarm.usecase.ArmOccurrence
import com.smartalarm.core.alarm.usecase.HandleFire
import com.smartalarm.core.alarm.usecase.RescheduleReason
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.data.ExecutionRepository
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.SnoozePolicy
import com.smartalarm.core.domain.WallTime
import com.smartalarm.core.testing.TestAlarmGraph
import dagger.Lazy
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The alarm path end to end on the real use cases and an in-memory database, with the OS scheduler faked
 * (tasks 1.5, 1.6). Times: 2027-01-04 is a Monday; 00:00Z is 05:30 in Kolkata.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AlarmPathTest {
    private val start = Instant.parse("2027-01-04T00:00:00Z")
    private val g = TestAlarmGraph(ApplicationProvider.getApplicationContext(), start)
    private val scheduler = g.fakeScheduler
    private val daily = Alarm(
        label = "Work",
        schedule = Schedule(WallTime(7, 0), RepeatDays.EVERY_DAY),
        snooze = SnoozePolicy(lengthMinutes = 9, maxCount = 2)
    )
    private val today0700 = Instant.parse("2027-01-04T01:30:00Z")
    private val tomorrow0700 = Instant.parse("2027-01-05T01:30:00Z")

    @After
    fun close() = g.close()

    private suspend fun fireDeadline(id: AlarmId): RingContext {
        val ring = scheduler.deadlines.getValue(id)
        g.time.now = ring.triggerAt
        g.ringing.start(ring) // what AlarmFireReceiver does before bookkeeping
        g.handleFire(ring)
        return ring
    }

    @Test
    fun createRepeatingAlarmArmsNextDeadline() = runTest {
        val result = g.saveAlarm(daily)
        assertTrue(result.armed)
        val armed = scheduler.deadlines.getValue(result.alarm.id)
        assertEquals(today0700, armed.triggerAt)
        assertEquals(result.occurrence!!.id, armed.occurrenceId)
        assertEquals(ExecutionKind.DEADLINE, armed.kind)
    }

    @Test
    fun firingArmsTomorrowBeforeAnythingElseAndRecordsExecution() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val ring = fireDeadline(id)
        assertTrue(g.ringing.isRinging)
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(id).triggerAt)
        assertEquals(OccurrenceState.RINGING, g.repository.occurrence(ring.occurrenceId)!!.state)
        assertNotNull(g.database.executionDao().latestFor(ring.occurrenceId))
    }

    @Test
    fun snoozeThenDismiss() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val ring = fireDeadline(id)

        g.time.advanceSeconds(20)
        g.handleSnooze(ring)
        val snooze = scheduler.snoozes.getValue(id)
        assertEquals(g.time.now.plusSeconds(9 * 60), snooze.triggerAt)
        assertEquals(1, snooze.snoozeCount)
        assertFalse(g.ringing.isRinging)
        assertEquals(OccurrenceState.SNOOZED, g.repository.occurrence(ring.occurrenceId)!!.state)
        // Snooze never displaces tomorrow's deadline.
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(id).triggerAt)

        g.time.now = snooze.triggerAt
        g.ringing.start(snooze)
        g.handleFire(snooze)
        g.handleDismiss(snooze)
        assertFalse(g.ringing.isRinging)
        assertNull(scheduler.snoozes[id])
        assertEquals(OccurrenceState.DISMISSED, g.repository.occurrence(ring.occurrenceId)!!.state)
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(id).triggerAt)
        assertNotNull(g.database.executionDao().latestFor(ring.occurrenceId)!!.dismissedAt)
    }

    @Test
    fun snoozeLimitDismissesInstead() = runTest {
        val id = g.saveAlarm(daily.copy(snooze = SnoozePolicy(5, 0))).alarm.id
        val ring = fireDeadline(id)
        assertFalse(ring.canSnooze)
        g.handleSnooze(ring)
        assertNull(scheduler.snoozes[id])
        assertEquals(OccurrenceState.DISMISSED, g.repository.occurrence(ring.occurrenceId)!!.state)
    }

    @Test
    fun oneOffSwitchesOffAfterFiring() = runTest {
        val id = g.saveAlarm(daily.copy(schedule = Schedule(WallTime(7, 0)))).alarm.id
        fireDeadline(id)
        assertFalse(g.repository.alarm(id)!!.enabled)
        assertNull(g.repository.pendingDeadline(id))
    }

    @Test
    fun ringTimeoutMarksMissedAndKeepsTomorrow() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val ring = fireDeadline(id)
        g.handleTimeout(ring)
        assertFalse(g.ringing.isRinging)
        assertEquals(OccurrenceState.MISSED, g.repository.occurrence(ring.occurrenceId)!!.state)
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(id).triggerAt)
    }

    @Test
    fun disableCancelsAndEnableReArms() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        g.setEnabled(id, false)
        assertNull(scheduler.deadlines[id])
        g.setEnabled(id, true)
        assertEquals(today0700, scheduler.deadlines.getValue(id).triggerAt)
        g.deleteAlarm(id)
        assertNull(scheduler.deadlines[id])
        assertNull(g.repository.alarm(id))
    }

    @Test
    fun rebootReArmsEveryEnabledAlarmAndFutureSnooze() = runTest {
        val a = g.saveAlarm(daily).alarm.id
        val b = g.saveAlarm(
            daily.copy(label = "Gym", schedule = Schedule(WallTime(6, 0), RepeatDays.WEEKDAYS))
        ).alarm.id
        val off = g.saveAlarm(daily.copy(label = "Off", enabled = false)).alarm.id
        val ring = fireDeadline(a)
        g.handleSnooze(ring)
        val snoozeAt = scheduler.snoozes.getValue(a).triggerAt

        scheduler.clear() // the OS drops every alarm on reboot
        g.time.advanceSeconds(60)
        val report = g.rescheduleAll(RescheduleReason.BOOT)

        assertEquals(2, report.armed)
        assertEquals(1, report.snoozesRearmed)
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(a).triggerAt)
        assertNotNull(scheduler.deadlines[b])
        assertNull(scheduler.deadlines[off])
        assertEquals(snoozeAt, scheduler.snoozes.getValue(a).triggerAt)
    }

    @Test
    fun rescheduleIsIdempotent() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val before = g.repository.pendingDeadline(id)
        g.rescheduleAll(RescheduleReason.APP_START)
        g.rescheduleAll(RescheduleReason.SELF_CHECK)
        assertEquals(before, g.repository.pendingDeadline(id))
        assertEquals(1, scheduler.deadlines.size)
    }

    @Test
    fun timeZoneChangeMovesDeadlineToNewLocalTime() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val old = g.repository.pendingDeadline(id)!!
        g.time.zone = ZoneId.of("America/Los_Angeles") // Sunday 16:00 local
        g.rescheduleAll(RescheduleReason.TIME_ZONE)
        assertEquals(Instant.parse("2027-01-04T15:00:00Z"), scheduler.deadlines.getValue(id).triggerAt)
        assertEquals(OccurrenceState.CANCELLED, g.repository.occurrence(old.id)!!.state)
    }

    @Test
    fun clockSetBackwardsRecomputes() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        g.time.now = Instant.parse("2027-01-04T02:00:00Z") // after today's 07:00
        g.rescheduleAll(RescheduleReason.TIME_SET)
        g.time.now = Instant.parse("2027-01-03T12:00:00Z") // clock set back a day
        g.rescheduleAll(RescheduleReason.TIME_SET)
        assertEquals(today0700, scheduler.deadlines.getValue(id).triggerAt)
    }

    @Test
    fun deadlinePassedWhilePhoneOffIsMissedThenNextArmed() = runTest {
        val repeating = g.saveAlarm(daily).alarm.id
        val oneOff = g.saveAlarm(daily.copy(label = "Once", schedule = Schedule(WallTime(7, 0)))).alarm.id
        val missed = g.repository.pendingDeadline(repeating)!!
        scheduler.clear()
        g.time.now = Instant.parse("2027-01-04T03:00:00Z") // phone was off at 07:00
        val report = g.rescheduleAll(RescheduleReason.BOOT)
        assertEquals(2, report.missed)
        assertEquals(OccurrenceState.MISSED, g.repository.occurrence(missed.id)!!.state)
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(repeating).triggerAt)
        assertFalse(g.repository.alarm(oneOff)!!.enabled)
        assertNull(scheduler.deadlines[oneOff])
    }

    @Test
    fun lockedBootRearmsFromMirrorWithoutDatabase() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        scheduler.clear()
        g.device.unlocked = false
        assertEquals(1, g.rearmFromMirror())
        val armed = scheduler.deadlines.getValue(id)
        assertEquals(today0700, armed.triggerAt)
        assertEquals(0L, armed.occurrenceId)
    }

    @Test
    fun fireBeforeUnlockArmsNextFromMirrorAndNeverTouchesDatabase() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val ring = scheduler.deadlines.getValue(id)
        g.time.now = ring.triggerAt
        g.device.unlocked = false
        val lockedFire = HandleFire(
            Lazy<AlarmRepository> { error("database opened before unlock") },
            Lazy<ExecutionRepository> { error("database opened before unlock") },
            scheduler,
            Lazy<ArmOccurrence> { error("database opened before unlock") },
            g.mirror,
            g.device,
            g.time
        )
        lockedFire(ring)
        assertEquals(tomorrow0700, scheduler.deadlines.getValue(id).triggerAt)
    }

    @Test
    fun scheduleFailureIsRecordedAndRepairedLater() = runTest {
        scheduler.deny = true
        val result = g.saveAlarm(daily)
        assertFalse(result.armed)
        assertEquals(OccurrenceState.SCHEDULE_FAILED, g.repository.pendingDeadline(result.alarm.id)!!.state)
        scheduler.deny = false
        assertEquals(1, g.rescheduleAll(RescheduleReason.EXACT_ALARM_PERMISSION).armed)
        assertEquals(OccurrenceState.SCHEDULED, g.repository.pendingDeadline(result.alarm.id)!!.state)
    }

    /** Rule 1: no automatic path cancels a deadline. Only the user's disable, edit and delete do. */
    @Test
    fun noAutomaticPathCancelsADeadline() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        val baseline = scheduler.cancelledDeadlines
        val ring = fireDeadline(id)
        g.handleSnooze(ring)
        g.handleDismiss(ring)
        g.handleTimeout(ring)
        g.rescheduleAll(RescheduleReason.BOOT)
        g.rescheduleAll(RescheduleReason.TIME_ZONE)
        g.rearmFromMirror()
        assertEquals(baseline, scheduler.cancelledDeadlines)
        assertNotNull(scheduler.deadlines[id])
    }
}
