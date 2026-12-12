package com.smartalarm.core.testing

import com.smartalarm.core.alarm.DeviceState
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.ringing.RingingController
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.alarm.scheduler.SystemAlarmClock
import com.smartalarm.core.database.key.DatabaseKeyStore
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.TimeSource
import java.time.Instant
import java.time.ZoneId

class FakeTimeSource(var now: Instant, var zone: ZoneId = ZoneId.of("Asia/Kolkata")) : TimeSource {
    override fun now(): Instant = now
    override fun zone(): ZoneId = zone

    fun advanceSeconds(seconds: Long) {
        now = now.plusSeconds(seconds)
    }
}

/** Records OS slots like AlarmManager does: arming a slot again replaces it. */
class FakeAlarmScheduler : AlarmScheduler {
    val deadlines = linkedMapOf<AlarmId, RingContext>()
    val snoozes = linkedMapOf<AlarmId, RingContext>()
    var deny: Boolean = false
    var systemNext: SystemAlarmClock? = null
    var cancelledDeadlines = 0

    override fun armDeadline(context: RingContext) {
        if (deny) throw SecurityException("exact alarms denied")
        deadlines[context.alarmId] = context
    }

    override fun armSnooze(context: RingContext) {
        if (deny) throw SecurityException("exact alarms denied")
        snoozes[context.alarmId] = context
    }

    override fun cancelDeadline(alarmId: AlarmId) {
        if (deadlines.remove(alarmId) != null) cancelledDeadlines++
    }

    override fun cancelSnooze(alarmId: AlarmId) {
        snoozes.remove(alarmId)
    }

    override fun canScheduleExactAlarms(): Boolean = !deny
    override fun nextSystemAlarmClock(): SystemAlarmClock? = systemNext

    fun clear() {
        deadlines.clear()
        snoozes.clear()
    }
}

class FakeRingingController : RingingController {
    val started = mutableListOf<RingContext>()
    var stops = 0
    val isRinging: Boolean get() = started.size > stops

    override fun start(ring: RingContext) {
        started += ring
    }

    override fun stop() {
        stops++
    }
}

class FakeDeviceState(var unlocked: Boolean = true) : DeviceState {
    override fun isUserUnlocked(): Boolean = unlocked
}

class FakeDatabaseKeyStore : DatabaseKeyStore {
    var destroyed = false
    override fun passphrase(): ByteArray = ByteArray(32) { 7 }
    override fun destroy() {
        destroyed = true
    }
}
