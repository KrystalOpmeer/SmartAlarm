package com.smartalarm.core.data

import com.smartalarm.core.database.dao.ExecutionDao
import com.smartalarm.core.database.entity.AlarmExecutionEntity
import com.smartalarm.core.domain.ExecutionKind
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** `alarm_execution`: when each ring happened and how it ended. Timing only, no health data. */
@Singleton
class ExecutionRepository @Inject constructor(private val dao: ExecutionDao) {

    suspend fun recordFire(
        occurrenceId: Long,
        kind: ExecutionKind,
        scheduledFor: Instant,
        firedAt: Instant,
        snoozeCount: Int
    ): Long = dao.insert(
        AlarmExecutionEntity(
            occurrenceId = occurrenceId,
            firedAt = firedAt.toEpochMilli(),
            kind = kind.name,
            dismissedAt = null,
            snoozeCount = snoozeCount,
            latencyMs = (firedAt.toEpochMilli() - scheduledFor.toEpochMilli()).coerceAtLeast(0)
        )
    )

    suspend fun recordDismiss(occurrenceId: Long, at: Instant) {
        val latest = dao.latestFor(occurrenceId) ?: return
        dao.update(latest.copy(dismissedAt = at.toEpochMilli()))
    }
}
