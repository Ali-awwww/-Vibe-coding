package com.example.screenshots

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.domain.model.AICapability
import com.example.domain.model.CollaborationStyle
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.MemberStatus
import com.example.domain.model.ModelTeam
import com.example.domain.model.TeamExecution
import com.example.domain.model.TeamGovernanceSettings
import com.example.domain.model.TeamMember
import com.example.domain.model.TeamRole
import com.example.presentation.ui.screens.TeamDetailContent
import com.example.presentation.viewmodel.TeamDetailUiState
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
 * PNG screenshot of the team detail screen, rendered from fake Arabic data
 * through the stateless TeamDetailContent (no ViewModel, no navigation).
 *
 * Opt-in only, so the normal unit-test suite stays fast:
 *   ./gradlew :app:testDebugUnitTest -Dscreenshots=true \
 *     --tests "com.example.screenshots.TeamDetailScreenshotTest"
 *
 * The PNG lands in app/build/screenshots/team-detail.png
 * (override with -Dscreenshots.dir=<path>).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class TeamDetailScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `capture team detail`() = capture("team-detail") {
        val team = ModelTeam(
            id = "team-1",
            name = "فريق إصلاح التطبيق",
            description = "فريق يفحص أعطال التطبيق ويقترح إصلاحات آمنة، ولا يُطبَّق أي إصلاح دون موافقتك.",
            goal = "إصلاح توقف التطبيق عند فتح صفحة الطلبات",
            ownerId = "user-1",
            members = listOf(
                TeamMember(
                    id = "member-1",
                    name = "معاذ",
                    modelId = "Gemini",
                    providerId = "Google",
                    role = TeamRole.TEAM_LEADER,
                    instructions = "يقسّم المهمة على الفريق ويراجع النتيجة قبل عرضها عليك.",
                    status = MemberStatus.WORKING,
                    currentTask = "يراجع خطة إصلاح صفحة الطلبات"
                ),
                TeamMember(
                    id = "member-2",
                    name = "فريم",
                    modelId = "GPT",
                    providerId = "OpenAI",
                    role = TeamRole.SENIOR_DEVELOPER,
                    instructions = "يكتب الإصلاح بأصغر تغيير ممكن ويشرح سببه ببساطة.",
                    status = MemberStatus.IDLE
                ),
                TeamMember(
                    id = "member-3",
                    name = "القناص",
                    modelId = "Claude",
                    providerId = "Anthropic",
                    role = TeamRole.CODE_REVIEWER,
                    instructions = "يفحص الإصلاح المقترح ويتأكد أنه لا يكسر شيئاً آخر.",
                    status = MemberStatus.COMPLETED
                )
            ),
            collaborationStyle = CollaborationStyle.REVIEW_CRITIQUE,
            governance = TeamGovernanceSettings(
                freeOnly = true,
                maxApiRequests = 50,
                maxParallelRequests = 3
            )
        )

        TeamDetailContent(
            uiState = TeamDetailUiState(
                userId = "user-1",
                isAuthenticated = true,
                team = team,
                executions = listOf(
                    TeamExecution(
                        id = "execution-1",
                        teamId = "team-1",
                        userId = "user-1",
                        prompt = "افحص سبب بطء فتح التطبيق واقترح إصلاحاً آمناً",
                        status = ExecutionStatus.COMPLETED,
                        startedAt = 1_765_440_000_000L
                    )
                ),
                memberCapabilities = mapOf(
                    "member-1" to listOf(AICapability.CODING, AICapability.REASONING),
                    "member-2" to listOf(AICapability.CODING, AICapability.LONG_CONTEXT),
                    "member-3" to listOf(AICapability.CODING, AICapability.VISION)
                ),
                isLoading = false,
                taskPrompt = "افحص سبب توقف التطبيق عند فتح صفحة الطلبات واقترح إصلاحاً آمناً"
            ),
            onBack = {},
            onOpenChat = {},
            onOpenUsage = {},
            onEditGovernance = {},
            onRetry = {},
            onRemoveMember = {},
            onTaskPromptChange = {},
            onExecuteTask = {},
            onEstimateTask = {},
            onConfirmEstimation = {},
            onDismissEstimation = {},
            onSaveGovernance = {},
            onDismissGovernance = {},
            onErrorShown = {}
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
