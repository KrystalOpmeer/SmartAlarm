package com.smartalarm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.smartalarm.core.database.entity.AlarmEntity
import com.smartalarm.core.database.entity.AlarmExecutionEntity
import com.smartalarm.core.database.entity.AlarmOccurrenceEntity
import com.smartalarm.core.database.entity.UserPrefEntity
import kotlinx.coroutines.flow.Flow

/** All DAO calls are `suspend` or `Flow`, so none can run on the main thread (D9). */
@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarm ORDER BY hour, minute, id")
    fun observeAll(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarm ORDER BY hour, minute, id")
    suspend fun getAll(): List<AlarmEntity>

    @Query("SELECT * FROM alarm WHERE id = :id")
    suspend fun get(id: Long): AlarmEntity?

    @Insert
    suspend fun insert(alarm: AlarmEntity): Long

    @Update
    suspend fun update(alarm: AlarmEntity)

    @Upsert
    suspend fun upsertAll(alarms: List<AlarmEntity>)

    @Query("DELETE FROM alarm WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM alarm")
    suspend fun count(): Int
}

@Dao
interface OccurrenceDao {
    @Insert
    suspend fun insert(occurrence: AlarmOccurrenceEntity): Long

    @Update
    suspend fun update(occurrence: AlarmOccurrenceEntity)

    @Query("SELECT * FROM alarm_occurrence WHERE id = :id")
    suspend fun get(id: Long): AlarmOccurrenceEntity?

    @Query("SELECT * FROM alarm_occurrence WHERE state IN (:states) ORDER BY deadline_utc")
    suspend fun withStates(states: List<String>): List<AlarmOccurrenceEntity>

    @Query("SELECT * FROM alarm_occurrence WHERE alarm_id = :alarmId AND state IN (:states) ORDER BY deadline_utc")
    suspend fun forAlarmWithStates(alarmId: Long, states: List<String>): List<AlarmOccurrenceEntity>

    @Query("UPDATE alarm_occurrence SET state = :newState WHERE alarm_id = :alarmId AND state IN (:states)")
    suspend fun setStateForAlarm(alarmId: Long, states: List<String>, newState: String): Int

    @Query("DELETE FROM alarm_occurrence WHERE deadline_utc < :beforeUtc AND state NOT IN (:keepStates)")
    suspend fun deleteOlderThan(beforeUtc: Long, keepStates: List<String>): Int

    @Query("SELECT * FROM alarm_occurrence ORDER BY deadline_utc")
    suspend fun getAll(): List<AlarmOccurrenceEntity>
}

@Dao
interface ExecutionDao {
    @Insert
    suspend fun insert(execution: AlarmExecutionEntity): Long

    @Update
    suspend fun update(execution: AlarmExecutionEntity)

    @Query("SELECT * FROM alarm_execution WHERE occurrence_id = :occurrenceId ORDER BY fired_at DESC LIMIT 1")
    suspend fun latestFor(occurrenceId: Long): AlarmExecutionEntity?

    @Query("SELECT * FROM alarm_execution ORDER BY fired_at")
    suspend fun getAll(): List<AlarmExecutionEntity>
}

@Dao
interface UserPrefDao {
    @Query("SELECT * FROM user_prefs WHERE `key` = :key")
    suspend fun get(key: String): UserPrefEntity?

    @Upsert
    suspend fun put(pref: UserPrefEntity)

    @Query("SELECT * FROM user_prefs ORDER BY `key`")
    suspend fun getAll(): List<UserPrefEntity>
}

/**
 * Multi-table writes that must be atomic (D6 "Transactions and writes"): the alarm row and its next occurrence
 * commit together, before the scheduler talks to the OS.
 */
@Dao
abstract class AlarmTransactionDao {
    @Insert
    protected abstract suspend fun insertAlarm(alarm: AlarmEntity): Long

    @Update
    protected abstract suspend fun updateAlarm(alarm: AlarmEntity)

    @Insert
    protected abstract suspend fun insertOccurrence(occurrence: AlarmOccurrenceEntity): Long

    @Query("UPDATE alarm_occurrence SET state = :newState WHERE alarm_id = :alarmId AND state IN (:states)")
    protected abstract suspend fun setStateForAlarm(alarmId: Long, states: List<String>, newState: String): Int

    /**
     * Saves [alarm], marks its pending occurrences [supersededState], and inserts the occurrence that [next]
     * builds for the saved id (or none if it returns null). Returns the alarm id and the new occurrence id.
     */
    @Transaction
    open suspend fun saveWithNextOccurrence(
        alarm: AlarmEntity,
        pendingStates: List<String>,
        supersededState: String,
        next: (alarmId: Long) -> AlarmOccurrenceEntity?
    ): Pair<Long, Long?> {
        val id = if (alarm.id == 0L) insertAlarm(alarm) else alarm.id.also { updateAlarm(alarm) }
        setStateForAlarm(id, pendingStates, supersededState)
        val occurrenceId = next(id)?.let { insertOccurrence(it) }
        return id to occurrenceId
    }

    /** Replaces the pending occurrences of an existing alarm with [occurrence] (or none). */
    @Transaction
    open suspend fun replacePending(
        alarmId: Long,
        pendingStates: List<String>,
        supersededState: String,
        occurrence: AlarmOccurrenceEntity?
    ): Long? {
        setStateForAlarm(alarmId, pendingStates, supersededState)
        return occurrence?.let { insertOccurrence(it) }
    }
}
