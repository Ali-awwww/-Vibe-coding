package com.example

import com.example.domain.model.FixUploadPreview
import com.example.domain.model.PrBuildState
import com.example.domain.model.derivePrBuildState
import com.example.presentation.viewmodel.FakeCrashRepository
import com.example.presentation.viewmodel.FixAssistantViewModel
import com.example.presentation.viewmodel.mapFixUploadError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class FixUploadFlowTest {

    private val mainDispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(mainDispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun httpError(code: Int): HttpException =
        HttpException(Response.error<Any>(code, "{}".toResponseBody("application/json".toMediaType())))

    @Test
    fun `build state derivation is honest`() {
        assertEquals(PrBuildState.UNKNOWN, derivePrBuildState(emptyList()))
        assertEquals(
            PrBuildState.RUNNING,
            derivePrBuildState(listOf("completed" to "success", "in_progress" to null))
        )
        assertEquals(
            PrBuildState.FAILED,
            derivePrBuildState(listOf("completed" to "success", "completed" to "failure"))
        )
        assertEquals(
            PrBuildState.PASSED,
            derivePrBuildState(listOf("completed" to "success", "completed" to "skipped"))
        )
    }

    @Test
    fun `upload errors are simple Arabic with one next step`() {
        assertTrue(mapFixUploadError(httpError(401)).contains("أعد ربط GitHub"))
        assertTrue(mapFixUploadError(httpError(404)).contains("لم نجد المستودع"))
        assertTrue(mapFixUploadError(httpError(422)).contains("رُفع هذا الإصلاح من قبل"))
        assertTrue(mapFixUploadError(IOException("timeout")).contains("لا اتصال"))
        assertTrue(
            mapFixUploadError(IllegalStateException("GitHub account not linked."))
                .contains("لا مستودع مرتبط")
        )
        assertTrue(
            mapFixUploadError(IllegalStateException("تغير ملف المصدر منذ إنشاء الاقتراح"))
                .contains("اقترح إصلاحاً جديداً")
        )
        // لا رسالة خام ولا سر يخرج للمستخدم
        val mapped = mapFixUploadError(RuntimeException("Bearer secret-token-value"))
        assertTrue(!mapped.contains("secret-token-value"))
    }

    @Test
    fun `preview then cancel uploads nothing`() = runTest(mainDispatcher) {
        val repo = FakeCrashRepository().apply {
            fixUploadPreview = Result.success(
                FixUploadPreview("ali/app", "main", "fix/crash-abc12", "A.kt", "ملخص")
            )
        }
        val viewModel = FixAssistantViewModel(repo)

        viewModel.requestUploadPreview("fix-1", "user-1")
        advanceUntilIdle()
        assertEquals("ali/app", viewModel.uiState.value.uploadPreview?.repoFullName)

        viewModel.dismissUploadPreview()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.uploadPreview)
        assertEquals(0, repo.applyFixCalls)
    }

    @Test
    fun `confirm uploads once and then reads build state`() = runTest(mainDispatcher) {
        val repo = FakeCrashRepository().apply {
            fixUploadPreview = Result.success(
                FixUploadPreview("ali/app", "main", "fix/crash-abc12", "A.kt", "ملخص")
            )
            applyFixResult = Result.success("https://github.com/ali/app/pull/7")
            fixPrBuildState = Result.success(PrBuildState.RUNNING)
        }
        val viewModel = FixAssistantViewModel(repo)

        viewModel.requestUploadPreview("fix-1", "user-1")
        advanceUntilIdle()
        viewModel.confirmUpload("user-1")
        advanceUntilIdle()

        assertEquals(1, repo.applyFixCalls)
        assertEquals("https://github.com/ali/app/pull/7", viewModel.uiState.value.prUrl)
        assertEquals(PrBuildState.RUNNING, viewModel.uiState.value.prBuildState)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `preview failure shows Arabic next step and uploads nothing`() = runTest(mainDispatcher) {
        val repo = FakeCrashRepository().apply {
            fixUploadPreview = Result.failure(
                IllegalStateException("المستودع غير مرتبط بهذا التطبيق.")
            )
        }
        val viewModel = FixAssistantViewModel(repo)

        viewModel.requestUploadPreview("fix-1", "user-1")
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.uploadPreview)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("اربط GitHub"))
        assertEquals(0, repo.applyFixCalls)
    }
}
