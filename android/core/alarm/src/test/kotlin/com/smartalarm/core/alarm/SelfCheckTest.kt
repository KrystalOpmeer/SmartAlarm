package com.smartalarm.core.alarm

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.alarm.scheduler.SystemAlarmClock
import com.smartalarm.core.alarm.selfcheck.SelfCheck
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.WallTime
import com.smartalarm.core.testing.TestAlarmGraph
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Task 1.10: daily self-check against `getNextAlarmClock()`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SelfCheckTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val g = TestAlarmGraph(context, Instant.parse("2027-01-04T00:00:00Z"))
    private val selfCheck = SelfCheck(context, g.repository, g.scheduler, g.rescheduleAll, g.time)
    private val daily = Alarm(schedule = Schedule(WallTime(7, 0), RepeatDays.EVERY_DAY))
    private val expected = Instant.parse("2027-01-04T01:30:00Z")
    private val own = context.packageName

    @After
    fun close() = g.close()

    @Test
    fun mismatchRules() {
        assertFalse(SelfCheck.isMismatch(null, null, own))
        assertTrue(SelfCheck.isMismatch(expected, null, own))
        assertTrue(SelfCheck.isMismatch(expected, SystemAlarmClock(expected.plusSeconds(60), "other.app"), own))
        assertTrue(SelfCheck.isMismatch(expected, SystemAlarmClock(expected.minusSeconds(60), own), own))
        assertFalse(SelfCheck.isMismatch(expected, SystemAlarmClock(expected.minusSeconds(60), "other.app"), own))
        assertFalse(SelfCheck.isMismatch(expected, SystemAlarmClock(expected, own), own))
    }

    @Test
    fun repairsWhenOsLostTheAlarm() = runTest {
        val id = g.saveAlarm(daily).alarm.id
        g.fakeScheduler.clear() // e.g. an OEM killer or a force stop dropped it
        g.fakeScheduler.systemNext = null
        val report = selfCheck()
        assertTrue(report.mismatch)
        assertEquals(expected, g.fakeScheduler.deadlines.getValue(id).triggerAt)
    }

    @Test
    fun noRepairWhenOsAgrees() = runTest {
        g.saveAlarm(daily)
        g.fakeScheduler.systemNext = SystemAlarmClock(expected, own)
        assertFalse(selfCheck().mismatch)
    }
}
