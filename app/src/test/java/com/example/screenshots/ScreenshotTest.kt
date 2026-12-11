package com.example.screenshots

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.example.R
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
 * PNG screenshot harness: Robolectric native graphics + Compose semantics.
 *
 * Opt-in only, so the normal unit-test suite stays fast:
 *   ./gradlew :app:testDebugUnitTest -Dscreenshots=true \
 *     --tests "com.example.screenshots.ScreenshotTest"
 *
 * PNGs land in app/build/screenshots/ (override with -Dscreenshots.dir=<path>).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `capture app theme as png`() {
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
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
        val outFile = File(outDir, "app-theme.png")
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
