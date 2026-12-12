package com.example.presentation.ui.screens

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.CrashReport
import com.example.domain.model.Issue
import com.example.domain.model.UserAccount
import com.example.presentation.navigation.Screen
import com.example.presentation.viewmodel.DashboardUiState
import com.example.ui.theme.CrashIntelligenceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * المسار الرئيسي: الرئيسية ← أعطال المشكلة / تقرير العطل.
 * ضغط مشكلة حديثة يفتح أعطالها هي، وضغط عطل حديث يفتح تقريره.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class LogicPathNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun dashboardState() = DashboardUiState(
        isAuthenticated = true,
        currentUser = UserAccount(id = "u1", email = "dev@example.com"),
        projectCount = 1,
        selectedProjectId = "p1",
        recentIssues = listOf(
            Issue(id = "i1", projectId = "p1", title = "NullPointerException", occurrenceCount = 3)
        ),
        recentCrashes = listOf(
            CrashReport(id = "c1", projectId = "p1", exceptionType = "IllegalStateException", message = "boom")
        )
    )

    @Test
    fun recentIssueOpensItsOwnCrashes() {
        var destination: Screen? = null
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                DashboardScreenContent(
                    uiState = dashboardState(),
                    onNavigate = { destination = it },
                    onSelectProject = {},
                    onRefresh = {},
                    onMarkNotificationRead = { _, _ -> },
                    onMarkAllNotificationsRead = {},
                    onClearNotifications = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasText("NullPointerException", substring = true))
        composeRule.onNodeWithText("NullPointerException", substring = true).performClick()
        val crashes = destination as? Screen.Crashes
        assertTrue("expected Crashes, got $destination", crashes != null)
        assertEquals("p1", crashes!!.projectId)
        assertEquals("NullPointerException", crashes.filterTitle)
    }

    @Test
    fun recentCrashOpensItsReport() {
        var destination: Screen? = null
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                DashboardScreenContent(
                    uiState = dashboardState(),
                    onNavigate = { destination = it },
                    onSelectProject = {},
                    onRefresh = {},
                    onMarkNotificationRead = { _, _ -> },
                    onMarkAllNotificationsRead = {},
                    onClearNotifications = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasText("IllegalStateException", substring = true))
        composeRule.onNodeWithText("IllegalStateException", substring = true).performClick()
        assertEquals(Screen.CrashDetail("c1"), destination)
    }
}
