package com.smartalarm.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Migration test harness (task 1.4). Exported schemas in `core/database/schemas` are the contract:
 *
 * - every version 1..VERSION has an exported schema;
 * - every step n -> n+1 has a migration in [Migrations.ALL];
 * - migrating from v1 to the current version keeps the data and matches the exported schema.
 *
 * When v2 arrives (task 2.15), add a `migrate1To2` test that inserts v1 rows, migrates and checks them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MigrationTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    // Driver-based helper: the SupportSQLite-based one rejects Windows database paths, so local runs on Windows
    // and CI on Linux use the same code path.
    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath(TEST_DB),
        driver = AndroidSQLiteDriver(),
        databaseClass = SmartAlarmDatabase::class
    )

    private val schemaDir = File("schemas/${SmartAlarmDatabase::class.java.name}")

    @Test
    fun everyVersionHasAnExportedSchema() {
        for (version in 1..SmartAlarmDatabase.VERSION) {
            assertTrue("missing schema $version.json", File(schemaDir, "$version.json").isFile)
        }
    }

    @Test
    fun everyStepHasAMigration() {
        val steps = Migrations.ALL.map { it.startVersion to it.endVersion }.toSet()
        for (from in 1 until SmartAlarmDatabase.VERSION) {
            assertTrue("no migration $from -> ${from + 1}", (from to from + 1) in steps)
        }
    }

    @Test
    fun v1CreatesAndKeepsAlarmRows() {
        helper.createDatabase(1).use { db ->
            db.execSQL(
                "INSERT INTO alarm (id, label, category, hour, minute, repeat_mask, sound_uri, vibration, " +
                    "smart_window_min, enabled, snooze_min, snooze_max) " +
                    "VALUES (1, 'Work', NULL, 7, 0, 31, NULL, 'STANDARD', 0, 1, 9, 3)"
            )
        }
        val migrated = helper.runMigrationsAndValidate(SmartAlarmDatabase.VERSION, Migrations.ALL.toList())
        migrated.prepare("SELECT label, repeat_mask FROM alarm WHERE id = 1").use { statement ->
            assertTrue(statement.step())
            assertEquals("Work", statement.getText(0))
            assertEquals(31, statement.getInt(1))
        }
        migrated.close()
    }

    @Test
    fun roomOpensMigratedDatabase() {
        helper.createDatabase(1).close()
        val context = instrumentation.targetContext
        val room = Room.databaseBuilder(context, SmartAlarmDatabase::class.java, TEST_DB)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        room.openHelper.writableDatabase // triggers Room's own schema validation
        room.close()
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}
