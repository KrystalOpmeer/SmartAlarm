package com.smartalarm.core.data.di

import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.data.RoomAlarmRepository
import com.smartalarm.core.domain.SystemTimeSource
import com.smartalarm.core.domain.TimeSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds
    abstract fun alarmRepository(impl: RoomAlarmRepository): AlarmRepository

    companion object {
        @Provides
        fun timeSource(): TimeSource = SystemTimeSource

        @Provides
        @IoDispatcher
        fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO
    }
}
