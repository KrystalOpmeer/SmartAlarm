package com.smartalarm.feature.alarms

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartalarm.core.alarm.scheduler.AlarmScheduler
import com.smartalarm.core.alarm.usecase.DeleteAlarm
import com.smartalarm.core.alarm.usecase.SaveAlarm
import com.smartalarm.core.alarm.usecase.SetAlarmEnabled
import com.smartalarm.core.data.AlarmRepository
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class AlarmListState(
    val alarms: List<Alarm> = emptyList(),
    /** Alarms whose switch the user just flipped, shown flipped until the save completes (optimistic UI, D9). */
    val pendingToggles: Map<AlarmId, Boolean> = emptyMap(),
    val editing: Alarm? = null,
    val message: AlarmMessage? = null,
    val canScheduleExact: Boolean = true
) {
    fun isOn(alarm: Alarm): Boolean = pendingToggles[alarm.id] ?: alarm.enabled
}

enum class AlarmMessage { SCHEDULE_FAILED, TOGGLE_FAILED }

/** Minimal list and editor for P1 (enough to create, toggle and delete); full UI is task 1.8. */
@HiltViewModel
class AlarmListViewModel @Inject constructor(
    repository: AlarmRepository,
    private val saveAlarm: SaveAlarm,
    private val setEnabled: SetAlarmEnabled,
    private val deleteAlarm: DeleteAlarm,
    private val scheduler: AlarmScheduler
) : ViewModel() {
    private val local = MutableStateFlow(AlarmListState())

    val state: StateFlow<AlarmListState> = combine(repository.observeAlarms(), local) { alarms, ui ->
        ui.copy(alarms = alarms, canScheduleExact = scheduler.canScheduleExactAlarms())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AlarmListState())

    fun startNew() = local.update { it.copy(editing = AlarmEditorDefaults.newAlarm()) }

    fun edit(alarm: Alarm) = local.update { it.copy(editing = alarm) }

    fun cancelEdit() = local.update { it.copy(editing = null) }

    fun save(alarm: Alarm) {
        local.update { it.copy(editing = null) }
        viewModelScope.launch {
            val result = saveAlarm(alarm)
            if (alarm.enabled && !result.armed) local.update { it.copy(message = AlarmMessage.SCHEDULE_FAILED) }
        }
    }

    fun toggle(alarm: Alarm, on: Boolean) {
        local.update { it.copy(pendingToggles = it.pendingToggles + (alarm.id to on)) }
        viewModelScope.launch {
            val result = runCatching { setEnabled(alarm.id, on) }.getOrNull()
            local.update {
                val failed = result == null || (on && !result.armed)
                it.copy(
                    pendingToggles = it.pendingToggles - alarm.id,
                    message = if (failed) AlarmMessage.TOGGLE_FAILED else it.message
                )
            }
        }
    }

    fun delete(alarm: Alarm) {
        local.update { it.copy(editing = null) }
        viewModelScope.launch { deleteAlarm(alarm.id) }
    }

    fun messageShown() = local.update { it.copy(message = null) }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
