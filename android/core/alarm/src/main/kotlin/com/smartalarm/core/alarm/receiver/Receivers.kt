package com.smartalarm.core.alarm.receiver

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.DeviceState
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.ringing.RingingController
import com.smartalarm.core.alarm.selfcheck.SelfCheckScheduler
import com.smartalarm.core.alarm.usecase.HandleDismiss
import com.smartalarm.core.alarm.usecase.HandleFire
import com.smartalarm.core.alarm.usecase.HandleSnooze
import com.smartalarm.core.alarm.usecase.RearmFromMirror
import com.smartalarm.core.alarm.usecase.RescheduleAll
import com.smartalarm.core.alarm.usecase.RescheduleReason
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Runs [block] off the main thread and keeps the receiver alive until it finishes (no main-thread I/O, D9). */
internal fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    receiverScope.launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * The OS fired an alarm. Ringing starts first, synchronously, from the intent alone; bookkeeping follows.
 * Direct-boot aware: this runs before the first unlock too.
 */
@AndroidEntryPoint
class AlarmFireReceiver : BroadcastReceiver() {
    @Inject lateinit var ringing: RingingController

    @Inject lateinit var handleFire: Lazy<HandleFire>

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val ring = RingContext.from(intent) ?: return
        ringing.start(ring)
        runAsync { handleFire.get()(ring) }
    }

    companion object {
        const val ACTION_FIRE = "com.smartalarm.action.FIRE"
    }
}

/** Snooze and dismiss from the notification actions and the ringing screen. */
@AndroidEntryPoint
class AlarmActionReceiver : BroadcastReceiver() {
    @Inject lateinit var snooze: Lazy<HandleSnooze>

    @Inject lateinit var dismiss: Lazy<HandleDismiss>

    override fun onReceive(context: Context, intent: Intent) {
        val ring = RingContext.from(intent) ?: return
        when (intent.action) {
            ACTION_SNOOZE -> runAsync { snooze.get()(ring) }
            ACTION_DISMISS -> runAsync { dismiss.get()(ring) }
        }
    }

    companion object {
        const val ACTION_SNOOZE = "com.smartalarm.action.SNOOZE"
        const val ACTION_DISMISS = "com.smartalarm.action.DISMISS"

        fun intent(context: Context, action: String, ring: RingContext): Intent =
            ring.writeTo(Intent(context, AlarmActionReceiver::class.java).setAction(action))
    }
}

/**
 * Re-arms alarms after events that clear or invalidate them (task 1.5, D10): boot, locked boot, clock set,
 * time-zone change, app update, exact-alarm permission change. Before unlock only the mirror is used.
 */
@AndroidEntryPoint
class SystemEventReceiver : BroadcastReceiver() {
    @Inject lateinit var device: DeviceState

    @Inject lateinit var rescheduleAll: Lazy<RescheduleAll>

    @Inject lateinit var rearmFromMirror: Lazy<RearmFromMirror>

    @Inject lateinit var selfCheck: Lazy<SelfCheckScheduler>

    override fun onReceive(context: Context, intent: Intent) {
        val reason = reasonFor(intent.action) ?: return
        runAsync {
            if (intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED || !device.isUserUnlocked()) {
                rearmFromMirror.get()()
            } else {
                rescheduleAll.get()(reason)
                selfCheck.get().ensureScheduled()
            }
        }
    }

    companion object {
        fun reasonFor(action: String?): RescheduleReason? = when (action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED -> RescheduleReason.BOOT
            Intent.ACTION_TIME_CHANGED -> RescheduleReason.TIME_SET
            Intent.ACTION_TIMEZONE_CHANGED -> RescheduleReason.TIME_ZONE
            Intent.ACTION_MY_PACKAGE_REPLACED -> RescheduleReason.PACKAGE_REPLACED
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> RescheduleReason.EXACT_ALARM_PERMISSION
            else -> {
                AlarmLog.event("UNKNOWN_SYSTEM_EVENT")
                null
            }
        }
    }
}
