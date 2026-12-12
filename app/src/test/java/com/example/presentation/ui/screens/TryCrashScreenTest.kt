package com.example.presentation.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.ui.theme.CrashIntelligenceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** قيمة فورية بلا حساب: مثال جاهز، لصق، صدق عند عدم التعرف، ودعوة الحساب. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class TryCrashScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sampleButtonExplainsImmediatelyAndOffersAccount() {
        var createAccountCalls = 0
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                TryCrashScreen(
                    isSignedIn = false,
                    onBack = {},
                    onCreateAccount = { createAccountCalls++ },
                    onOpenDashboard = {}
                )
            }
        }
        composeRule.onNodeWithTag("try_crash_sample_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("try_crash_result").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("تطبيقك حاول استعمال شيء غير موجود")
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("try_crash_next_button").performScrollTo().performClick()
        assertEquals(1, createAccountCalls)
    }

    @Test
    fun pastedCrashIsExplainedInPlainArabic() {
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                TryCrashScreen(
                    isSignedIn = true,
                    onBack = {},
                    onCreateAccount = {},
                    onOpenDashboard = {}
                )
            }
        }
        composeRule.onNodeWithTag("try_crash_input").performTextInput(
            "java.lang.NumberFormatException: For input string: \"abc\"\n" +
                "    at com.example.shop.Price.parse(Price.kt:9)"
        )
        composeRule.onNodeWithTag("try_crash_analyze_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تطبيقك حاول قراءة نص على أنه رقم")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun unrecognizedTextIsHonestAndEmptyInputHints() {
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                TryCrashScreen(
                    isSignedIn = false,
                    onBack = {},
                    onCreateAccount = {},
                    onOpenDashboard = {}
                )
            }
        }
        composeRule.onNodeWithTag("try_crash_analyze_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("try_crash_empty_hint").assertIsDisplayed()

        composeRule.onNodeWithTag("try_crash_input").performTextInput("تطبيقي لا يعمل")
        composeRule.onNodeWithTag("try_crash_analyze_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("try_crash_not_recognized")
            .performScrollTo().assertIsDisplayed()
    }
}
