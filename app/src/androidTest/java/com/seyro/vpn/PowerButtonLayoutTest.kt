package com.seyro.vpn

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PowerButtonLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun labelsFitWithoutClipping() {
        val scale = mutableStateOf(1f)
        val bold = mutableStateOf(false)
        val width = mutableStateOf(120)
        val label = mutableStateOf("Подключить")
        rule.runOnUiThread {
            rule.activity.setContent {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, scale.value)) {
                    MaterialTheme {
                        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (bold.value) FontWeight.Bold else FontWeight.Medium
                        )) {
                            Box(Modifier.width(width.value.dp)) { PowerButtonLabel(label.value) }
                        }
                    }
                }
            }
        }
        for (s in listOf(1f, 1.15f, 1.3f, 1.5f, 2f))
            for (b in listOf(false, true))
                for (w in listOf(56, 72, 96, 120, 180))
                    for (name in listOf("Подключить", "Отключить", "Настроить", "Главная", "Серверы", "Подписка", "Настройки")) {
                        rule.runOnIdle { scale.value = s; bold.value = b; width.value = w; label.value = name }
                        val layouts = mutableListOf<TextLayoutResult>()
                        rule.onNodeWithText(name).assertIsDisplayed()
                            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                                assertTrue(action(layouts))
                            }
                        val result = layouts.single()
                        assertEquals(1, result.lineCount)
                        assertFalse("Clipped: $name scale=$s bold=$b width=$w", result.hasVisualOverflow)
                    }
    }
}
