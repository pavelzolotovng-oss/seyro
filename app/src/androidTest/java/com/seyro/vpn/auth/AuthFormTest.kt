package com.seyro.vpn.auth

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.seyro.vpn.MainActivity
import org.junit.Rule
import org.junit.Test

class AuthFormTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun registrationRequiresMatchingPasswords() {
        rule.onNodeWithContentDescription("Аккаунт").performClick()
        rule.onNodeWithText("Вход по электронной почте").performScrollTo().performClick()
        rule.onNodeWithTag("auth_switch").performScrollTo().performClick()
        rule.onNodeWithTag("auth_email").performScrollTo().performTextInput("test@example.com")
        rule.onNodeWithTag("auth_password").performScrollTo().performTextInput("Example123!")
        rule.onNodeWithTag("auth_confirmation").performScrollTo().performTextInput("different")
        rule.onNodeWithText("Пароли не совпадают").assertExists()
        rule.onNodeWithTag("auth_submit").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("auth_confirmation").performTextReplacement("Example123!")
        rule.onNodeWithText("Пароли не совпадают").assertDoesNotExist()
        rule.onNodeWithTag("auth_submit").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("auth_switch").performScrollTo().performClick()
        rule.onNodeWithTag("auth_confirmation").assertDoesNotExist()
    }
}
