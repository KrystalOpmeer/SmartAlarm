package com.smartalarm.feature.alarms

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartalarm.core.domain.Alarm
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

@Composable
fun AlarmListRoute(onOpenSettings: () -> Unit, viewModel: AlarmListViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RequestNotificationPermissionOnce()
    AlarmListScreen(
        state = state,
        onAdd = viewModel::startNew,
        onEdit = viewModel::edit,
        onToggle = viewModel::toggle,
        onOpenSettings = onOpenSettings,
        onMessageShown = viewModel::messageShown
    )
    state.editing?.let { alarm ->
        AlarmEditorDialog(
            initial = alarm,
            onSave = viewModel::save,
            onDelete = viewModel::delete,
            onDismiss = viewModel::cancelEdit
        )
    }
}

/**
 * Notifications are needed for the ringing notification and its full-screen screen (API 33+). Full permission
 * onboarding and persistent warnings are task 1.9; this is the minimum for the alarm to show.
 */
@Composable
private fun RequestNotificationPermissionOnce() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(
    state: AlarmListState,
    onAdd: () -> Unit,
    onEdit: (Alarm) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onMessageShown: () -> Unit
) {
    val snackbar = remember { SnackbarHostState() }
    val failedText = stringResource(R.string.alarms_schedule_failed)
    LaunchedEffect(state.message) {
        if (state.message != null) {
            snackbar.showSnackbar(failedText)
            onMessageShown()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.alarms_title)) },
                actions = { TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.alarms_settings)) } }
            )
        },
        floatingActionButton = {
            val addLabel = stringResource(R.string.alarms_add)
            FloatingActionButton(onClick = onAdd, modifier = Modifier.semantics { contentDescription = addLabel }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!state.canScheduleExact) {
                Text(
                    stringResource(R.string.alarms_exact_alarm_warning),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp)
                )
            }
            if (state.alarms.isEmpty()) {
                Text(stringResource(R.string.alarms_empty), modifier = Modifier.padding(24.dp))
            }
            LazyColumn {
                items(state.alarms, key = { it.id.value }) { alarm ->
                    AlarmRow(alarm, on = state.isOn(alarm), onEdit = {
                        onEdit(alarm)
                    }, onToggle = { onToggle(alarm, it) })
                }
            }
        }
    }
}

@Composable
private fun AlarmRow(alarm: Alarm, on: Boolean, onEdit: () -> Unit, onToggle: (Boolean) -> Unit) {
    val time = formatTime(alarm)
    val toggleLabel = stringResource(if (on) R.string.alarms_turn_off else R.string.alarms_turn_on, time)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(time, style = MaterialTheme.typography.headlineMedium)
            val summary = listOf(alarm.label, repeatSummary(alarm)).filter { it.isNotBlank() }.joinToString(" · ")
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(
            checked = on,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = toggleLabel }
        )
    }
}

fun formatTime(alarm: Alarm): String = LocalTime.of(alarm.schedule.time.hour, alarm.schedule.time.minute)
    .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
private fun repeatSummary(alarm: Alarm): String {
    val days = alarm.schedule.repeat.days()
    val locale = LocalConfiguration.current.locales[0]
    return when {
        days.isEmpty() -> stringResource(R.string.alarms_once)
        days.size == DayOfWeek.entries.size -> stringResource(R.string.alarms_every_day)
        else -> days.joinToString(" ") { it.getDisplayName(TextStyle.SHORT, locale) }
    }
}
