package com.smartalarm.core.alarm.selfcheck

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.smartalarm.core.alarm.AlarmLog
import com.smartalarm.core.alarm.DeviceState
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.alarm.scheduler.SystemAlarmClock
import com.smartalarm.core.alarm.usecase.RescheduleAll
import com.smartalarm.core.alarm.usecase.RescheduleReason
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.TimeSource
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class SelfCheckReport(val expected: Instant?, val system: Instant?, val mismatch: Boolean, val failed: Int)

/**
 * Daily self-check (task 1.10, D10): compares the earliest alarm the database expects with what the OS reports
 * through `getNextAlarmClock()`, and repairs by re-arming everything when they disagree or a schedule failed.
 *
 * `getNextAlarmClock()` covers every app's alarm clocks, so another app's earlier alarm is not a mismatch; ours is
 * missing when the OS reports nothing, something later, or our own alarm at a different time.
 */
class SelfCheck @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val rescheduleAll: RescheduleAll,
    private val time: TimeSource
) {
    suspend operator fun invoke(): SelfCheckReport {
        val now = time.now()
        val pending = repository.pendingOccurrences()
        val enabled = repository.alarms().filter { it.enabled }.map { it.id }.toSet()
        val expected = pending
            .filter { it.state == OccurrenceState.SNOOZED || it.alarmId in enabled }
            .mapNotNull { if (it.state == OccurrenceState.SNOOZED) it.snoozeUntil else it.deadline }
            .filter { it.isAfter(now) }
            .minOrNull()
        val failed = pending.count { it.state == OccurrenceState.SCHEDULE_FAILED }
        val system = scheduler.nextSystemAlarmClock()
        val mismatch = isMismatch(expected, system, context.packageName)
        if (mismatch || failed > 0) rescheduleAll(RescheduleReason.SELF_CHECK)
        AlarmLog.event("SELF_CHECK", "mismatch" to (if (mismatch) 1 else 0), "failed" to failed)
        return SelfCheckReport(expected, system?.triggerAt, mismatch, failed)
    }

    companion object {
        fun isMismatch(expected: Instant?, system: SystemAlarmClock?, ownPackage: String): Boolean = when {
            expected == null -> false
            system == null -> true
            system.triggerAt.isAfter(expected) -> true
            system.creatorPackage == ownPackage -> system.triggerAt != expected
            else -> false // another app's alarm is earlier; ours may still be armed behind it
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SelfCheckEntryPoint {
    fun selfCheck(): SelfCheck
    fun deviceState(): DeviceState
}

/** Runs [SelfCheck] once a day. Not in the alarm path: if it never runs, alarms still ring. */
class SelfCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(applicationContext, SelfCheckEntryPoint::class.java)
        if (!entryPoint.deviceState().isUserUnlocked()) return Result.retry()
        entryPoint.selfCheck()()
        return Result.success()
    }
}

@Singleton
class SelfCheckScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    fun ensureScheduled() {
        val request = PeriodicWorkRequestBuilder<SelfCheckWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "alarm-self-check"
    }
}
