package com.smartalarm.core.data.mirror

import com.smartalarm.core.data.toEntity
import com.smartalarm.core.database.dao.AlarmDao
import javax.inject.Inject

/**
 * Rebuilds the `alarm` table from the mirror when the database has no alarms but the mirror does (database lost,
 * corrupt and recreated, or restored from a blank state). Returns how many alarms were restored.
 */
class MirrorRestorer @Inject constructor(private val alarmDao: AlarmDao, private val mirror: AlarmMirror) {
    suspend fun restoreIfDatabaseEmpty(): Int {
        if (alarmDao.count() > 0) return 0
        val mirrored = mirror.read()
        if (mirrored.isEmpty()) return 0
        alarmDao.upsertAll(mirrored.map { it.alarm.toEntity() })
        return mirrored.size
    }
}
