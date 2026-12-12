package com.smartalarm.core.data.export

import android.content.Context
import com.smartalarm.core.data.mirror.AlarmMirror
import com.smartalarm.core.database.SmartAlarmDatabase
import com.smartalarm.core.database.key.DatabaseKeyStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * "Delete all my data" (F10, D10): empties and deletes the database, destroys its key and deletes the alarm
 * mirror. Cancelling the OS alarms first is the caller's job (`DeleteAllData` in `core:alarm`), because this
 * module cannot reach the scheduler. The database is closed afterwards, so the app must restart.
 */
class DataWiper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: SmartAlarmDatabase,
    private val keyStore: DatabaseKeyStore,
    private val mirror: AlarmMirror
) {
    fun wipe() {
        database.clearAllTables()
        database.close()
        context.deleteDatabase(SmartAlarmDatabase.NAME)
        keyStore.destroy()
        mirror.delete()
    }
}
