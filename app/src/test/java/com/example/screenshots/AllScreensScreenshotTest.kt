package com.example.screenshots

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.compose.rememberNavController
import com.example.domain.model.IntegrationType
import com.example.domain.model.ProjectTechnology
import com.example.domain.model.StudioUiState
import com.example.presentation.ui.screens.AIModelsScreenContent
import com.example.presentation.ui.screens.CrashWatcherScreen
import com.example.presentation.ui.screens.DashboardScreenContent
import com.example.presentation.ui.screens.GuideContent
import com.example.presentation.ui.screens.ModelTeamsScreenContent
import com.example.presentation.ui.screens.ProjectsScreenContent
import com.example.presentation.ui.screens.TeamChatScreenContent
import com.example.presentation.ui.screens.quality.ProductQualityCenterScreen
import com.example.presentation.ui.screens.vibe.AppBuilderWizardContent
import com.example.presentation.viewmodel.AIModelsUiState
import com.example.presentation.viewmodel.CrashWatcherViewModel
import com.example.presentation.viewmodel.DashboardUiState
import com.example.presentation.viewmodel.ModelTeamsUiState
import com.example.presentation.viewmodel.ProductQualityCenterViewModel
import com.example.presentation.viewmodel.ProjectsUiState
import com.example.presentation.viewmodel.SetupGuideUiState
import com.example.presentation.viewmodel.TeamChatUiState
import com.example.ui.theme.CrashIntelligenceTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PNG screenshots of the 11 directly renderable destinations, in their
 * default empty states, using stateless content functions where available.
 *
 * Opt-in only, so the normal unit-test suite stays fast:
 *   ./gradlew :app:testDebugUnitTest -Dscreenshots=true \
 *     --tests "com.example.screenshots.AllScreensScreenshotTest"
 *
 * PNGs land in app/build/screenshots/ (override with -Dscreenshots.dir=<path>),
 * one file per screen: dashboard.png, projects.png, applications.png,
 * setup-guide.png, ai-models.png, app-builder.png, model-teams.png,
 * create-team.png, team-chat.png, product-quality-center.png,
 * crash-watcher.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class AllScreensScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `capture dashboard`() = capture("dashboard") {
        DashboardScreenContent(
            uiState = DashboardUiState(isAuthenticated = true),
            onNavigate = {},
            onSelectProject = {},
            onRefresh = {},
            onMarkNotificationRead = { _, _ -> },
            onMarkAllNotificationsRead = {},
            onClearNotifications = {},
            onSignOut = {}
        )
    }

    @Test
    fun `capture projects`() = capture("projects") {
        ProjectsScreenContent(
            uiState = ProjectsUiState(isAuthenticated = true),
            initialTab = 0,
            onNavigateBack = {},
            onNavigate = {},
            onRefresh = {},
            onSelectProject = {},
            onAddProject = { _, _, _, _ -> },
            onDeleteProject = {},
            onAddApplication = { _, _, _, _ -> },
            onDeleteApplication = {},
            onAddMember = { _, _, _ -> },
            onUpdateMemberRole = { _, _, _ -> },
            onRemoveMember = { _, _ -> },
            onUpdateSecurityPolicy = { _, _, _ -> },
            onPurgeData = {},
            onClearNotifications = {}
        )
    }

    @Test
    fun `capture applications`() = capture("applications") {
        ProjectsScreenContent(
            uiState = ProjectsUiState(isAuthenticated = true),
            initialTab = 1,
            onNavigateBack = {},
            onNavigate = {},
            onRefresh = {},
            onSelectProject = {},
            onAddProject = { _, _, _, _ -> },
            onDeleteProject = {},
            onAddApplication = { _, _, _, _ -> },
            onDeleteApplication = {},
            onAddMember = { _, _, _ -> },
            onUpdateMemberRole = { _, _, _ -> },
            onRemoveMember = { _, _ -> },
            onUpdateSecurityPolicy = { _, _, _ -> },
            onPurgeData = {},
            onClearNotifications = {}
        )
    }

    @Test
    fun `capture setup guide`() = capture("setup-guide") {
        GuideContent(
            uiState = SetupGuideUiState(tech = ProjectTechnology.ANDROID_KOTLIN),
            selectedService = IntegrationType.SENTRY,
            onServiceSelected = {},
            isVerificationAvailable = false,
            onVerify = {},
            onResetTech = {}
        )
    }

    @Test
    fun `capture ai models`() = capture("ai-models") {
        AIModelsScreenContent(
            uiState = AIModelsUiState(isAuthenticated = true),
            onNavigateBack = {},
            onAddProvider = { _, _, _, _ -> },
            onDeleteProvider = {},
            onEditProviderKey = { _, _ -> },
            onSyncProvider = {},
            onTestProvider = {},
            onSelectDefaultModel = {},
            onToggleFreeOnly = {},
            onToggleAutoSelect = {},
            onRefresh = {},
            onClearFeedback = {}
        )
    }

    @Test
    fun `capture app builder`() = capture("app-builder") {
        AppBuilderWizardContent(
            uiState = StudioUiState(),
            isBuildInProgress = false,
            onBackClick = {},
            onDismissError = {},
            onSelectPlatform = {},
            onNextFromPlatform = {},
            onPromptChange = {},
            onAnalyze = {},
            onUpdateBlueprint = {},
            onBuild = {},
            onOpenIde = {},
            onStartNewBuild = {}
        )
    }

    @Test
    fun `capture model teams`() = capture("model-teams") {
        ModelTeamsScreenContent(
            uiState = ModelTeamsUiState(isAuthenticated = true),
            onBack = {},
            onNavigateToValidation = {},
            onNavigateToChat = {},
            onNavigateToLogin = {},
            onNavigateToTeamDetail = {},
            onNavigateToTeamUsage = {},
            onStartCreateTeam = {},
            onCancelCreate = {},
            onUpdateNewTeamInfo = { _, _, _ -> },
            onUpdateCollaborationStyle = {},
            onUpdateTeamSettings = {},
            onUpdateTeamGovernance = {},
            onAddMember = { _, _ -> },
            onRemoveMember = {},
            onSaveTeam = {},
            onUseTemplate = {},
            onRequestDeleteTeam = {},
            onConfirmDeleteTeam = {},
            onDismissDeleteTeam = {},
            onRefresh = {},
            onClearError = {},
            onClearStatusMessage = {}
        )
    }

    @Test
    fun `capture create team`() = capture("create-team") {
        ModelTeamsScreenContent(
            uiState = ModelTeamsUiState(isAuthenticated = true, isCreating = true),
            onBack = {},
            onNavigateToValidation = {},
            onNavigateToChat = {},
            onNavigateToLogin = {},
            onNavigateToTeamDetail = {},
            onNavigateToTeamUsage = {},
            onStartCreateTeam = {},
            onCancelCreate = {},
            onUpdateNewTeamInfo = { _, _, _ -> },
            onUpdateCollaborationStyle = {},
            onUpdateTeamSettings = {},
            onUpdateTeamGovernance = {},
            onAddMember = { _, _ -> },
            onRemoveMember = {},
            onSaveTeam = {},
            onUseTemplate = {},
            onRequestDeleteTeam = {},
            onConfirmDeleteTeam = {},
            onDismissDeleteTeam = {},
            onRefresh = {},
            onClearError = {},
            onClearStatusMessage = {}
        )
    }

    @Test
    fun `capture team chat`() = capture("team-chat") {
        TeamChatScreenContent(
            uiState = TeamChatUiState(isAuthenticated = true),
            onBack = {},
            onNavigateToLogin = {},
            onNavigateToUsage = {},
            onNavigateToDetail = {},
            onSelectTab = {},
            onSelectTeam = {},
            onSelectProject = {},
            onTaskPromptChange = {},
            onSetShowAttachmentDialog = {},
            onAddAttachedFile = { _, _, _, _, _ -> },
            onRemoveAttachedFile = {},
            onSendTask = {},
            onConfirmSendAfterEstimation = {},
            onDismissEstimation = {},
            onEstimateTask = {},
            onPauseTeam = {},
            onResumeTeam = {},
            onStopTeam = {},
            onRetryFailed = {},
            onSetShowAssignDialog = {},
            onConfirmAssignTask = { _, _ -> },
            onSetShowChangeAgentDialog = {},
            onConfirmChangeAgent = { _, _ -> },
            onSetShowInstructionDialog = {},
            onSendInstruction = {},
            onRefresh = {},
            onClearError = {},
            onClearStatusMessage = {}
        )
    }

    @Test
    fun `capture product quality center`() = capture("product-quality-center") {
        ProductQualityCenterScreen(
            navController = rememberNavController(),
            viewModel = ProductQualityCenterViewModel()
        )
    }

    @Test
    fun `capture crash watcher`() = capture("crash-watcher") {
        CrashWatcherScreen(
            navController = rememberNavController(),
            viewModel = CrashWatcherViewModel()
        )
    }

    private fun capture(name: String, content: @Composable () -> Unit) {
        assumeTrue(
            "Screenshots are opt-in: run with -Dscreenshots=true",
            System.getProperty("screenshots") == "true"
        )

        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(ROOT_TAG),
                    color = MaterialTheme.colorScheme.background
                ) {
                    content()
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(500)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        // Draw the window directly: semantics captureToImage waits for an
        // idle composition that Robolectric's paused looper never reports.
        val decor = composeRule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        decor.draw(android.graphics.Canvas(bitmap))
        assertTrue("Captured bitmap must not be empty", bitmap.width > 0 && bitmap.height > 0)

        val outDir = File(System.getProperty("screenshots.dir") ?: "build/screenshots")
        outDir.mkdirs()
        val outFile = File(outDir, "$name.png")
        FileOutputStream(outFile).use { stream ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
        assertTrue("PNG must be written", outFile.length() > 0)
        println("Screenshot written: ${outFile.absolutePath} (${bitmap.width}x${bitmap.height})")
    }

    private companion object {
        const val ROOT_TAG = "screenshot_root"
    }
}
