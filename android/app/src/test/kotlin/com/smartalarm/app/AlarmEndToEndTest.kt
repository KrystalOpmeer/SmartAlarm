package com.smartalarm.app

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.receiver.AlarmActionReceiver
import com.smartalarm.core.alarm.receiver.SystemEventReceiver
import com.smartalarm.core.alarm.ringing.RingingService
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.testing.FakeTimeSource
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * Session acceptance path on the JVM: create a repeating alarm in the UI → the OS alarm fires into the
 * manifest receiver → the ringing service runs in the foreground with a full-screen notification → snooze →
 * the snooze fires → dismiss → reboot and time-zone change re-arm. Real UI, use cases, receivers, service and
 * AlarmManager (Robolectric); in-memory database and a fixed clock. Process death and real reboots need a
 * device: see docs/runbooks.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = HiltTestApplication::class, qualifiers = "en")
class AlarmEndToEndTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var time: FakeTimeSource

    @Inject lateinit var repository: AlarmRepository

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val shadowAlarms: ShadowAlarmManager get() = shadowOf(alarmManager)

    // Monday 2027-01-04 05:30 in Kolkata. Weekday 07:00 is 01:30Z today; tomorrow is 01:30Z on the 5th.
    private val today0700 = Instant.parse("2027-01-04T01:30:00Z")
    private val tomorrow0700 = Instant.parse("2027-01-05T01:30:00Z")

    @Before
    fun setUp() {
        hilt.inject()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        time.zone = ZoneId.of("Asia/Kolkata")
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    /** Receivers finish their work on background threads; wait for the visible effect. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    private fun scheduled(): List<ShadowAlarmManager.ScheduledAlarm> = shadowAlarms.scheduledAlarms

    private fun ringOf(alarm: ShadowAlarmManager.ScheduledAlarm): RingContext =
        RingContext.from(shadowOf(alarm.operation).savedIntent)!!

    /** Delivers the OS alarm the way AlarmManager does: its broadcast PendingIntent is sent. */
    private fun fire(alarm: ShadowAlarmManager.ScheduledAlarm): Intent {
        time.now = Instant.ofEpochMilli(alarm.triggerAtMs)
        alarmManager.cancel(alarm.operation!!)
        alarm.operation!!.send()
        shadowOf(Looper.getMainLooper()).idle()
        val started = shadowOf(context as Application).nextStartedService
        assertNotNull("firing must start the ringing service", started)
        assertEquals(RingingService::class.java.name, started.component!!.className)
        return started
    }

    @Test
    fun createRingSnoozeDismissRebootTimeZone() {
        // 1. Create a repeating alarm in the UI (defaults: 07:00, weekdays).
        compose.onNodeWithContentDescription("Add alarm").performClick()
        compose.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("deadline armed") { scheduled().size == 1 }
        val deadline = scheduled().single()
        assertEquals(today0700.toEpochMilli(), deadline.triggerAtMs)
        assertNotNull("must be an alarm clock (setAlarmClock)", deadline.alarmClockInfo)
        val alarmId = ringOf(deadline).alarmId

        // 2. It fires: ringing service in the foreground with a full-screen alarm notification.
        val serviceIntent = fire(deadline)
        val service = Robolectric.buildService(
            RingingService::class.java,
            serviceIntent
        ).create().startCommand(0, 1).get()
        val notification = shadowOf(service).lastForegroundNotification
        assertNotNull(notification.fullScreenIntent)
        waitFor("tomorrow armed at fire time") { scheduled().any { it.triggerAtMs == tomorrow0700.toEpochMilli() } }
        val ring = RingContext.from(serviceIntent)!!

        // 3. Snooze (as the ringing screen and notification do): snooze slot armed, tomorrow kept.
        time.now = time.now.plusSeconds(30)
        context.sendBroadcast(AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_SNOOZE, ring))
        waitFor("snooze armed") { scheduled().size == 2 }
        val snooze = scheduled().single { ringOf(it).kind == ExecutionKind.SNOOZE }
        assertEquals(time.now.plusSeconds(9 * 60).toEpochMilli(), snooze.triggerAtMs)
        service.onDestroy()

        // 4. The snooze fires, then the user dismisses.
        val snoozeIntent = fire(snooze)
        context.sendBroadcast(
            AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_DISMISS, RingContext.from(snoozeIntent)!!)
        )
        waitFor("occurrence dismissed") {
            runBlocking { repository.occurrence(ring.occurrenceId)?.state } == OccurrenceState.DISMISSED
        }
        assertEquals(listOf(tomorrow0700.toEpochMilli()), scheduled().map { it.triggerAtMs })

        // 5. Reboot: the OS forgets every alarm; BOOT_COMPLETED re-arms from the database.
        scheduled().forEach { alarmManager.cancel(it.operation!!) }
        assertTrue(scheduled().isEmpty())
        context.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED).setClass(context, SystemEventReceiver::class.java))
        waitFor("re-armed after reboot") { scheduled().size == 1 }
        assertEquals(tomorrow0700.toEpochMilli(), scheduled().single().triggerAtMs)
        assertEquals(alarmId, ringOf(scheduled().single()).alarmId)

        // 6. Time-zone change: 07:00 now means 07:00 in Los Angeles.
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        time.zone = ZoneId.of("America/Los_Angeles")
        context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED).setClass(context, SystemEventReceiver::class.java))
        val la0700 = Instant.parse("2027-01-04T15:00:00Z") // Monday 07:00 PST; it is Sunday 16:00 there
        waitFor("re-armed for new zone") { scheduled().singleOrNull()?.triggerAtMs == la0700.toEpochMilli() }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 20L
    }
}
