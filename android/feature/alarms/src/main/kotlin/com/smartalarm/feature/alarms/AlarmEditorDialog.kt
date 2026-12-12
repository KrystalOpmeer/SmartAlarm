package com.smartalarm.feature.alarms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.WallTime
import java.time.DayOfWeek
import java.time.format.TextStyle

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AlarmEditorDialog(initial: Alarm, onSave: (Alarm) -> Unit, onDelete: (Alarm) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val timeState = rememberTimePickerState(
        initialHour = initial.schedule.time.hour,
        initialMinute = initial.schedule.time.minute,
        is24Hour = android.text.format.DateFormat.is24HourFormat(context)
    )
    var repeat by remember { mutableStateOf(initial.schedule.repeat) }
    var label by remember { mutableStateOf(initial.label) }
    val locale = LocalConfiguration.current.locales[0]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (initial.id.isNew) R.string.editor_new_title else R.string.editor_edit_title))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimePicker(state = timeState)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayOfWeek.entries.forEach { day ->
                        val name = day.getDisplayName(TextStyle.SHORT, locale)
                        val fullName = day.getDisplayName(TextStyle.FULL, locale)
                        val selected = day in repeat
                        val description = stringResource(
                            if (selected) R.string.editor_day_on else R.string.editor_day_off,
                            fullName
                        )
                        FilterChip(
                            selected = selected,
                            onClick = { repeat = repeat.with(day, !selected) },
                            label = { Text(name) },
                            modifier = Modifier.semantics { contentDescription = description }
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(Alarm.MAX_LABEL_LENGTH) },
                    label = { Text(stringResource(R.string.editor_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!initial.id.isNew) {
                    TextButton(onClick = { onDelete(initial) }) { Text(stringResource(R.string.editor_delete)) }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
                TextButton(onClick = {
                    onSave(
                        initial.copy(
                            label = label.trim(),
                            schedule = Schedule(WallTime(timeState.hour, timeState.minute), repeat),
                            enabled = true
                        )
                    )
                }) { Text(stringResource(R.string.editor_save)) }
            }
        }
    )
}
