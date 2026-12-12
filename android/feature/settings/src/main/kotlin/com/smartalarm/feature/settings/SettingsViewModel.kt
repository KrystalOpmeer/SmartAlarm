package com.smartalarm.feature.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartalarm.core.alarm.usecase.DeleteAllData
import com.smartalarm.core.data.di.IoDispatcher
import com.smartalarm.core.data.export.DataExporter
import com.smartalarm.core.domain.TimeSource
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SettingsEvent { EXPORTED, EXPORT_FAILED, DELETED }

/** Export and delete-all (F10, task 1.11). */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val exporter: DataExporter,
    private val deleteAllData: DeleteAllData,
    private val time: TimeSource,
    @IoDispatcher private val io: CoroutineDispatcher
) : ViewModel() {
    private val events = MutableStateFlow<SettingsEvent?>(null)
    val event: StateFlow<SettingsEvent?> = events.asStateFlow()

    @Suppress("SwallowedException") // reported to the user as EXPORT_FAILED; the file may hold personal data, so no log
    fun export(resolver: ContentResolver, target: Uri) {
        viewModelScope.launch {
            val ok = withContext(io) {
                try {
                    resolver.openOutputStream(target)?.use { exporter.writeZip(it, time.now()) } != null
                } catch (e: IOException) {
                    false
                }
            }
            events.value = if (ok) SettingsEvent.EXPORTED else SettingsEvent.EXPORT_FAILED
        }
    }

    fun deleteAll() {
        viewModelScope.launch {
            withContext(io) { deleteAllData() }
            events.value = SettingsEvent.DELETED
        }
    }

    fun eventHandled() {
        events.value = null
    }
}
