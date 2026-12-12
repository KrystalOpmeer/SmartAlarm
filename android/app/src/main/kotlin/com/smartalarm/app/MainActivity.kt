package com.smartalarm.app

import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.smartalarm.core.designsystem.SmartAlarmTheme
import com.smartalarm.feature.alarms.AlarmListRoute
import com.smartalarm.feature.settings.SettingsRoute
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmartAlarmTheme {
                var showSettings by rememberSaveable { mutableStateOf(false) }
                if (showSettings) {
                    SettingsRoute(onBack = { showSettings = false }, onDataDeleted = ::restart)
                } else {
                    AlarmListRoute(onOpenSettings = { showSettings = true })
                }
            }
        }
    }

    /** After "Delete all my data" the database is closed; restart so a fresh, empty one is created. */
    private fun restart() {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (launch != null) startActivity(launch)
        finishAffinity()
        Process.killProcess(Process.myPid())
    }
}
