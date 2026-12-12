package com.smartalarm.core.database.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.smartalarm.core.database.Migrations
import com.smartalarm.core.database.SmartAlarmDatabase
import com.smartalarm.core.database.dao.AlarmDao
import com.smartalarm.core.database.dao.AlarmTransactionDao
import com.smartalarm.core.database.dao.ExecutionDao
import com.smartalarm.core.database.dao.OccurrenceDao
import com.smartalarm.core.database.dao.UserPrefDao
import com.smartalarm.core.database.key.AndroidKeystoreDatabaseKeyStore
import com.smartalarm.core.database.key.DatabaseKeyStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Encrypted database for the app. Tests replace this module with an in-memory, unencrypted database. */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun keyStore(@ApplicationContext context: Context): DatabaseKeyStore = AndroidKeystoreDatabaseKeyStore(context)

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context, keyStore: DatabaseKeyStore): SmartAlarmDatabase =
        buildEncrypted(context, keyStore)

    fun buildEncrypted(context: Context, keyStore: DatabaseKeyStore): SmartAlarmDatabase {
        System.loadLibrary(SQLCIPHER_LIBRARY)
        val factory: SupportSQLiteOpenHelper.Factory = SupportOpenHelperFactory(keyStore.passphrase())
        return Room.databaseBuilder(context, SmartAlarmDatabase::class.java, SmartAlarmDatabase.NAME)
            .openHelperFactory(factory)
            .addMigrations(*Migrations.ALL)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()
    }

    @Provides fun alarmDao(db: SmartAlarmDatabase): AlarmDao = db.alarmDao()

    @Provides fun occurrenceDao(db: SmartAlarmDatabase): OccurrenceDao = db.occurrenceDao()

    @Provides fun executionDao(db: SmartAlarmDatabase): ExecutionDao = db.executionDao()

    @Provides fun userPrefDao(db: SmartAlarmDatabase): UserPrefDao = db.userPrefDao()

    @Provides fun alarmTransactionDao(db: SmartAlarmDatabase): AlarmTransactionDao = db.alarmTransactionDao()

    private const val SQLCIPHER_LIBRARY = "sqlcipher"
}
