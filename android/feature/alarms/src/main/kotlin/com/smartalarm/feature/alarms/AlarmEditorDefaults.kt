package com.smartalarm.feature.alarms

import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.WallTime

object AlarmEditorDefaults {
    fun newAlarm(): Alarm = Alarm(schedule = Schedule(WallTime(DEFAULT_HOUR, 0), RepeatDays.WEEKDAYS))

    private const val DEFAULT_HOUR = 7
}
