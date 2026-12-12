package com.smartalarm.core.alarm

import android.util.Log

/**
 * The only logger in the alarm path. It takes a reason code and numbers only: no labels, no free text and never
 * health data (rule 7).
 */
object AlarmLog {
    private const val TAG = "SmartAlarm"

    fun event(code: String, vararg counts: Pair<String, Number>) {
        if (Log.isLoggable(TAG, Log.INFO)) {
            Log.i(
                TAG,
                code + counts.joinToString(prefix = if (counts.isEmpty()) "" else " ") { "${it.first}=${it.second}" }
            )
        }
    }
}
