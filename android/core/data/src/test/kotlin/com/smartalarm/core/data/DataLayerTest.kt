package com.smartalarm.core.data

import android.content.Context
import android.util.AtomicFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.data.export.DataExporter
import com.smartalarm.core.data.export.DataWiper
import com.smartalarm.core.data.mirror.AlarmMirror
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.AlarmOccurrence
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.OccurrenceState
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.WallTime
import com.smartalarm.core.testing.FakeDatabaseKeyStore
import com.smartalarm.core.testing.TestAlarmGraph
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DataLayerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2027-01-04T00:00:00Z") // 05:30 in Kolkata
    private val graph = TestAlarmGraph(context, now)
    private val zone = ZoneId.of("Asia/Kolkata")
    private val daily = Alarm(label = "Work", schedule = Schedule(WallTime(7, 0), RepeatDays.EVERY_DAY))

    @After
    fun close() = graph.close()

    private suspend fun saveDaily(alarm: Alarm = daily) =
        graph.repository.save(alarm) { AlarmOccurrence.next(it, now, zone) }

    @Test
    fun saveStoresAlarmAndOccurrenceTogether() = runTest {
        val (saved, occurrence) = saveDaily()
        assertTrue(saved.id.value > 0)
        assertEquals(saved.id, occurrence!!.alarmId)
        assertEquals(Instant.parse("2027-01-04T01:30:00Z"), occurrence.deadline)
        assertEquals(occurrence, graph.repository.pendingDeadline(saved.id))
    }

    @Test
    fun editSupersedesPendingOccurrence() = runTest {
        val (saved, first) = saveDaily()
        val (_, second) = saveDaily(saved.copy(schedule = Schedule(WallTime(8, 0), RepeatDays.EVERY_DAY)))
        assertEquals(OccurrenceState.CANCELLED, graph.repository.occurrence(first!!.id)!!.state)
        assertEquals(second!!.id, graph.repository.pendingDeadline(saved.id)!!.id)
    }

    @Test
    fun replacePendingKeepsActiveSnooze() = runTest {
        val (saved, occurrence) = saveDaily()
        val snoozed = occurrence!!.copy(state = OccurrenceState.SNOOZED, snoozeUntil = now.plusSeconds(540))
        graph.repository.updateOccurrence(snoozed)
        val next = AlarmOccurrence.next(saved, now.plusSeconds(86_400), zone)
        graph.repository.replacePending(saved.id, next, OccurrenceState.CANCELLED)
        assertEquals(OccurrenceState.SNOOZED, graph.repository.occurrence(occurrence.id)!!.state)
    }

    @Test
    fun mirrorFollowsEveryWriteIncludingSnooze() = runTest {
        val (saved, occurrence) = saveDaily()
        assertEquals(listOf(saved), graph.mirror.read().map { it.alarm })
        val until = now.plusSeconds(540)
        graph.repository.updateOccurrence(occurrence!!.copy(state = OccurrenceState.SNOOZED, snoozeUntil = until))
        assertEquals(until, graph.mirror.read().single().snoozeUntil)
        graph.repository.delete(saved.id)
        assertTrue(graph.mirror.read().isEmpty())
    }

    @Test
    fun corruptOrMissingMirrorReadsEmpty() {
        val dir = File(context.cacheDir, "corrupt").apply { mkdirs() }
        val file = File(dir, AlarmMirror.FILE_NAME)
        val mirror = AlarmMirror.forFile(AtomicFile(file))
        assertTrue(mirror.read().isEmpty())
        file.writeText("{not json")
        assertTrue(mirror.read().isEmpty())
    }

    @Test
    fun restoreRebuildsAlarmTableFromMirror() = runTest {
        val (saved, _) = saveDaily()
        graph.database.clearAllTables() // simulate a lost or rebuilt database
        assertEquals(1, graph.restorer.restoreIfDatabaseEmpty())
        assertEquals(saved, graph.repository.alarm(saved.id))
        assertEquals(0, graph.restorer.restoreIfDatabaseEmpty()) // no-op once the table has rows
    }

    @Test
    fun exportWritesJsonAndCsv() = runTest {
        val (saved, occurrence) = saveDaily(daily.copy(label = "Gym, \"early\""))
        graph.executions.recordFire(
            occurrence!!.id,
            ExecutionKind.DEADLINE,
            occurrence.deadline,
            occurrence.deadline.plusMillis(250),
            0
        )
        val out = ByteArrayOutputStream()
        DataExporter(
            graph.database.alarmDao(),
            graph.database.occurrenceDao(),
            graph.database.executionDao(),
            graph.database.userPrefDao()
        ).writeZip(out, now)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes().toString(Charsets.UTF_8) }
        }
        assertEquals(
            setOf("alarms.json", "preferences.json", "alarm_occurrences.csv", "alarm_executions.csv", "manifest.json"),
            entries.keys
        )
        assertTrue(entries.getValue("alarms.json").contains("\"time\": \"07:00\""))
        assertTrue(entries.getValue("alarms.json").contains("\"id\": ${saved.id.value}"))
        assertTrue(entries.getValue("alarm_executions.csv").lines()[1].endsWith(",250"))
    }

    @Test
    fun csvQuotesSpecialCharacters() {
        val csv = DataExporter.csv(listOf("a", "b"), listOf(listOf("x,y", "say \"hi\"")))
        assertEquals("a,b\r\n\"x,y\",\"say \"\"hi\"\"\"\r\n", csv)
    }

    @Test
    fun wipeDeletesDataKeyAndMirror() = runTest {
        saveDaily()
        val keys = FakeDatabaseKeyStore()
        DataWiper(context, graph.database, keys, graph.mirror).wipe()
        assertTrue(keys.destroyed)
        assertTrue(graph.mirror.read().isEmpty())
        assertTrue(!graph.database.isOpen)
    }

    @Test
    fun unknownOccurrenceIsNull() = runTest {
        assertNull(graph.repository.occurrence(999))
        assertNull(graph.repository.alarm(AlarmId(999)))
    }
}
