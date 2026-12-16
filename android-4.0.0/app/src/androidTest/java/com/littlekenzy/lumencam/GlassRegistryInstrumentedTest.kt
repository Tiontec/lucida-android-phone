package com.littlekenzy.lumencam

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.components.GlassPanel
import com.littlekenzy.lumencam.designsystem.glass.GlassRegistry
import com.littlekenzy.lumencam.designsystem.glass.LocalGlassRegistry
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GlassRegistryInstrumentedTest {
    @get:Rule val compose = createComposeRule()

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
