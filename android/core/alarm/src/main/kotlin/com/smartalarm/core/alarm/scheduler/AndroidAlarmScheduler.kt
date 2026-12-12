package com.smartalarm.core.alarm.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.receiver.AlarmFireReceiver
import com.smartalarm.core.domain.AlarmId
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [AlarmScheduler] on `AlarmManager.setAlarmClock()` (AD2): exact, allowed in Doze, shown in the status bar,
 * and exempt from OEM background limits that delay other alarms.
 */
@Singleton
class AndroidAlarmScheduler @Inject constructor(@ApplicationContext private val context: Context) : AlarmScheduler {

    private val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)

    override fun armDeadline(context: RingContext) = arm(context, SLOT_DEADLINE)

    override fun armSnooze(context: RingContext) = arm(context, SLOT_SNOOZE)

    override fun cancelDeadline(alarmId: AlarmId) = cancel(alarmId, SLOT_DEADLINE)

    override fun cancelSnooze(alarmId: AlarmId) = cancel(alarmId, SLOT_SNOOZE)

    override fun canScheduleExactAlarms(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    override fun nextSystemAlarmClock(): SystemAlarmClock? = alarmManager.nextAlarmClock?.let {
        SystemAlarmClock(Instant.ofEpochMilli(it.triggerTime), it.showIntent?.creatorPackage)
    }

    private fun arm(ring: RingContext, slot: String) {
        val operation = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            ring.writeTo(fireIntent(ring.alarmId, slot)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val info = AlarmManager.AlarmClockInfo(ring.triggerAt.toEpochMilli(), showIntent())
        alarmManager.setAlarmClock(info, operation)
    }

    private fun cancel(alarmId: AlarmId, slot: String) {
        val existing = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            fireIntent(alarmId, slot),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    /** The data URI makes each (alarm, slot) a distinct PendingIntent; extras do not count for identity. */
    private fun fireIntent(alarmId: AlarmId, slot: String): Intent = Intent(context, AlarmFireReceiver::class.java)
        .setAction(AlarmFireReceiver.ACTION_FIRE)
        .setData("smartalarm://alarm/${alarmId.value}/$slot".toUri())

    /** Tapping the status-bar alarm opens the app. */
    private fun showIntent(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, REQUEST_CODE, launch, PendingIntent.FLAG_IMMUTABLE)
    }

    private companion object {
        const val REQUEST_CODE = 0
        const val SLOT_DEADLINE = "deadline"
        const val SLOT_SNOOZE = "snooze"
    }
}
