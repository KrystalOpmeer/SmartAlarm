package com.smartalarm.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.smartalarm.core.database.dao.AlarmDao
import com.smartalarm.core.database.dao.AlarmTransactionDao
import com.smartalarm.core.database.dao.ExecutionDao
import com.smartalarm.core.database.dao.OccurrenceDao
import com.smartalarm.core.database.dao.UserPrefDao
import com.smartalarm.core.database.entity.AlarmEntity
import com.smartalarm.core.database.entity.AlarmExecutionEntity
import com.smartalarm.core.database.entity.AlarmOccurrenceEntity
import com.smartalarm.core.database.entity.UserPrefEntity

/**
 * Schema v1 (task 1.4). Every later version needs a migration in [Migrations] and a test in `MigrationTest`;
 * destructive migrations are never allowed (D6).
 */
@Database(
    entities = [AlarmEntity::class, AlarmOccurrenceEntity::class, AlarmExecutionEntity::class, UserPrefEntity::class],
    version = SmartAlarmDatabase.VERSION,
    exportSchema = true
)
abstract class SmartAlarmDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun occurrenceDao(): OccurrenceDao
    abstract fun executionDao(): ExecutionDao
    abstract fun userPrefDao(): UserPrefDao
    abstract fun alarmTransactionDao(): AlarmTransactionDao

    companion object {
        const val VERSION = 1
        const val NAME = "smartalarm.db"
    }
}

/** Ordered list of migrations. Empty at v1; each entry must have a matching test. */
object Migrations {
    val ALL: Array<androidx.room.migration.Migration> = emptyArray()
}
