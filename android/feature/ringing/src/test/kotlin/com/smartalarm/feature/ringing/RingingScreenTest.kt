package com.smartalarm.feature.ringing

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.alarm.RingContext
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.ExecutionKind
import com.smartalarm.core.domain.SnoozePolicy
import com.smartalarm.core.domain.VibrationPattern
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en")
class RingingScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun ring(count: Int) = RingContext(
        alarmId = AlarmId(1),
        occurrenceId = 2,
        kind = ExecutionKind.DEADLINE,
        triggerAt = Instant.EPOCH,
        label = "Work",
        soundUri = null,
        vibration = VibrationPattern.STANDARD,
        snooze = SnoozePolicy(9, 2),
        snoozeCount = count
    )

    @Test
    fun snoozeAndDismissCallBack() {
        val calls = mutableListOf<String>()
        compose.setContent {
            RingingScreen(ring(0), onSnooze = { calls += "snooze" }, onDismiss = { calls += "dismiss" })
        }
        compose.onNodeWithText("Work").assertExists()
        compose.onNodeWithText("Snooze for 9 min").assertExists()
        compose.onNodeWithTag("snooze").performClick()
        compose.onNodeWithTag("dismiss").performClick()
        assertEquals(listOf("snooze", "dismiss"), calls)
    }

    @Test
    fun noSnoozeAtLimit() {
        compose.setContent { RingingScreen(ring(2), onSnooze = {}, onDismiss = {}) }
        compose.onNodeWithTag("snooze").assertDoesNotExist()
        compose.onNodeWithTag("dismiss").assertExists()
    }
}
