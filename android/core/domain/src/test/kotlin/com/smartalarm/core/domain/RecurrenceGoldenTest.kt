package com.smartalarm.core.domain

import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs every case in `shared-spec/recurrence-cases.json` (task 1.3). iOS runs the same file (task 1.14). */
class RecurrenceGoldenTest {

    @Serializable
    private data class SpecAlarm(val hour: Int, val minute: Int, val repeatDays: List<String>)

    @Serializable
    private data class SpecCase(
        val id: String,
        val description: String,
        val alarm: SpecAlarm,
        val now: String,
        val zone: String,
        val expected: String,
        val expectedLocal: String
    )

    @Serializable
    private data class SpecFile(val version: Int, val semantics: List<String>, val cases: List<SpecCase>)

    private val spec: SpecFile by lazy {
        val dir = System.getProperty("sharedSpecDir") ?: error("sharedSpecDir system property not set")
        Json.decodeFromString(SpecFile.serializer(), File(dir, "recurrence-cases.json").readText())
    }

    private fun day(code: String): DayOfWeek = when (code) {
        "MON" -> DayOfWeek.MONDAY
        "TUE" -> DayOfWeek.TUESDAY
        "WED" -> DayOfWeek.WEDNESDAY
        "THU" -> DayOfWeek.THURSDAY
        "FRI" -> DayOfWeek.FRIDAY
        "SAT" -> DayOfWeek.SATURDAY
        "SUN" -> DayOfWeek.SUNDAY
        else -> error("unknown day $code")
    }

    @Test
    fun specHasCases() {
        assertEquals(1, spec.version)
        assertTrue("expected at least 30 cases", spec.cases.size >= 30)
    }

    @Test
    fun everyGoldenCasePasses() {
        val failures = spec.cases.mapNotNull { case ->
            val schedule = Schedule(
                WallTime(case.alarm.hour, case.alarm.minute),
                RepeatDays.of(case.alarm.repeatDays.map(::day).toSet())
            )
            val actual = schedule.nextOccurrence(Instant.parse(case.now), ZoneId.of(case.zone))
            if (actual == Instant.parse(case.expected)) null else "${case.id}: expected ${case.expected}, got $actual"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
