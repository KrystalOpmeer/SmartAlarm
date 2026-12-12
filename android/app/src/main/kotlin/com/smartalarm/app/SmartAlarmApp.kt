package com.smartalarm.app

import android.app.Application
import android.os.StrictMode
import androidx.work.Configuration
import com.smartalarm.core.alarm.DeviceState
import com.smartalarm.core.alarm.selfcheck.SelfCheckScheduler
import com.smartalarm.core.alarm.usecase.RescheduleAll
import com.smartalarm.core.alarm.usecase.RescheduleReason
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Also created before the first unlock when a direct-boot-aware component starts (alarm fire, locked boot), so
 * nothing here may touch the encrypted database or WorkManager until the user has unlocked.
 */
@HiltAndroidApp
class SmartAlarmApp :
    Application(),
    Configuration.Provider {
    @Inject lateinit var device: DeviceState

    @Inject lateinit var rescheduleAll: Lazy<RescheduleAll>

    @Inject lateinit var selfCheck: Lazy<SelfCheckScheduler>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // WorkManager starts on demand (its default initializer is removed in the manifest) so it never opens its
    // credential-encrypted database before unlock.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        if (BuildConfig.DEBUG) enableStrictMode()
        super.onCreate()
        if (device.isUserUnlocked() && startReconcile) {
            appScope.launch {
                rescheduleAll.get()(RescheduleReason.APP_START)
                selfCheck.get().ensureScheduled()
            }
        }
    }

    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build()
        )
    }

    companion object {
        /** Tests switch this off to control when reconciliation runs. */
        @Volatile var startReconcile: Boolean = true
    }
}
