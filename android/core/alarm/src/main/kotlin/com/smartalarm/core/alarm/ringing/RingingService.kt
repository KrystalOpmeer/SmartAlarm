package com.smartalarm.core.alarm.ringing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.R
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.receiver.AlarmActionReceiver
import com.smartalarm.core.alarm.usecase.HandleRingTimeout
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Short foreground service that rings (task 1.6, D9): it runs only while an alarm rings and stops itself after
 * [RING_LIMIT_MILLIS]. Type `systemExempted`, which the API 37 SDK documents as allowed for apps holding
 * `USE_EXACT_ALARM` or `SCHEDULE_EXACT_ALARM`. Direct-boot aware, and it reads nothing from the database.
 */
@AndroidEntryPoint
class RingingService : Service() {
    @Inject lateinit var state: RingingState

    @Inject lateinit var timeout: Lazy<HandleRingTimeout>

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var sound: AlarmSoundPlayer
    private lateinit var vibrator: AlarmVibrator
    private var limitJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        sound = AlarmSoundPlayer(this, scope)
        vibrator = AlarmVibrator(this)
        createChannel(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ring = RingContext.from(intent)
        if (ring == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startAsForeground(notification(this, ring))
        startRinging(ring)
        // If the process dies while ringing, the system restarts the service with the same alarm.
        return START_REDELIVER_INTENT
    }

    /**
     * Foreground types are mandatory from API 34, where `systemExempted` is defined. Below 34 the service starts
     * without a type. TODO(verify): on an API 29-33 device, that the manifest's `systemExempted` flag (unknown to
     * those platforms) does not block startForeground (runbook: docs/runbooks/1.6-ringing.md).
     */
    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startRinging(ring: RingContext) {
        if (state.ringing.value != null) {
            // A second alarm while one rings: the newest one takes over the screen and the speaker.
            AlarmLog.event("RING_REPLACED", "alarm" to ring.alarmId.value)
            stopOutputs()
        }
        state.set(ring)
        sound.start(ring.soundUri) { outcome ->
            vibrator.start(ring.vibration, maximum = needsMaxVibration(ring, outcome))
        }
        limitJob = scope.launch {
            delay(RING_LIMIT_MILLIS)
            withContext(Dispatchers.IO) { timeout.get()(ring) }
        }
    }

    private fun stopOutputs() {
        limitJob?.cancel()
        sound.stop()
        vibrator.stop()
    }

    override fun onDestroy() {
        stopOutputs()
        state.set(null)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** D10: when the chosen ringtone fails (fallback or silence), vibrate at maximum. */
        fun needsMaxVibration(ring: RingContext, outcome: SoundOutcome): Boolean =
            outcome == SoundOutcome.NONE || (outcome == SoundOutcome.DEFAULT_FALLBACK && ring.soundUri != null)

        const val CHANNEL_ID = "alarm_ringing"
        const val NOTIFICATION_ID = 1001
        const val RING_LIMIT_MILLIS = 10 * 60 * 1000L
        const val ACTION_SHOW_RINGING = "com.smartalarm.action.SHOW_RINGING"

        fun createChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.alarm_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.alarm_channel_description)
                setSound(null, null) // the service plays the sound on the alarm stream
                enableVibration(false) // the service vibrates
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        /** The ringing screen is found by action, so this module does not depend on `feature:ringing`. */
        fun ringingScreenIntent(context: Context, ring: RingContext): Intent = ring.writeTo(
            Intent(ACTION_SHOW_RINGING)
                .setPackage(context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        )

        fun notification(context: Context, ring: RingContext): Notification {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val fullScreen = PendingIntent.getActivity(context, 0, ringingScreenIntent(context, ring), flags)
            val dismiss = PendingIntent.getBroadcast(
                context,
                REQUEST_DISMISS,
                AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_DISMISS, ring),
                flags
            )
            val title = ring.label.ifBlank { context.getString(R.string.alarm_default_title) }
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_alarm_notification)
                .setContentTitle(title)
                .setContentText(context.getString(R.string.alarm_ringing_text))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreen)
                .setFullScreenIntent(fullScreen, true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            if (ring.canSnooze) {
                val snooze = PendingIntent.getBroadcast(
                    context,
                    REQUEST_SNOOZE,
                    AlarmActionReceiver.intent(context, AlarmActionReceiver.ACTION_SNOOZE, ring),
                    flags
                )
                builder.addAction(0, context.getString(R.string.alarm_action_snooze), snooze)
            }
            builder.addAction(0, context.getString(R.string.alarm_action_dismiss), dismiss)
            return builder.build()
        }

        private const val REQUEST_SNOOZE = 1
        private const val REQUEST_DISMISS = 2
    }
}

/** Starts and stops [RingingService]. */
@Singleton
class AndroidRingingController @Inject constructor(@ApplicationContext private val context: Context) :
    RingingController {
    override fun start(ring: RingContext) {
        ContextCompat.startForegroundService(context, ring.writeTo(Intent(context, RingingService::class.java)))
    }

    override fun stop() {
        context.stopService(Intent(context, RingingService::class.java))
    }
}
