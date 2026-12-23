package com.littlekenzy.lumencam

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.components.GlassPanel
import com.littlekenzy.lumencam.designsystem.glass.GlassRegistry
import com.littlekenzy.lumencam.designsystem.glass.LocalGlassRegistry
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.ui.camera.cameraCardHitArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GlassRegistryInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyOutsideTapsDismissTheCameraCard() {
        var dismissed = 0
        var pressed = 0
        compose.setContent {
            Box(Modifier.size(220.dp,180.dp).testTag("host"), contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().clickable { dismissed++ })
                GlassPanel(
                    modifier = Modifier.size(180.dp,140.dp).cameraCardHitArea(),
                    cornerRadius = 32.dp, contentPadding = PaddingValues(12.dp),
                ) {
                    Box(Modifier.size(48.dp).clickable { pressed++ })
                }
            }
        }
        val host = compose.onNodeWithTag("host")
        fun point(x: Int, y: Int) = with(compose.density) { Offset(x.dp.toPx(),y.dp.toPx()) }
        host.performTouchInput {
            click(point(22,90))
            click(point(198,90))
            click(point(110,22))
            click(point(110,158))
            click(point(110,90))
            click(point(51,51))
            swipe(point(22,90),point(2,90))
        }
        compose.runOnIdle {
            assertEquals(0, dismissed)
            assertEquals(1, pressed)
        }
        host.performTouchInput { click(point(5,90)) }
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun sameLabelButtonsSurviveAndDisposeIndependently() {
        val registry = GlassRegistry()
        val open = mutableStateOf(true)
        val second = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalGlassRegistry provides registry) {
                if (open.value) {
                    GlassPanel(
                        modifier = Modifier.padding(12.dp).size(160.dp, 80.dp),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Row {
                            Box(Modifier.size(44.dp).liquidGlass(CircleShape, true, glassKey = "flip"))
                            if (second.value) {
                                Box(Modifier.padding(start = 8.dp).size(44.dp).liquidGlass(CircleShape, true, glassKey = "flip"))
                            }
                        }
                    }
                }
            }
        }
        compose.runOnIdle {
            val lenses = registry.regions.values.toList()
            assertEquals(3, lenses.size)
            val panel = lenses.single { it.layer == 0 }
            val buttons = lenses.filter { it.layer == 1 }.sortedBy { it.bounds.left }
            assertEquals(2, buttons.size)
            assertTrue(buttons.first().bounds.right < buttons.last().bounds.left)
            with(compose.density) {
                assertEquals(160.dp.toPx(), panel.bounds.width, 1f)
                for (button in buttons) {
                    assertEquals(44.dp.toPx(), button.bounds.width, 1f)
                    assertEquals(22.dp.toPx(), button.cornerRadiusPx, 1f)
                }
            }
            second.value = false
        }
        compose.runOnIdle {
            assertEquals(2, registry.regions.size)
            open.value = false
        }
        compose.runOnIdle { assertTrue(registry.regions.isEmpty()) }
    }
}
