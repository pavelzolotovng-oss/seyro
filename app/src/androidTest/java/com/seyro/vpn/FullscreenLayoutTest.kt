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
            val target = rule.onNode(hasText(label) and hasClickAction())
            target.assertExists()
            if (!target.isDisplayed()) target.performScrollTo()
            target.assertIsDisplayed().assertHasClickAction().performClick()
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
        val updateLabels = listOf("Проверить обновления", "Скачать APK", "Установить обновление")
        val updateAction = updateLabels.map { hasText(it) and hasClickAction() }.reduce { a, b -> a or b }
        rule.waitUntil(30000) {
            rule.onAllNodes(updateAction and isEnabled()).fetchSemanticsNodes().size == 1
        }
        rule.onAllNodes(updateAction).assertCountEquals(1)
        val updateNode = rule.onNode(updateAction)
        updateNode.performScrollTo().assertIsDisplayed().assertIsEnabled()
        val label = updateLabels.single { rule.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        visible(label)
        rule.onAllNodesWithText("Номер сборки:", substring = true).assertCountEquals(0)
        visible("История версий")
        navigate("История версий")
        val expectedVersion = rule.activity.packageManager.getPackageInfo(rule.activity.packageName, 0).versionName
        rule.onNodeWithText("SEYRO $expectedVersion", useUnmergedTree = true).assertIsDisplayed()
        visible("Что нового")
        rule.onNodeWithContentDescription("Закрыть").assertIsDisplayed().assertHasClickAction().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Что нового").assertDoesNotExist()
        visible("Журнал диагностики")
        navigate("Исключения приложений")
        val pm = rule.activity.packageManager
        val apps = pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.filter { it != rule.activity.packageName }.distinct()
        assertTrue("No launcher apps available for icon test", apps.isNotEmpty())
        val pkg = apps.first()
        rule.onNodeWithText("Поиск приложения").performTextInput(pkg)
        rule.waitUntil(10000) { rule.onAllNodesWithTag("app-icon:$pkg", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("app-icon:$pkg", useUnmergedTree = true).assertIsDisplayed()
        val prefs = rule.activity.getSharedPreferences("vpn_settings", android.content.Context.MODE_PRIVATE)
        val before = prefs.getStringSet("excluded_apps", emptySet())!!.toSet()
        val checkbox = rule.onNodeWithTag("app-exclusion:$pkg")
        try {
            checkbox.performClick()
            rule.runOnIdle { assertEquals(pkg !in before, pkg in prefs.getStringSet("excluded_apps", emptySet())!!) }
            checkbox.performClick()
            rule.runOnIdle { assertEquals(before, prefs.getStringSet("excluded_apps", emptySet())) }
        } finally {
            prefs.edit().putStringSet("excluded_apps", before).commit()
        }
        navigate("Назад к настройкам")
        navigate("Журнал диагностики")
        visible("Копировать")
        visible("Очистить")
        navigate("Серверы")
        navigate("Главная")
        visible("SEYRO VPN")
    }
}

class UpdateProgressLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun progressStates() {
        val fraction = androidx.compose.runtime.mutableStateOf<Float?>(0.65f)
        rule.runOnUiThread {
            val view = androidx.compose.ui.platform.ComposeView(rule.activity)
            view.setContent {
                androidx.compose.material3.MaterialTheme {
                    UpdateDownloadProgress(fraction.value)
                }
            }
            rule.activity.setContentView(view)
        }
        val node = rule.onNodeWithText("Загрузка APK — 65%")
        node.assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
            androidx.compose.ui.semantics.ProgressBarRangeInfo(0.65f, 0f..1f)
        )).assertExists()
        rule.onAllNodes(hasClickAction()).assertCountEquals(0)
        rule.runOnIdle { fraction.value = 1f }
        rule.onNodeWithText("Загрузка APK — 100%").assertIsDisplayed()
        rule.runOnIdle { fraction.value = null }
        rule.onNodeWithText("Загрузка APK…").assertIsDisplayed()
    }
}
