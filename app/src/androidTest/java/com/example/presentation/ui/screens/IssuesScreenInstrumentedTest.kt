package com.example.presentation.ui.screens

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.domain.model.Integration
import com.example.domain.model.IntegrationType
import com.example.domain.model.Issue
import com.example.domain.model.Project
import com.example.domain.repository.CrashRepository
import com.example.presentation.viewmodel.IssuesViewModel
import com.example.ui.theme.CrashIntelligenceTheme
import java.io.File
import java.lang.reflect.Proxy
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IssuesScreenInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun issuesScreenRendersEnglishOnPixelAndCapturesEvidence() {
        val viewModel = IssuesViewModel(fakeRepository())
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                IssuesScreen(
                    navController = rememberNavController(),
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("المشكلات").assertIsDisplayed()
        composeRule.onNodeWithText("Payment crash").assertIsDisplayed()
        composeRule.onNodeWithText("التطبيق: Payments").assertIsDisplayed()
        composeRule.onNodeWithText("سنتري").assertIsDisplayed()
        captureEvidence("issues-ltr.png")
    }

    @Test
    fun issuesScreenRendersArabicRtlOnPixelAndCapturesEvidence() {
        val viewModel = IssuesViewModel(fakeRepository())
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                val baseContext = LocalContext.current
                val arabicConfiguration = Configuration(baseContext.resources.configuration).apply {
                    setLocale(Locale("ar"))
                }
                val arabicContext = baseContext.createConfigurationContext(arabicConfiguration)
                CompositionLocalProvider(
                    LocalContext provides arabicContext,
                    LocalConfiguration provides arabicConfiguration,
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    IssuesScreen(
                        navController = rememberNavController(),
                        viewModel = viewModel
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("التطبيق: Payments").assertIsDisplayed()
        composeRule.onNodeWithText("سنتري").assertIsDisplayed()
        captureEvidence("issues-rtl.png")
    }

    private fun fakeRepository(): CrashRepository {
        val project = Project(id = "project-1", name = "Payments", ownerId = "test-user")
        val issue = Issue(
            id = "issue-1",
            projectId = project.id,
            title = "Payment crash",
            subtitle = "Null pointer in checkout",
            source = IntegrationType.SENTRY
        )
        return Proxy.newProxyInstance(
            CrashRepository::class.java.classLoader,
            arrayOf(CrashRepository::class.java)
        ) { proxy, method, args ->
            when (method.name) {
                "getProjects" -> flowOf(listOf(project))
                "getAllIssues", "getIssues" -> flowOf(listOf(issue))
                "getIntegrations" -> flowOf(emptyList<Integration>())
                "toString" -> "IssuesScreenInstrumentedFake"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                else -> throw UnsupportedOperationException("Unexpected repository call: ${method.name}")
            }
        } as CrashRepository
    }

    private fun captureEvidence(fileName: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Keep evidence in app-private storage; CI exports it with run-as so scoped-storage
        // restrictions on /Android/data cannot hide the files from adb pull.
        val output = File(context.filesDir, fileName)
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        output.outputStream().use { stream ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
        assertTrue(output.exists() && output.length() > 1024L)
        val signature = ByteArray(8)
        val signatureLength = output.inputStream().use { it.read(signature) }
        assertTrue(signatureLength == 8)
        assertTrue(
            signature.contentEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            )
        )
    }
}
