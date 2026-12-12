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
import com.example.domain.validation.TeamValidationProgress
import com.example.domain.validation.ValidationCategory
import com.example.domain.validation.ValidationStatus
import com.example.domain.validation.ValidationTestItem
import com.example.presentation.ui.screens.TeamValidationContent
import com.example.presentation.viewmodel.TeamValidationUiState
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
 * PNG screenshot of the team validation screen with realistic fake Arabic
 * data, rendered through TeamValidationContent (no ViewModel needed).
 *
 * Opt-in only, so the normal unit-test suite stays fast:
 *   ./gradlew :app:testDebugUnitTest -Dscreenshots=true \
 *     --tests "com.example.screenshots.TeamValidationScreenshotTest"
 *
 * The PNG lands in app/build/screenshots/team-validation.png
 * (override with -Dscreenshots.dir=<path>).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class TeamValidationScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `capture team validation`() = capture("team-validation") {
        val items = listOf(
            ValidationTestItem(
                id = 1,
                nameAr = "المفاتيح محفوظة بأمان",
                nameEn = "",
                category = ValidationCategory.SETUP_AND_KEYS,
                status = ValidationStatus.PASSED,
                descriptionAr = "نتأكد أن مفاتيحك لا تظهر لأحد ولا تخرج من هاتفك.",
                durationMs = 2400
            ),
            ValidationTestItem(
                id = 2,
                nameAr = "القائد يوزع العمل على الفريق",
                nameEn = "",
                category = ValidationCategory.COLLABORATION_AND_HANDOVER,
                status = ValidationStatus.PASSED,
                descriptionAr = "نعطي القائد مهمة ونتأكد أنه يقسمها على الأعضاء.",
                durationMs = 5200
            ),
            ValidationTestItem(
                id = 3,
                nameAr = "الأعضاء يسلّمون عملهم لبعضهم",
                nameEn = "",
                category = ValidationCategory.COLLABORATION_AND_HANDOVER,
                status = ValidationStatus.RUNNING,
                descriptionAr = "نتأكد أن نتيجة كل عضو تصل إلى العضو التالي كاملة.",
                durationMs = 0
            ),
            ValidationTestItem(
                id = 4,
                nameAr = "حد التكلفة لا يُتجاوز",
                nameEn = "",
                category = ValidationCategory.GOVERNANCE_AND_LIMITS,
                status = ValidationStatus.FAILED,
                descriptionAr = "نتأكد أن الفريق يتوقف قبل تجاوز الحد الذي وضعته.",
                durationMs = 1800,
                errorMessage = "تجاوز الفريق الحد بمقدار بسيط قبل أن يتوقف."
            ),
            ValidationTestItem(
                id = 5,
                nameAr = "الفريق يبني مثالاً صغيراً",
                nameEn = "",
                category = ValidationCategory.SANDBOX_VIBE_CODING,
                status = ValidationStatus.PENDING,
                descriptionAr = "نطلب من الفريق بناء شاشة بسيطة ونتأكد من النتيجة.",
                durationMs = 0
            ),
            ValidationTestItem(
                id = 6,
                nameAr = "الفريق يفهم سبب عطل",
                nameEn = "",
                category = ValidationCategory.SANDBOX_CRASH_INVESTIGATION,
                status = ValidationStatus.SKIPPED,
                descriptionAr = "نعطي الفريق عطلاً حقيقياً ونتأكد أنه يحدد سببه.",
                durationMs = 0
            )
        )
        TeamValidationContent(
            uiState = TeamValidationUiState(
                matrixProgress = TeamValidationProgress(
                    currentTestIndex = 3,
                    totalTests = items.size,
                    currentTestName = "الأعضاء يسلّمون عملهم لبعضهم",
                    items = items,
                    isRunning = true
                )
            ),
            onBack = {},
            onSelectTab = {},
            onRunAll = {},
            onCancel = {},
            onExportReport = {},
            onDismissMessage = {},
            onFilterCategory = {},
            onToggleExpandTest = {},
            onRunSingleTest = {},
            onRunVibeSandbox = {},
            onRunCrashSandbox = {}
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
