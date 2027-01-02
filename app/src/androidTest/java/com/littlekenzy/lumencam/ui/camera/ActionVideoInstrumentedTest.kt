package com.littlekenzy.lumencam.ui.camera

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.littlekenzy.lumencam.designsystem.components.ShutterButton
import com.littlekenzy.lumencam.designsystem.components.ShutterVisual
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionVideoInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun motionButtonShowsSelectionAndLocksForRecording() {
        val active = mutableStateOf(false)
        val locked = mutableStateOf(false)
        compose.setContent {
            ActionModeButton(active.value, !locked.value, 0f) { active.value = !active.value }
        }
        val toggle = compose.onNodeWithContentDescription("运动模式")
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        compose.runOnIdle { locked.value = true }
        toggle.assertIsNotEnabled().assertIsOn()
    }

    @Test fun tappingOnceStartsAndOnceStops() {
        val recording = mutableStateOf(false)
        var count = 0
        compose.setContent {
            ShutterButton(
                visual = if (recording.value) ShutterVisual.RECORDING else ShutterVisual.VIDEO,
                onClick = { count++; recording.value = !recording.value },
                contentDescription = if (recording.value) "停止录制" else "开始录制",
            )
        }
        compose.onNodeWithContentDescription("开始录制").performTouchInput { click() }
        compose.onNodeWithContentDescription("停止录制").performTouchInput { click() }
        compose.onNodeWithContentDescription("开始录制").assertExists()
        compose.runOnIdle { assertEquals(2, count) }
    }
}
