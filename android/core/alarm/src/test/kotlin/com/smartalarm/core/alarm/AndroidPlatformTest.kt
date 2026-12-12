package com.smartalarm.core.alarm

import android.app.AlarmManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.alarm.receiver.AlarmActionReceiver
import com.smartalarm.core.alarm.receiver.AlarmFireReceiver
import com.smartalarm.core.alarm.receiver.SystemEventReceiver
import com.smartalarm.core.alarm.ringing.RingingService
import com.smartalarm.core.alarm.ringing.SoundOutcome
import com.smartalarm.core.alarm.ringing.SoundPlan
import com.smartalarm.core.alarm.scheduler.AndroidAlarmScheduler
import com.smartalarm.core.alarm.usecase.RescheduleReason
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.SnoozePolicy
import com.smartalarm.core.domain.VibrationPattern
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The Android edges of the alarm path under Robolectric: AlarmManager slots, intents, notification, mapping. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AndroidPlatformTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val scheduler = AndroidAlarmScheduler(context)

    private fun ring(id: Long, at: Instant, kind: ExecutionKind = ExecutionKind.DEADLINE, count: Int = 0) = RingContext(
        alarmId = AlarmId(id),
        occurrenceId = 40 + id,
        kind = kind,
        triggerAt = at,
        label = "Work",
        soundUri = null,
        vibration = VibrationPattern.STANDARD,
        snooze = SnoozePolicy(9, 2),
        snoozeCount = count
    )

    private val t1 = Instant.parse("2027-01-04T01:30:00Z")

    @Test
    fun deadlineUsesSetAlarmClockWithBroadcastToFireReceiver() {
        scheduler.armDeadline(ring(1, t1))
        val alarm = shadowOf(alarmManager).scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertEquals(t1.toEpochMilli(), alarm.triggerAtMs)
        assertNotNull("setAlarmClock carries AlarmClockInfo", alarm.alarmClockInfo)
        val fired = shadowOf(alarm.operation).savedIntent
        assertEquals(AlarmFireReceiver::class.java.name, fired.component!!.className)
        assertEquals(AlarmFireReceiver.ACTION_FIRE, fired.action)
        assertEquals(ring(1, t1), RingContext.from(fired))
        assertTrue(shadowOf(alarm.operation).isBroadcast)
    }

    @Test
    fun reArmingReplacesTheSameSlot() {
        scheduler.armDeadline(ring(1, t1))
        scheduler.armDeadline(ring(1, t1.plusSeconds(86_400)))
        val only = shadowOf(alarmManager).scheduledAlarms.single()
        assertEquals(t1.plusSeconds(86_400).toEpochMilli(), only.triggerAtMs)
    }

    @Test
    fun deadlineAndSnoozeAreSeparateSlotsAndAlarmsDoNotCollide() {
        scheduler.armDeadline(ring(1, t1))
        scheduler.armSnooze(ring(1, t1.plusSeconds(540), ExecutionKind.SNOOZE, count = 1))
        scheduler.armDeadline(ring(2, t1.plusSeconds(60)))
        assertEquals(3, shadowOf(alarmManager).scheduledAlarms.size)
        scheduler.cancelSnooze(AlarmId(1))
        assertEquals(2, shadowOf(alarmManager).scheduledAlarms.size)
        scheduler.cancelDeadline(AlarmId(1))
        assertEquals(t1.plusSeconds(60).toEpochMilli(), shadowOf(alarmManager).scheduledAlarms.single().triggerAtMs)
        scheduler.cancelDeadline(AlarmId(99)) // unknown: no-op
    }

    @Test
    fun ringContextRoundTripsAndRejectsForeignIntents() {
        val original = ring(5, t1, ExecutionKind.SNOOZE, count = 2)
        assertEquals(original, RingContext.from(original.writeTo(Intent())))
        assertNull(RingContext.from(Intent("other")))
        assertNull(RingContext.from(null))
    }

    @Test
    fun ringingNotificationIsFullScreenAlarmWithActions() {
        val notification = RingingService.notification(context, ring(1, t1))
        assertEquals(Notification.CATEGORY_ALARM, notification.category)
        assertNotNull(notification.fullScreenIntent)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        val titles = notification.actions.map { it.title.toString() }
        assertEquals(listOf("Snooze", "Dismiss"), titles)
        val dismiss = shadowOf(notification.actions[1].actionIntent).savedIntent
        assertEquals(AlarmActionReceiver.ACTION_DISMISS, dismiss.action)
        assertEquals(AlarmId(1), RingContext.from(dismiss)!!.alarmId)
        val screen = shadowOf(notification.fullScreenIntent).savedIntent
        assertEquals(RingingService.ACTION_SHOW_RINGING, screen.action)
        assertEquals(context.packageName, screen.`package`)
    }

    @Test
    fun snoozeActionHiddenWhenLimitReached() {
        val notification = RingingService.notification(context, ring(1, t1, count = 2))
        assertEquals(listOf("Dismiss"), notification.actions.map { it.title.toString() })
    }

    @Test
    fun systemEventsMapToReasons() {
        assertEquals(RescheduleReason.BOOT, SystemEventReceiver.reasonFor(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(RescheduleReason.BOOT, SystemEventReceiver.reasonFor(Intent.ACTION_LOCKED_BOOT_COMPLETED))
        assertEquals(RescheduleReason.TIME_SET, SystemEventReceiver.reasonFor(Intent.ACTION_TIME_CHANGED))
        assertEquals(RescheduleReason.TIME_ZONE, SystemEventReceiver.reasonFor(Intent.ACTION_TIMEZONE_CHANGED))
        assertEquals(
            RescheduleReason.PACKAGE_REPLACED,
            SystemEventReceiver.reasonFor(Intent.ACTION_MY_PACKAGE_REPLACED)
        )
        assertEquals(
            RescheduleReason.EXACT_ALARM_PERMISSION,
            SystemEventReceiver.reasonFor(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        )
        assertNull(SystemEventReceiver.reasonFor("x"))
    }

    @Test
    fun manifestRegistersEveryRecoveryBroadcast() {
        val actions = listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        for (action in actions) {
            val receivers = context.packageManager.queryBroadcastReceivers(
                Intent(action).setPackage(context.packageName),
                0
            )
            assertTrue(
                "no receiver for $action",
                receivers.any {
                    it.activityInfo.name ==
                        SystemEventReceiver::class.java.name
                }
            )
        }
    }

    @Test
    fun soundFallbackOrderAndRamp() {
        assertEquals(
            listOf("content://custom", "content://default"),
            SoundPlan.of("content://custom", "content://default").candidates
        )
        assertEquals(listOf("content://default"), SoundPlan.of(null, "content://default").candidates)
        assertEquals(listOf("content://default"), SoundPlan.of(" ", "content://default").candidates)
        assertTrue(SoundPlan.of(null, null).candidates.isEmpty())
        assertEquals(SoundPlan.START, SoundPlan.volumeAt(0), 0.0001f)
        assertEquals(1f, SoundPlan.volumeAt(SoundPlan.STEPS), 0.0001f)
        assertEquals(1f, SoundPlan.volumeAt(SoundPlan.STEPS + 5), 0.0001f)
    }

    @Test
    fun maximumVibrationOnlyWhenSoundFailed() {
        val custom = ring(1, t1).copy(soundUri = "content://custom")
        assertFalse(RingingService.needsMaxVibration(custom, SoundOutcome.CUSTOM))
        assertTrue(RingingService.needsMaxVibration(custom, SoundOutcome.DEFAULT_FALLBACK))
        assertFalse(RingingService.needsMaxVibration(ring(1, t1), SoundOutcome.DEFAULT_FALLBACK))
        assertTrue(RingingService.needsMaxVibration(ring(1, t1), SoundOutcome.NONE))
    }
}
