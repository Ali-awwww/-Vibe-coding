package com.example.presentation.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.domain.model.GitHubConnection
import com.example.domain.model.Integration
import com.example.domain.model.Project
import com.example.domain.model.ProjectMember
import com.example.domain.model.Role
import com.example.domain.model.WorkspaceCheckpoint
import com.example.presentation.ui.screens.projects.SecurityAndRetentionTab
import com.example.presentation.ui.screens.projects.TeamMembersTab
import com.example.domain.model.GitVersionControlTab
import com.example.domain.model.StudioUiState
import com.example.presentation.ui.screens.vibe.VibeVersionControlDialog
import com.example.presentation.viewmodel.IntegrationsUiState
import com.example.presentation.viewmodel.ProjectsUiState
import com.example.ui.theme.CrashIntelligenceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الحذف الفوري بلا تأكيد: كل حذف/قطع نهائي يجب أن يفتح حوار تأكيد أولاً،
 * والإلغاء لا ينفذ شيئاً، والتأكيد وحده ينفذ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class DeleteConfirmDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun deletingIntegrationAsksFirstAndCancelKeepsIt() {
        val deleted = mutableListOf<String>()
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IntegrationsContent(
                    uiState = IntegrationsUiState(
                        integrations = listOf(Integration(id = "int-1", name = "خدمتي")),
                        userRole = Role.OWNER
                    ),
                    onBack = {},
                    onOpenGitHub = {},
                    onOpenDebugSymbols = {},
                    onOpenSetupGuide = {},
                    onSync = {},
                    onAddIntegration = { _, _, _ -> },
                    onDeleteIntegration = { deleted += it },
                    onTestWebhook = { _, _, _ -> },
                    onResultShown = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("احذف الربط").performClick()
        composeRule.onNodeWithText("حذف ربط الخدمة؟").assertIsDisplayed()
        assertTrue(deleted.isEmpty())

        composeRule.onNodeWithTag("confirm_action_cancel").performClick()
        composeRule.waitForIdle()
        assertTrue(deleted.isEmpty())

        composeRule.onNodeWithText("احذف الربط").performClick()
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        assertEquals(listOf("int-1"), deleted)
    }

    @Test
    fun disconnectingGitHubAsksFirstAndCancelKeepsConnection() {
        var disconnects = 0
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                GitHubStatusCard(
                    connection = GitHubConnection(username = "ali"),
                    isLoading = false,
                    onDisconnect = { disconnects++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("github_disconnect_button").performClick()
        composeRule.onNodeWithText("قطع ربط GitHub؟").assertIsDisplayed()
        assertEquals(0, disconnects)

        composeRule.onNodeWithTag("confirm_action_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(0, disconnects)

        composeRule.onNodeWithTag("github_disconnect_button").performClick()
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        assertEquals(1, disconnects)
    }

    @Test
    fun deletingCheckpointAsksFirstAndCancelKeepsIt() {
        val deleted = mutableListOf<String>()
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                VibeVersionControlDialog(
                    uiState = StudioUiState(
                        activeGitTab = GitVersionControlTab.CHECKPOINTS,
                        checkpoints = listOf(
                            WorkspaceCheckpoint(id = "cp-1", title = "قبل التعديل", totalFiles = 3)
                        )
                    ),
                    onTabSelected = {},
                    onInitRepo = {},
                    onCommit = { _, _, _ -> },
                    onCreateBranch = { _, _ -> },
                    onCheckoutBranch = {},
                    onDeleteBranch = {},
                    onRestoreCommit = {},
                    onPushToGitHub = { _, _ -> },
                    onPullFromGitHub = { _, _ -> },
                    onCreatePullRequest = { _, _, _, _ -> },
                    onCreateCheckpoint = { _, _ -> },
                    onRevertCheckpoint = {},
                    onDeleteCheckpoint = { deleted += it },
                    onClearMessage = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("حذف النسخة").performClick()
        composeRule.onNodeWithText("حذف النسخة المحفوظة؟").assertIsDisplayed()
        assertTrue(deleted.isEmpty())

        composeRule.onNodeWithTag("confirm_action_cancel").performClick()
        composeRule.waitForIdle()
        assertTrue(deleted.isEmpty())

        composeRule.onNodeWithContentDescription("حذف النسخة").performClick()
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        assertEquals(listOf("cp-1"), deleted)
    }

    @Test
    fun purgingOldReportsAsksFirstAndCancelKeepsThem() {
        var purges = 0
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                SecurityAndRetentionTab(
                    uiState = ProjectsUiState(
                        selectedProject = Project(id = "p-1", name = "مشروعي", dataRetentionDays = 30),
                        userRoleInSelectedProject = Role.OWNER
                    ),
                    onEditPolicy = {},
                    onPurgeData = { purges++ },
                    onDeleteProject = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("security_purge_data_button").performClick()
        composeRule.onNodeWithText("حذف التقارير القديمة؟").assertIsDisplayed()
        assertEquals(0, purges)

        composeRule.onNodeWithTag("confirm_action_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(0, purges)

        composeRule.onNodeWithTag("security_purge_data_button").performClick()
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        assertEquals(1, purges)
    }

    @Test
    fun removingProjectMemberAsksFirstAndCancelKeepsMember() {
        val removed = mutableListOf<String>()
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                TeamMembersTab(
                    uiState = ProjectsUiState(
                        members = listOf(
                            ProjectMember(
                                userId = "u-1",
                                userEmail = "member@example.com",
                                displayName = "عضو",
                                role = Role.DEVELOPER
                            )
                        ),
                        userRoleInSelectedProject = Role.OWNER
                    ),
                    onAddMember = {},
                    onUpdateRole = { _, _ -> },
                    onRemoveMember = { removed += it.userId }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("خيارات العضو").performClick()
        composeRule.onNodeWithText("إزالة من الفريق").performClick()
        composeRule.onNodeWithText("إزالة العضو من المشروع؟").assertIsDisplayed()
        assertTrue(removed.isEmpty())

        composeRule.onNodeWithTag("confirm_action_cancel").performClick()
        composeRule.waitForIdle()
        assertTrue(removed.isEmpty())

        composeRule.onNodeWithContentDescription("خيارات العضو").performClick()
        composeRule.onNodeWithText("إزالة من الفريق").performClick()
        composeRule.onNodeWithTag("confirm_action_confirm").performClick()
        assertEquals(listOf("u-1"), removed)
    }
}
