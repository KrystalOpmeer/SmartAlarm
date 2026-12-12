package com.smartalarm.core.alarm.di

import com.smartalarm.core.alarm.AndroidDeviceState
import com.smartalarm.core.alarm.DeviceState
import com.smartalarm.core.alarm.ringing.AndroidRingingController
import com.smartalarm.core.alarm.ringing.RingingController
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.alarm.scheduler.AndroidAlarmScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AlarmModule {
    @Binds abstract fun scheduler(impl: AndroidAlarmScheduler): AlarmScheduler

    @Binds abstract fun ringing(impl: AndroidRingingController): RingingController

    @Binds abstract fun deviceState(impl: AndroidDeviceState): DeviceState
}
