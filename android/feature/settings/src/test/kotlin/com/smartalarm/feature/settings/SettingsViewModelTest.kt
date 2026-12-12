package com.smartalarm.feature.settings

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import com.smartalarm.core.alarm.selfcheck.SelfCheckScheduler
import com.smartalarm.core.alarm.usecase.DeleteAllData
import com.smartalarm.core.data.export.DataExporter
import com.smartalarm.core.data.export.DataWiper
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.WallTime
import com.smartalarm.core.testing.FakeDatabaseKeyStore
import com.smartalarm.core.testing.TestAlarmGraph
import java.io.File
import java.time.Instant
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Task 1.11: export writes a ZIP; delete-all cancels alarms and wipes data. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SettingsViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var g: TestAlarmGraph
    private lateinit var keys: FakeDatabaseKeyStore
    private lateinit var vm: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        g = TestAlarmGraph(context, Instant.parse("2027-01-04T00:00:00Z"))
        keys = FakeDatabaseKeyStore()
        val db = g.database
        vm = SettingsViewModel(
            exporter = DataExporter(db.alarmDao(), db.occurrenceDao(), db.executionDao(), db.userPrefDao()),
            deleteAllData = DeleteAllData(
                g.repository,
                g.scheduler,
                g.ringing,
                SelfCheckScheduler(context),
                DataWiper(context, db, keys, g.mirror)
            ),
            time = g.time,
            io = dispatcher
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        if (g.database.isOpen) g.close()
    }

    @Test
    fun exportWritesZipToChosenDocument() = runTest(dispatcher) {
        g.saveAlarm(Alarm(schedule = Schedule(WallTime(7, 0), RepeatDays.EVERY_DAY)))
        val target = File(context.cacheDir, "export.zip")
        vm.export(context.contentResolver, Uri.fromFile(target))
        assertEquals(SettingsEvent.EXPORTED, vm.event.first { it != null })
        ZipFile(target).use { zip -> assertTrue(zip.getEntry("alarms.json") != null) }
    }

    @Test
    fun deleteAllCancelsAlarmsAndWipes() = runTest(dispatcher) {
        val id = g.saveAlarm(Alarm(schedule = Schedule(WallTime(7, 0), RepeatDays.EVERY_DAY))).alarm.id
        assertTrue(g.fakeScheduler.deadlines.containsKey(id))
        vm.deleteAll()
        assertEquals(SettingsEvent.DELETED, vm.event.first { it != null })
        assertTrue(g.fakeScheduler.deadlines.isEmpty())
        assertTrue(keys.destroyed)
        assertTrue(g.mirror.read().isEmpty())
        assertFalse(g.database.isOpen)
    }
}
