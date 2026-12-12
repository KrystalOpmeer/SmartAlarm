package com.smartalarm.app

import android.content.Context
import androidx.room.Room
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.data.RoomAlarmRepository
import com.smartalarm.core.data.di.DataModule
import com.smartalarm.core.data.di.IoDispatcher
import com.smartalarm.core.database.SmartAlarmDatabase
import com.smartalarm.core.database.dao.AlarmDao
import com.smartalarm.core.database.dao.AlarmTransactionDao
import com.smartalarm.core.database.dao.ExecutionDao
import com.smartalarm.core.database.dao.OccurrenceDao
import com.smartalarm.core.database.dao.UserPrefDao
import com.smartalarm.core.database.di.DatabaseModule
import com.smartalarm.core.database.key.DatabaseKeyStore
import com.smartalarm.core.domain.TimeSource
import com.smartalarm.core.testing.FakeDatabaseKeyStore
import com.smartalarm.core.testing.FakeTimeSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import java.time.Instant
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** In-memory, unencrypted database: SQLCipher's native library does not load on the JVM. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DatabaseModule::class])
object TestDatabaseModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): SmartAlarmDatabase =
        Room.inMemoryDatabaseBuilder(context, SmartAlarmDatabase::class.java).build()

    @Provides @Singleton
    fun keyStore(): DatabaseKeyStore = FakeDatabaseKeyStore()

    @Provides fun alarmDao(db: SmartAlarmDatabase): AlarmDao = db.alarmDao()

    @Provides fun occurrenceDao(db: SmartAlarmDatabase): OccurrenceDao = db.occurrenceDao()

    @Provides fun executionDao(db: SmartAlarmDatabase): ExecutionDao = db.executionDao()

    @Provides fun userPrefDao(db: SmartAlarmDatabase): UserPrefDao = db.userPrefDao()

    @Provides fun alarmTransactionDao(db: SmartAlarmDatabase): AlarmTransactionDao = db.alarmTransactionDao()
}

/** Same bindings as [DataModule], with a clock the test controls. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DataModule::class])
abstract class TestDataModule {
    @Binds abstract fun alarmRepository(impl: RoomAlarmRepository): AlarmRepository

    @Binds abstract fun timeSource(fake: FakeTimeSource): TimeSource

    companion object {
        @Provides @Singleton
        fun fakeTime(): FakeTimeSource = FakeTimeSource(Instant.parse("2027-01-04T00:00:00Z"))

        @Provides @IoDispatcher
        fun io(): CoroutineDispatcher = Dispatchers.IO
    }
}
