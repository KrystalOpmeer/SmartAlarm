package com.smartalarm.core.data

import com.smartalarm.core.data.mirror.AlarmMirror
import com.smartalarm.core.database.dao.AlarmDao
import com.smartalarm.core.database.dao.AlarmTransactionDao
import com.smartalarm.core.database.dao.OccurrenceDao
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.OccurrenceState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Alarms and their occurrences. Every write also refreshes the JSON alarm mirror (D6). */
interface AlarmRepository {
    fun observeAlarms(): Flow<List<Alarm>>
    suspend fun alarms(): List<Alarm>
    suspend fun alarm(id: AlarmId): Alarm?

    /**
     * Saves [alarm] and, in the same transaction, supersedes its pending occurrences and stores the one [next]
     * returns for the saved alarm (null for a disabled alarm). Returns the saved alarm and that occurrence.
     */
    suspend fun save(alarm: Alarm, next: (Alarm) -> AlarmOccurrence?): Pair<Alarm, AlarmOccurrence?>

    suspend fun delete(id: AlarmId)

    /** The deadline of [id] that has not rung yet (scheduled or failed to schedule), if any. */
    suspend fun pendingDeadline(id: AlarmId): AlarmOccurrence?

    /** Every occurrence with an OS alarm behind it: pending deadlines and active snoozes. */
    suspend fun pendingOccurrences(): List<AlarmOccurrence>
    suspend fun occurrence(id: Long): AlarmOccurrence?
    suspend fun updateOccurrence(occurrence: AlarmOccurrence)

    /**
     * Marks the pending deadline of [alarmId] [supersededState] and stores [replacement] (or none) in one
     * transaction. Active snoozes are not touched. Returns the stored occurrence.
     */
    suspend fun replacePending(
        alarmId: AlarmId,
        replacement: AlarmOccurrence?,
        supersededState: OccurrenceState
    ): AlarmOccurrence?
}

@Singleton
class RoomAlarmRepository @Inject constructor(
    private val alarmDao: AlarmDao,
    private val occurrenceDao: OccurrenceDao,
    private val transactionDao: AlarmTransactionDao,
    private val mirror: AlarmMirror
) : AlarmRepository {

    override fun observeAlarms(): Flow<List<Alarm>> = alarmDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun alarms(): List<Alarm> = alarmDao.getAll().map { it.toDomain() }

    override suspend fun alarm(id: AlarmId): Alarm? = alarmDao.get(id.value)?.toDomain()

    override suspend fun save(alarm: Alarm, next: (Alarm) -> AlarmOccurrence?): Pair<Alarm, AlarmOccurrence?> {
        var saved = alarm
        var built: AlarmOccurrence? = null
        val (id, occurrenceId) = transactionDao.saveWithNextOccurrence(
            alarm = alarm.toEntity(),
            pendingStates = PENDING_STATES,
            supersededState = OccurrenceState.CANCELLED.name
        ) { newId ->
            saved = alarm.copy(id = AlarmId(newId))
            built = next(saved)
            built?.toEntity()
        }
        refreshMirror()
        return saved.copy(id = AlarmId(id)) to built?.copy(id = occurrenceId ?: 0)
    }

    override suspend fun delete(id: AlarmId) {
        alarmDao.delete(id.value)
        refreshMirror()
    }

    override suspend fun pendingDeadline(id: AlarmId): AlarmOccurrence? =
        occurrenceDao.forAlarmWithStates(id.value, DEADLINE_PENDING_STATES).lastOrNull()?.toDomain()

    override suspend fun pendingOccurrences(): List<AlarmOccurrence> =
        occurrenceDao.withStates(PENDING_STATES).map { it.toDomain() }

    override suspend fun occurrence(id: Long): AlarmOccurrence? = occurrenceDao.get(id)?.toDomain()

    override suspend fun updateOccurrence(occurrence: AlarmOccurrence) {
        occurrenceDao.update(occurrence.toEntity())
        refreshMirror()
    }

    override suspend fun replacePending(
        alarmId: AlarmId,
        replacement: AlarmOccurrence?,
        supersededState: OccurrenceState
    ): AlarmOccurrence? {
        val id = transactionDao.replacePending(
            alarmId = alarmId.value,
            pendingStates = DEADLINE_PENDING_STATES,
            supersededState = supersededState.name,
            occurrence = replacement?.toEntity()
        )
        refreshMirror()
        return replacement?.copy(id = id ?: 0)
    }

    private suspend fun refreshMirror() {
        val snoozes = pendingOccurrences()
            .filter { it.state == OccurrenceState.SNOOZED }
            .associate { it.alarmId to it.snoozeUntil }
        mirror.write(alarms(), snoozes)
    }
}
