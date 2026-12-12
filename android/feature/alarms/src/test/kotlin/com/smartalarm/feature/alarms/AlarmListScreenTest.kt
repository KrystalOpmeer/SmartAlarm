package com.smartalarm.feature.alarms

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartalarm.core.domain.Alarm
import com.smartalarm.core.domain.AlarmId
import com.smartalarm.core.domain.RepeatDays
import com.smartalarm.core.domain.Schedule
import com.smartalarm.core.domain.WallTime
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en")
class AlarmListScreenTest {
    @get:Rule val compose = createComposeRule()

    private val work = Alarm(id = AlarmId(1), label = "Work", schedule = Schedule(WallTime(7, 0), RepeatDays.WEEKDAYS))

    @Test
    fun rowShowsTimeLabelAndAccessibleSwitch() {
        var toggled: Pair<Alarm, Boolean>? = null
        compose.setContent {
            AlarmListScreen(
                state = AlarmListState(alarms = listOf(work)),
                onAdd = {},
                onEdit = {},
                onToggle = { a, on -> toggled = a to on },
                onOpenSettings = {},
                onMessageShown = {}
            )
        }
        compose.onNodeWithText(formatTime(work)).assertExists()
        compose.onNodeWithText("Work", substring = true).assertExists()
        val switch = compose.onNodeWithContentDescription("Turn off the ${formatTime(work)} alarm")
        switch.assertIsOn()
        switch.performClick()
        assertEquals(work to false, toggled)
    }

    @Test
    fun optimisticToggleShowsPendingValue() {
        compose.setContent {
            AlarmListScreen(
                state = AlarmListState(alarms = listOf(work), pendingToggles = mapOf(work.id to false)),
                onAdd = {},
                onEdit = {},
                onToggle = { _, _ -> },
                onOpenSettings = {},
                onMessageShown = {}
            )
        }
        compose.onNodeWithContentDescription("Turn on the ${formatTime(work)} alarm").assertIsOff()
    }

    @Test
    fun emptyStateAndAddButton() {
        var added = false
        compose.setContent {
            AlarmListScreen(
                state = AlarmListState(),
                onAdd = { added = true },
                onEdit = {},
                onToggle = { _, _ -> },
                onOpenSettings = {},
                onMessageShown = {}
            )
        }
        compose.onNodeWithText("No alarms yet", substring = true).assertExists()
        compose.onNodeWithContentDescription("Add alarm").performClick()
        assertTrue(added)
    }

    @Test
    fun editorSavesChosenRepeatDaysAndLabel() {
        var saved: Alarm? = null
        compose.setContent {
            AlarmEditorDialog(initial = AlarmEditorDefaults.newAlarm(), onSave = {
                saved = it
            }, onDelete = {}, onDismiss = {})
        }
        compose.onNodeWithContentDescription(
            "Saturday, does not repeat"
        ).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Monday, repeats").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
        val days = saved!!.schedule.repeat.days()
        assertEquals(
            setOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY),
            days
        )
        assertEquals(WallTime(7, 0), saved?.schedule?.time)
        assertTrue(saved?.enabled == true)
    }
}
