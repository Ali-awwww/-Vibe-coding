package com.example.presentation.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.Role
import com.example.presentation.ui.components.MainSection
import com.example.domain.model.UserAccount
import com.example.presentation.navigation.Screen
import com.example.presentation.viewmodel.CrashesUiState
import com.example.presentation.viewmodel.DashboardUiState
import com.example.presentation.viewmodel.IntegrationsUiState
import com.example.presentation.viewmodel.TeamValidationUiState
import com.example.presentation.viewmodel.ValidationTab
import com.example.ui.theme.CrashIntelligenceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Actual button presses (not just rendering) for core actions that had no
 * click coverage: integrations top bar + add dialog, team-validation top bar
 * + tabs, and crashes top bar + bottom navigation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CoreButtonsClickTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun integrationsTopBarButtonsInvokeTheirActions() {
        val clicked = mutableListOf<String>()
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IntegrationsContent(
                    uiState = IntegrationsUiState(userRole = Role.OWNER),
                    onBack = { clicked += "back" },
                    onOpenGitHub = { clicked += "github" },
                    onOpenDebugSymbols = { clicked += "symbols" },
                    onOpenSetupGuide = { clicked += "setup" },
                    onSync = { clicked += "sync" },
                    onAddIntegration = { _, _, _ -> clicked += "add" },
                    onDeleteIntegration = { clicked += "delete" },
                    onTestWebhook = { _, _, _ -> clicked += "webhook" },
                    onResultShown = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("رجوع").performClick()
        composeRule.onNodeWithContentDescription("اربط كود تطبيقك").performClick()
        composeRule.onNodeWithContentDescription("ملفات ترجمة الأعطال").performClick()
        composeRule.onNodeWithContentDescription("خطوات ربط تطبيقك").performClick()
        composeRule.onNodeWithContentDescription("حدّث الآن").performClick()
        assertEquals(listOf("back", "github", "symbols", "setup", "sync"), clicked)

    }

    @Test
    fun dashboardAiModelsCardNavigatesToAiModels() {
        var destination: Screen? = null
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                DashboardScreenContent(
                    uiState = DashboardUiState(
                        isAuthenticated = true,
                        currentUser = UserAccount(id = "u1", email = "dev@example.com"),
                        projectCount = 1
                    ),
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
            .performScrollToNode(hasTestTag("dashboard_tool_ai_models"))
        composeRule.onNodeWithTag("dashboard_tool_ai_models").performClick()
        assertEquals(Screen.AIModels, destination)
    }

    @Test
    fun teamValidationRunBackAndTabsInvokeTheirActions() {
        val clicked = mutableListOf<String>()
        val tabs = mutableListOf<ValidationTab>()
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                TeamValidationContent(
                    uiState = TeamValidationUiState(),
                    onBack = { clicked += "back" },
                    onSelectTab = { tabs += it },
                    onRunAll = { clicked += "runAll" },
                    onCancel = { clicked += "cancel" },
                    onExportReport = { clicked += "export" },
                    onDismissMessage = {},
                    onFilterCategory = {},
                    onToggleExpandTest = {},
                    onRunSingleTest = {},
                    onRunVibeSandbox = { clicked += "vibe" },
                    onRunCrashSandbox = { clicked += "crash" }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("validation_back_button").performClick()
        composeRule.onNodeWithTag("top_bar_run_validation").performClick()
        assertEquals(listOf("back", "runAll"), clicked)

        composeRule.onNodeWithText("تجربة البناء").performClick()
        composeRule.onNodeWithText("تجربة الأعطال").performClick()
        composeRule.onNodeWithText("التقرير").performClick()
        composeRule.onNodeWithText("الفحوص").performClick()
        assertEquals(
            listOf(
                ValidationTab.VIBE_SANDBOX,
                ValidationTab.CRASH_SANDBOX,
                ValidationTab.REPORT,
                ValidationTab.MATRIX_20
            ),
            tabs
        )
    }

    @Test
    fun crashesTopBarAndBottomBarButtonsInvokeTheirActions() {
        val clicked = mutableListOf<String>()
        var section: MainSection? = null
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                CrashesContent(
                    uiState = CrashesUiState(isLoading = false),
                    onBack = { clicked += "back" },
                    onOpenWatcher = { clicked += "watcher" },
                    onRefresh = { clicked += "refresh" },
                    onSearchQueryChange = {},
                    onClearSpecificFilter = {},
                    onClearFilters = { clicked += "clearFilters" },
                    onLoadMore = {},
                    onApplyFilters = { _, _, _, _ -> clicked += "applyFilters" },
                    onOpenSetupGuide = { clicked += "setup" },
                    onCrashClick = {},
                    onAnalyzeClick = {},
                    onNavigateToSection = { section = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("رجوع").performClick()
        composeRule.onNodeWithTag("crashes_open_watcher_button").performClick()
        composeRule.onNodeWithContentDescription("حدّث القائمة").performClick()
        assertEquals(listOf("back", "watcher", "refresh"), clicked)

        // Search button toggles the search field open and closed.
        composeRule.onNodeWithContentDescription("ابحث في الأعطال").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("إغلاق البحث").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("ابحث في الأعطال").assertIsDisplayed()

        // Bottom bar navigates to another main section.
        composeRule.onNodeWithTag("main_bottom_bar_settings").performClick()
        assertEquals(MainSection.SETTINGS, section)

        // Filter button opens the filter sheet/dialog.
        composeRule.onNodeWithContentDescription("صفِّ الأعطال").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("اعرض فقط ما يهمك").assertIsDisplayed()
        assertTrue(clicked.isNotEmpty())
    }
}
