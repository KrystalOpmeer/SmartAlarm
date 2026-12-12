package com.smartalarm.core.testing

import android.content.Context
import android.util.AtomicFile
import androidx.room.Room
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.alarm.usecase.ArmOccurrence
import com.smartalarm.core.alarm.usecase.DeleteAlarm
import com.smartalarm.core.alarm.usecase.HandleDismiss
import com.smartalarm.core.alarm.usecase.HandleFire
import com.smartalarm.core.alarm.usecase.HandleRingTimeout
import com.smartalarm.core.alarm.usecase.HandleSnooze
import com.smartalarm.core.alarm.usecase.RearmFromMirror
import com.smartalarm.core.alarm.usecase.RescheduleAll
import com.smartalarm.core.alarm.usecase.SaveAlarm
import com.smartalarm.core.alarm.usecase.SetAlarmEnabled
import com.smartalarm.core.data.ExecutionRepository
import com.smartalarm.core.data.RoomAlarmRepository
import com.smartalarm.core.data.mirror.AlarmMirror
import com.smartalarm.core.data.mirror.MirrorRestorer
import com.smartalarm.core.database.SmartAlarmDatabase
import dagger.Lazy
import java.io.File
import java.time.Instant

/**
 * The real repositories and use cases on an in-memory database, with fakes only at the OS edges (scheduler,
 * ringing service, clock, lock state). Used by the alarm-path tests.
 */
class TestAlarmGraph(
    context: Context,
    now: Instant,
    val scheduler: AlarmScheduler = FakeAlarmScheduler(),
    mirrorDir: File = File(context.cacheDir, "mirror-${System.nanoTime()}")
) {
    val time = FakeTimeSource(now)
    val device = FakeDeviceState()
    val ringing = FakeRingingController()
    val database: SmartAlarmDatabase = Room.inMemoryDatabaseBuilder(context, SmartAlarmDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val mirror = AlarmMirror.forFile(AtomicFile(File(mirrorDir.apply { mkdirs() }, AlarmMirror.FILE_NAME)))
    val repository = RoomAlarmRepository(
        database.alarmDao(),
        database.occurrenceDao(),
        database.alarmTransactionDao(),
        mirror
    )
    val executions = ExecutionRepository(database.executionDao())
    val restorer = MirrorRestorer(database.alarmDao(), mirror)
    val arm = ArmOccurrence(repository, scheduler)
    val saveAlarm = SaveAlarm(repository, scheduler, arm, time)
    val setEnabled = SetAlarmEnabled(repository, saveAlarm)
    val deleteAlarm = DeleteAlarm(repository, scheduler)
    val rescheduleAll = RescheduleAll(repository, scheduler, arm, restorer, time)
    val rearmFromMirror = RearmFromMirror(mirror, scheduler, time)
    val handleFire = HandleFire(lazy(repository), lazy(executions), scheduler, lazy(arm), mirror, device, time)
    val handleDismiss = HandleDismiss(lazy(repository), lazy(executions), scheduler, ringing, device, time)
    val handleSnooze = HandleSnooze(lazy(repository), scheduler, ringing, device, time, handleDismiss)
    val handleTimeout = HandleRingTimeout(lazy(repository), ringing, device)

    val fakeScheduler: FakeAlarmScheduler get() = scheduler as FakeAlarmScheduler

    fun close() = database.close()

    private fun <T> lazy(value: T): Lazy<T> = Lazy { value }
}
