package com.smartalarm.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.database.entity.AlarmEntity
import com.smartalarm.core.database.entity.AlarmOccurrenceEntity
import com.smartalarm.core.database.entity.UserPrefEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DaoTest {
    private lateinit var db: SmartAlarmDatabase

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SmartAlarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun close() = db.close()

    private fun alarm(id: Long = 0, hour: Int = 7) = AlarmEntity(
        id = id, label = "Work", category = null, hour = hour, minute = 0, repeatMask = 31, soundUri = null,
        vibration = "STANDARD", smartWindowMin = 0, enabled = true, snoozeMin = 9, snoozeMax = 3
    )

    private fun occurrence(alarmId: Long, deadline: Long, state: String = "SCHEDULED") = AlarmOccurrenceEntity(
        alarmId = alarmId,
        deadlineUtc = deadline,
        windowStartUtc = null,
        osRequestCode = alarmId.toInt(),
        state = state,
        snoozeUntilUtc = null,
        snoozeCount = 0
    )

    @Test
    fun saveWithNextOccurrenceSupersedesPending() = runTest {
        val tx = db.alarmTransactionDao()
        val pending = listOf("SCHEDULED", "SCHEDULE_FAILED", "SNOOZED")
        val (id, first) = tx.saveWithNextOccurrence(alarm(), pending, "CANCELLED") { occurrence(it, 1_000) }
        val (sameId, second) = tx.saveWithNextOccurrence(alarm(id = id, hour = 8), pending, "CANCELLED") {
            occurrence(it, 2_000)
        }
        assertEquals(id, sameId)
        assertEquals(8, db.alarmDao().get(id)!!.hour)
        assertEquals("CANCELLED", db.occurrenceDao().get(first!!)!!.state)
        assertEquals("SCHEDULED", db.occurrenceDao().get(second!!)!!.state)
        assertEquals(listOf(second), db.occurrenceDao().withStates(pending).map { it.id })
    }

    @Test
    fun deletingAlarmCascadesToOccurrences() = runTest {
        val id = db.alarmDao().insert(alarm())
        val occ = db.occurrenceDao().insert(occurrence(id, 1_000))
        db.alarmDao().delete(id)
        assertNull(db.occurrenceDao().get(occ))
        assertEquals(0, db.alarmDao().count())
    }

    @Test
    fun observeAllIsOrderedByTime() = runTest {
        db.alarmDao().insert(alarm(hour = 9))
        db.alarmDao().insert(alarm(hour = 6))
        assertEquals(listOf(6, 9), db.alarmDao().observeAll().first().map { it.hour })
    }

    @Test
    fun retentionKeepsPendingOccurrences() = runTest {
        val id = db.alarmDao().insert(alarm())
        db.occurrenceDao().insert(occurrence(id, 100, state = "DISMISSED"))
        val pending = db.occurrenceDao().insert(occurrence(id, 100, state = "SCHEDULED"))
        assertEquals(1, db.occurrenceDao().deleteOlderThan(200, listOf("SCHEDULED", "SNOOZED", "SCHEDULE_FAILED")))
        assertEquals(listOf(pending), db.occurrenceDao().getAll().map { it.id })
    }

    @Test
    fun prefsUpsert() = runTest {
        db.userPrefDao().put(UserPrefEntity("k", "1", 1))
        db.userPrefDao().put(UserPrefEntity("k", "2", 2))
        assertEquals("2", db.userPrefDao().get("k")!!.valueJson)
    }
}
