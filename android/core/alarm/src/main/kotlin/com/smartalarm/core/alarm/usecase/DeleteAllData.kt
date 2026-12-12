package com.smartalarm.core.alarm.usecase

import com.smartalarm.core.alarm.ringing.RingingController
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.alarm.selfcheck.SelfCheckScheduler
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.data.export.DataWiper
import javax.inject.Inject

/**
 * "Delete all my data" (F10, task 1.11). The user asked for every alarm to go, so their OS alarms are cancelled
 * first; then the database, its key and the mirror are deleted. The app must restart afterwards.
 */
class DeleteAllData @Inject constructor(
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val ringing: RingingController,
    private val selfCheck: SelfCheckScheduler,
    private val wiper: DataWiper
) {
    suspend operator fun invoke() {
        ringing.stop()
        repository.alarms().forEach {
            scheduler.cancelDeadline(it.id)
            scheduler.cancelSnooze(it.id)
        }
        selfCheck.cancel()
        wiper.wipe()
    }
}
