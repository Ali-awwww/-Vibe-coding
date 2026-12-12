package com.example.presentation.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.domain.model.FixStatus
import com.example.domain.model.FixSuggestion
import com.example.domain.model.PrBuildState
import com.example.ui.theme.CrashIntelligenceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class FixUploadCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun proposedFixUploadButtonAsksForPreview() {
        var createCalls = 0
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FixSuggestionCard(
                        fix = FixSuggestion(
                            id = "fix-1",
                            originalCode = "fun a() {}",
                            suggestedCode = "fun a() { check(true) }",
                            explanation = "إصلاح السبب",
                            filePath = "app/A.kt",
                            branchName = "fix/crash-abc12",
                            status = FixStatus.PROPOSED
                        ),
                        isCreatingPr = false,
                        isVerifying = false,
                        prUrl = null,
                        canCreatePr = true,
                        onCopy = {},
                        onCreatePr = { createCalls++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("fix_upload_button").performScrollTo().performClick()
        assertEquals(1, createCalls)
    }

    @Test
    fun uploadedFixShowsLinkCopyAndBuildState() {
        var copied: String? = null
        var refreshCalls = 0
        val url = "https://github.com/ali/app/pull/7"
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FixSuggestionCard(
                        fix = FixSuggestion(
                            id = "fix-1",
                            originalCode = "fun a() {}",
                            suggestedCode = "fun a() { check(true) }",
                            explanation = "إصلاح السبب",
                            filePath = "app/A.kt",
                            branchName = "fix/crash-abc12",
                            status = FixStatus.PR_CREATED,
                            githubPrUrl = url
                        ),
                        isCreatingPr = false,
                        isVerifying = false,
                        prUrl = url,
                        canCreatePr = true,
                        onCopy = {},
                        onCreatePr = {},
                        prBuildState = PrBuildState.PASSED,
                        onCopyPrUrl = { copied = it },
                        onRefreshBuildState = { refreshCalls++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(url).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("فحص البناء: نجح ✅").assertIsDisplayed()

        composeRule.onNodeWithTag("fix_pr_copy_link_button").performScrollTo().performClick()
        assertEquals(url, copied)

        composeRule.onNodeWithTag("fix_pr_build_refresh_button").performScrollTo().performClick()
        assertEquals(1, refreshCalls)
    }
}
