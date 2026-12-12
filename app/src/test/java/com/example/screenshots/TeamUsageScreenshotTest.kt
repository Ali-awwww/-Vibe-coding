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
import com.example.domain.model.MemberUsageSummary
import com.example.domain.model.ModelFailoverEvent
import com.example.domain.model.ModelTeam
import com.example.domain.model.TeamGovernanceSettings
import com.example.domain.model.TeamRole
import com.example.domain.model.TeamUsageRecord
import com.example.presentation.ui.screens.TeamUsageContent
import com.example.presentation.viewmodel.TeamUsagePeriod
import com.example.presentation.viewmodel.TeamUsageUiState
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
 * PNG screenshot of the team usage screen, rendered from TeamUsageContent
 * with realistic fake Arabic data (no ViewModel, no network).
 *
 * Opt-in only, so the normal unit-test suite stays fast:
 *   ./gradlew :app:testDebugUnitTest -Dscreenshots=true \
 *     --tests "com.example.screenshots.TeamUsageScreenshotTest"
 *
 * The PNG lands in app/build/screenshots/team-usage.png
 * (override the folder with -Dscreenshots.dir=<path>).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class TeamUsageScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `capture team usage`() = capture("team-usage") {
        val records = listOf(
            TeamUsageRecord(
                id = "record-1",
                memberId = "member-1",
                memberName = "معاذ",
                modelName = "Gemini Flash",
                providerName = "Google",
                taskDescription = "إصلاح عطل عند فتح صفحة الطلبات",
                tokensInput = 3_200,
                tokensOutput = 1_450,
                totalTokens = 4_650,
                isFree = true,
                isCostConfirmed = true,
                timestamp = 1_765_440_000_000L
            ),
            TeamUsageRecord(
                id = "record-2",
                memberId = "member-2",
                memberName = "فريم",
                modelName = "Gemini Flash",
                providerName = "Google",
                taskDescription = "مراجعة شاشة تسجيل الدخول وتبسيط نصوصها",
                tokensInput = 2_100,
                tokensOutput = 980,
                totalTokens = 3_080,
                isFree = true,
                isCostConfirmed = true,
                timestamp = 1_765_436_400_000L
            ),
            TeamUsageRecord(
                id = "record-3",
                memberId = "member-3",
                memberName = "القناص",
                modelName = "Llama",
                providerName = "Groq",
                taskDescription = "فحص صفحة المنتجات على هاتف ضعيف",
                tokensInput = 1_600,
                tokensOutput = 720,
                totalTokens = 2_320,
                isFree = true,
                isCostConfirmed = true,
                timestamp = 1_765_432_800_000L
            )
        )
        TeamUsageContent(
            uiState = TeamUsageUiState(
                userId = "user-1",
                isAuthenticated = true,
                team = ModelTeam(
                    id = "team-1",
                    name = "فريق بناء التطبيقات",
                    governance = TeamGovernanceSettings(
                        freeOnly = true,
                        maxApiRequests = 50,
                        maxParallelRequests = 3,
                        autoFallbackToFree = true
                    )
                ),
                usageRecords = records,
                filteredRecords = records,
                memberSummaries = listOf(
                    MemberUsageSummary(
                        memberId = "member-1",
                        memberName = "معاذ",
                        role = TeamRole.TEAM_LEADER,
                        modelName = "Gemini Flash",
                        providerName = "Google",
                        requestsCount = 18,
                        totalTokens = 45_200,
                        isFreeModel = true,
                        isCostConfirmed = true
                    ),
                    MemberUsageSummary(
                        memberId = "member-2",
                        memberName = "فريم",
                        role = TeamRole.SENIOR_DEVELOPER,
                        modelName = "Gemini Flash",
                        providerName = "Google",
                        requestsCount = 12,
                        totalTokens = 31_750,
                        isFreeModel = true,
                        isCostConfirmed = true,
                        rateLimitHits = 2
                    ),
                    MemberUsageSummary(
                        memberId = "member-3",
                        memberName = "القناص",
                        role = TeamRole.QA_ENGINEER,
                        modelName = "Llama",
                        providerName = "Groq",
                        requestsCount = 7,
                        totalTokens = 16_400,
                        isFreeModel = true,
                        isCostConfirmed = true
                    )
                ),
                failoverEvents = listOf(
                    ModelFailoverEvent(
                        id = "failover-1",
                        timestamp = 1_765_436_400_000L,
                        memberId = "member-2",
                        memberName = "فريم",
                        replacementModelName = "Llama"
                    )
                ),
                totalRequests = 37,
                totalTokens = 93_350,
                totalCostUsd = 0.0,
                hasMeasuredUsage = true,
                hasConfirmedCost = true,
                lastMeasuredAt = 1_765_440_000_000L,
                selectedPeriod = TeamUsagePeriod.LAST_30_DAYS,
                isLoading = false
            ),
            onBack = {},
            onRefresh = {},
            onPeriodSelect = {},
            onMemberSelect = {},
            onSearchQueryChange = {},
            onSaveGovernance = { _, _ -> },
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
