package com.smartalarm.feature.ringing

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.alarm.receiver.AlarmActionReceiver
import com.smartalarm.core.alarm.ringing.RingingState
import com.smartalarm.core.designsystem.SmartAlarmTheme
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen ringing screen (task 1.6). Shown over the lock screen, before the first unlock too. The alarm comes
 * from the intent (no database read, D9). Buttons send the same broadcasts as the notification actions, so there
 * is one snooze path and one dismiss path.
 */
@AndroidEntryPoint
class RingingActivity : ComponentActivity() {
    @Inject lateinit var ringingState: RingingState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val ring = RingContext.from(intent)
        if (ring == null) {
            finish()
            return
        }
        // Close when ringing stops (snooze, dismiss, timeout, or a newer alarm handled elsewhere).
        lifecycleScope.launch {
            ringingState.ringing.drop(1).first { it == null }
            finish()
        }
        setContent {
            SmartAlarmTheme {
                RingingScreen(
                    ring = ring,
                    onSnooze = { send(AlarmActionReceiver.ACTION_SNOOZE, ring) },
                    onDismiss = { send(AlarmActionReceiver.ACTION_DISMISS, ring) }
                )
            }
        }
    }

    private fun send(action: String, ring: RingContext) {
        sendBroadcast(AlarmActionReceiver.intent(this, action, ring))
        finish()
    }
}

@Composable
fun RingingScreen(ring: RingContext, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(
            Modifier.padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
                style = MaterialTheme.typography.displayLarge
            )
            Text(
                ring.label.ifBlank { stringResource(R.string.ringing_default_label) },
                style = MaterialTheme.typography.headlineSmall
            )
            if (ring.canSnooze) {
                Button(
                    onClick = onSnooze,
                    modifier = Modifier.fillMaxWidth().height(72.dp).testTag("snooze")
                ) {
                    Text(stringResource(R.string.ringing_snooze, ring.snooze.lengthMinutes))
                }
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().height(72.dp).testTag("dismiss")
            ) {
                Text(stringResource(R.string.ringing_dismiss))
            }
        }
    }
}
