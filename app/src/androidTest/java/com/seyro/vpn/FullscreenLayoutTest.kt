package com.seyro.vpn

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FullscreenLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun productionScreens() {
        val args = InstrumentationRegistry.getArguments()
        rule.runOnIdle {
            val c = rule.activity.resources.configuration
            assertEquals(args.getString("width")!!.toInt(), c.screenWidthDp)
            assertEquals(args.getString("scale")!!.toFloat(), c.fontScale, 0.01f)
            assertEquals(args.getString("weight")!!.toInt(), c.fontWeightAdjustment)
            assertEquals(if (args.getString("night") == "yes") Configuration.UI_MODE_NIGHT_YES
                else Configuration.UI_MODE_NIGHT_NO, c.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        }
        fun visible(text: String) {
            val node = rule.onNodeWithText(text, useUnmergedTree = true)
            node.performScrollTo()
            node.assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                assertTrue(action(layouts))
            }
            assertTrue(layouts.isNotEmpty())
            layouts.forEach { assertFalse("Overflow: $text", it.hasVisualOverflow) }
        }
        fun navigate(label: String) {
            rule.onAllNodesWithText(label).onFirst().performClick()
            rule.waitForIdle()
        }
        visible("SEYRO VPN")
        rule.onNodeWithContentDescription("Аккаунт").assertIsDisplayed().assertHasClickAction().performClick()
        rule.waitForIdle()
        visible("Личный кабинет")
        visible("Продолжить через Telegram")
        navigate("Подписка")
        val saved = rule.onAllNodesWithText("Обновить подписку").fetchSemanticsNodes().isNotEmpty()
        visible(if (saved) "Обновить подписку" else "Сохранить")
        navigate("Настройки")
        visible("Проверить обновления")
        visible("Журнал диагностики")
        navigate("Журнал диагностики")
        visible("Копировать")
        visible("Очистить")
        navigate("Серверы")
        navigate("Главная")
        visible("SEYRO VPN")
    }
}
