package com.example

import com.example.domain.model.*
import com.example.domain.repository.AIModelRepository
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.PasswordRecoveryCredentials
import com.example.presentation.viewmodel.AIModelsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AIModelsViewModelTest {
    private val mainDispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(mainDispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun unpricedUsageIsExposedToTheDashboardState() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply {
            usageLogsByUser["user-a"] = listOf(
                AIUsageLog(
                    id = "unpriced-usage",
                    userId = "user-a",
                    estimatedCost = AIUsageLog.UNKNOWN_COST,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.hasUnpricedUsage)
    }

    @Test
    fun signOutClearsPreviouslyLoadedProviderAndModelData() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(id = "provider-a", userId = "user-a", name = "Account A", status = AIProviderStatus.CONNECTED)
        val model = AIModel(id = "model-a", providerId = "provider-a", name = "Model A", isFree = true)
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            modelsByUser["user-a"] = listOf(model)
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertEquals(listOf(provider), viewModel.uiState.value.providers)
        assertEquals(listOf(model), viewModel.uiState.value.models)

        users.value = null
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertTrue(viewModel.uiState.value.providers.isEmpty())
        assertTrue(viewModel.uiState.value.models.isEmpty())
        assertNull(viewModel.uiState.value.defaultModelId)
        assertFalse(viewModel.uiState.value.isLoading)

        viewModel.addProvider("OpenRouter", AIProviderType.OPEN_ROUTER, "sk-test")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تسجيل الدخول"))
    }

    @Test
    fun switchingAccountsReplacesPreviousAccountData() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val providerA = AIProvider(id = "provider-a", userId = "user-a", name = "Account A", status = AIProviderStatus.CONNECTED)
        val providerB = AIProvider(id = "provider-b", userId = "user-b", name = "Account B", status = AIProviderStatus.CONNECTED)
        val modelA = AIModel(id = "model-a", providerId = "provider-a", name = "Model A", isFree = true)
        val modelB = AIModel(id = "model-b", providerId = "provider-b", name = "Model B", isFree = true)
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(providerA)
            providersByUser["user-b"] = listOf(providerB)
            modelsByUser["user-a"] = listOf(modelA)
            modelsByUser["user-b"] = listOf(modelB)
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        assertEquals(listOf(providerA), viewModel.uiState.value.providers)

        users.value = UserAccount(id = "user-b")
        advanceUntilIdle()
        assertEquals(listOf(providerB), viewModel.uiState.value.providers)
        assertEquals(listOf(modelB), viewModel.uiState.value.models)
        assertFalse(viewModel.uiState.value.models.any { it.id == modelA.id })
    }

    @Test
    fun providerTestFailureMarksErrorWithoutExposingProviderDiagnostics() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply {
            connectionResult = Result.failure(IOException("secret provider response"))
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        viewModel.testConnection("provider-a")
        advanceUntilIdle()

        assertEquals(AIProviderStatus.ERROR, repository.statusUpdates.single().status)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تعذر اختبار اتصال المزود"))
        assertFalse(viewModel.uiState.value.error.orEmpty().contains("secret provider response"))
        assertNull(viewModel.uiState.value.message)
        assertFalse(viewModel.uiState.value.isLoading)
    }



    @Test
    fun disconnectedProviderModelsAreNotExposedForSelection() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-a",
            userId = "user-a",
            name = "Disconnected",
            status = AIProviderStatus.DISCONNECTED
        )
        val model = AIModel(id = "model-a", providerId = provider.id, name = "Model A", isFree = true)
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            modelsByUser["user-a"] = listOf(model)
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.models.isEmpty())
        assertNull(viewModel.uiState.value.defaultModelId)
    }

    // ---- v1.0.12 (F3): edit-key flow ----

    @Test
    fun updateProviderKeySavesNewKeyAndKeepsProviderIdAndModels() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-a", userId = "user-a", name = "My OpenRouter",
            type = AIProviderType.OPEN_ROUTER, apiKey = "sk-old",
            status = AIProviderStatus.ERROR
        )
        val model = AIModel(id = "model-a", providerId = "provider-a", name = "Model A", isFree = true)
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            modelsByUser["user-a"] = listOf(model)
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        viewModel.updateProviderKey("provider-a", "  sk-or-v1-new-key  ")
        advanceUntilIdle()

        assertEquals(listOf(Triple("user-a", "provider-a", "sk-or-v1-new-key")), repository.updatedKeys)
        val stored = repository.providersByUser["user-a"]?.single()
        assertEquals("provider-a", stored?.id)
        assertEquals("sk-or-v1-new-key", stored?.apiKey)
        assertEquals(listOf(model), repository.modelsByUser["user-a"])
        assertTrue(viewModel.uiState.value.message.orEmpty().contains("تم تحديث مفتاح المزود"))
        assertEquals(R.string.ai_models_feedback_edit_key_success, viewModel.uiState.value.feedbackMessageResId)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun updateProviderKeyRejectsBlankKeyWithoutCallingRepository() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository()
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        viewModel.updateProviderKey("provider-a", "   ")
        advanceUntilIdle()

        assertTrue(repository.updatedKeys.isEmpty())
        assertEquals(R.string.ai_models_feedback_input_error, viewModel.uiState.value.feedbackMessageResId)
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun updateProviderKeyFailureShowsEditErrorWithoutSuccessMessage() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply {
            updateKeyError = IllegalStateException("private repository diagnostic")
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        viewModel.updateProviderKey("provider-a", "sk-or-v1-new-key")
        advanceUntilIdle()

        assertEquals(R.string.ai_models_feedback_edit_key_failure, viewModel.uiState.value.feedbackMessageResId)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تعذر تحديث مفتاح المزود"))
        assertFalse(viewModel.uiState.value.error.orEmpty().contains("private repository diagnostic"))
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun misconfiguredFailurePointsAtKeyEditingInsteadOfSilentDeleteAndReadd() = runTest(mainDispatcher) {
        // F3 wording: a MISCONFIGURED failure (e.g. a plaintext key that
        // decrypts to "") must tell the user to edit the key from the
        // card — not leave them to discover delete + re-add themselves.
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply {
            connectionResult = Result.failure(
                AIProviderOperationException(AIProviderFailureKind.MISCONFIGURED)
            )
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        viewModel.testConnection("provider-a")
        advanceUntilIdle()

        assertEquals(R.string.ai_models_failure_misconfigured, viewModel.uiState.value.feedbackMessageResId)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تعديل المفتاح"))
    }

    @Test
    fun misconfiguredFailureForProviderWithoutEditButtonUsesNeutralWording() = runTest(mainDispatcher) {
        // v1.0.13 (F3 MISCONFIGURED scope, option B): the «edit key»
        // button exists only on OpenRouter cards — so a MISCONFIGURED
        // failure for a Google Gemini provider must NOT point at a
        // button that is not there. It gets the neutral wording instead.
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-gemini", userId = "user-a", name = "Gemini",
            type = AIProviderType.GOOGLE_GEMINI
        )
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            connectionResult = Result.failure(
                AIProviderOperationException(AIProviderFailureKind.MISCONFIGURED)
            )
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        viewModel.testConnection(provider.id)
        advanceUntilIdle()

        assertEquals(R.string.ai_models_failure_misconfigured_no_edit, viewModel.uiState.value.feedbackMessageResId)
        assertFalse(viewModel.uiState.value.error.orEmpty().contains("تعديل المفتاح"))
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تحقق من إعدادات المزود"))
    }

    @Test
    fun misconfiguredFailureForOpenRouterProviderKeepsEditButtonWording() = runTest(mainDispatcher) {
        // v1.0.13 (F3 MISCONFIGURED scope): the positive branch — an
        // OpenRouter provider HAS the edit-key button, so its
        // MISCONFIGURED message keeps pointing at it.
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-or", userId = "user-a", name = "OpenRouter",
            type = AIProviderType.OPEN_ROUTER
        )
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            connectionResult = Result.failure(
                AIProviderOperationException(AIProviderFailureKind.MISCONFIGURED)
            )
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        viewModel.testConnection(provider.id)
        advanceUntilIdle()

        assertEquals(R.string.ai_models_failure_misconfigured, viewModel.uiState.value.feedbackMessageResId)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تعديل المفتاح"))
    }

    @Test
    fun providerTestSuccessMarksConnectedOnlyAfterRepositorySuccess() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(id = "provider-a", userId = "user-a", name = "Provider A")
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            connectionResult = Result.success(Unit)
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        viewModel.testConnection(provider.id)
        advanceUntilIdle()

        assertEquals(AIProviderStatus.CONNECTED, repository.statusUpdates.single().status)
        assertNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.message.orEmpty().contains("اتصال"))
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun failedModelSyncDoesNotLeaveProviderConnected() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply {
            syncResult = Result.failure(IOException("catalog request failed"))
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        viewModel.syncModels("provider-a")
        advanceUntilIdle()

        assertEquals(AIProviderStatus.ERROR, repository.statusUpdates.single().status)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("تعذر تحديث النماذج"))
        assertNull(viewModel.uiState.value.message)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun providerFailuresShowDistinctSafeMessagesAndRateLimitStatus() = runTest(mainDispatcher) {
        val cases = listOf(
            AIProviderFailureKind.INVALID_CREDENTIALS to "مفتاح API",
            AIProviderFailureKind.QUOTA_EXCEEDED to "حصته",
            AIProviderFailureKind.RATE_LIMITED to "حد الطلبات",
            AIProviderFailureKind.TIMEOUT to "مهلة الاتصال",
            AIProviderFailureKind.EMPTY_RESPONSE to "محتوى صالح"
        )

        cases.forEach { (kind, expectedMessage) ->
            val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
            val repository = FakeAIModelRepository().apply {
                connectionResult = Result.failure(AIProviderOperationException(kind))
            }
            val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
            advanceUntilIdle()

            viewModel.testConnection("provider-a")
            advanceUntilIdle()

            assertTrue("Expected a safe message for $kind", viewModel.uiState.value.error.orEmpty().contains(expectedMessage))
            val expectedStatus = if (kind == AIProviderFailureKind.RATE_LIMITED) {
                AIProviderStatus.RATE_LIMITED
            } else {
                AIProviderStatus.ERROR
            }
            assertEquals(expectedStatus, repository.statusUpdates.single().status)
            assertFalse(viewModel.uiState.value.error.orEmpty().contains(kind.name))
        }
    }

    @Test
    fun unsupportedProviderFailureUsesNonOperationalStatus() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply {
            connectionResult = Result.failure(AIProviderOperationException(AIProviderFailureKind.UNSUPPORTED))
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        viewModel.testConnection("legacy-provider")
        advanceUntilIdle()

        assertEquals(AIProviderStatus.UNSUPPORTED, repository.statusUpdates.single().status)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("غير مدعوم"))
    }

    @Test
    fun staleSavedDefaultModelDoesNotFallBackToAnotherFreeModel() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-a",
            userId = "user-a",
            name = "Connected provider",
            status = AIProviderStatus.CONNECTED
        )
        val availableFreeModel = AIModel(
            id = "available-free",
            providerId = provider.id,
            name = "Available free model",
            isFree = true
        )
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            modelsByUser["user-a"] = listOf(availableFreeModel)
            settingsByUser["user-a"] = AIUserSettings(
                userId = "user-a",
                defaultModelId = "deleted-model"
            )
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        assertEquals(listOf(availableFreeModel), viewModel.uiState.value.models)
        assertNull(viewModel.uiState.value.defaultModelId)
    }

    @Test
    fun savedPaidDefaultIsNotSelectedWhenFreeOnlyFiltersItOut() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-a",
            userId = "user-a",
            name = "Connected provider",
            status = AIProviderStatus.CONNECTED
        )
        val freeModel = AIModel(
            id = "available-free",
            providerId = provider.id,
            name = "Available free model",
            isFree = true
        )
        val paidModel = AIModel(
            id = "available-paid",
            providerId = provider.id,
            name = "Available paid model",
            isFree = false
        )
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            modelsByUser["user-a"] = listOf(freeModel, paidModel)
            settingsByUser["user-a"] = AIUserSettings(
                userId = "user-a",
                defaultModelId = paidModel.id,
                freeOnly = true
            )
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        assertEquals(listOf(freeModel), viewModel.uiState.value.models)
        assertNull(viewModel.uiState.value.defaultModelId)
    }

    @Test
    fun missingSavedDefaultModelUsesFirstAvailableFreeModel() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val provider = AIProvider(
            id = "provider-a",
            userId = "user-a",
            name = "Connected provider",
            status = AIProviderStatus.CONNECTED
        )
        val availableFreeModel = AIModel(
            id = "available-free",
            providerId = provider.id,
            name = "Available free model",
            isFree = true
        )
        val repository = FakeAIModelRepository().apply {
            providersByUser["user-a"] = listOf(provider)
            modelsByUser["user-a"] = listOf(availableFreeModel)
        }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()

        assertEquals(availableFreeModel.id, viewModel.uiState.value.defaultModelId)
    }

    @Test
    fun providerLoadFailureCanBeRetried() = runTest(mainDispatcher) {
        val users = MutableStateFlow<UserAccount?>(UserAccount(id = "user-a"))
        val repository = FakeAIModelRepository().apply { failProviderLoad = true }
        val viewModel = AIModelsViewModel(repository, FakeAuthRepository(users))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isLoadError)

        repository.failProviderLoad = false
        viewModel.refresh()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoadError)
        assertNull(viewModel.uiState.value.error)
    }

    private class FakeAuthRepository(private val users: MutableStateFlow<UserAccount?>) : AuthRepository {
        override val currentUser: Flow<UserAccount?> = users
        override fun getCurrentUserSync(): UserAccount? = users.value
        override suspend fun signUp(email: String, password: String, displayName: String, organization: String) =
            Result.failure<UserAccount>(UnsupportedOperationException())
        override suspend fun signIn(email: String, password: String) =
            Result.failure<UserAccount>(UnsupportedOperationException())
        override suspend fun signOut() { users.value = null }
        override suspend fun requestPasswordRecovery(email: String) =
            Result.failure<Unit>(UnsupportedOperationException())
        override suspend fun completePasswordRecovery(credentials: PasswordRecoveryCredentials, newPassword: String) =
            Result.failure<Unit>(UnsupportedOperationException())
        override suspend fun resetPassword(email: String, newPassword: String) =
            Result.failure<Unit>(UnsupportedOperationException())
        override suspend fun signInWithGoogle(idToken: String) =
            Result.failure<Unit>(UnsupportedOperationException())
    }

    private class FakeAIModelRepository : AIModelRepository {
        val providersByUser = mutableMapOf<String, List<AIProvider>>()
        val modelsByUser = mutableMapOf<String, List<AIModel>>()
        val statusUpdates = mutableListOf<StatusUpdate>()
        val updatedKeys = mutableListOf<Triple<String, String, String>>()
        var updateKeyError: Throwable? = null
        val usageLogsByUser = mutableMapOf<String, List<AIUsageLog>>()
        val settingsByUser = mutableMapOf<String, AIUserSettings>()
        var connectionResult: Result<Unit> = Result.success(Unit)
        var syncResult: Result<Unit> = Result.success(Unit)
        var failProviderLoad = false

        override fun getProviders(userId: String): Flow<List<AIProvider>> =
            if (failProviderLoad) flow { throw IOException("private database diagnostic") }
            else flowOf(providersByUser[userId].orEmpty())
        override suspend fun getProviderById(userId: String, id: String): AIProvider? =
            providersByUser[userId].orEmpty().firstOrNull { it.id == id }
        override suspend fun addProvider(provider: AIProvider) {
            providersByUser[provider.userId] = providersByUser[provider.userId].orEmpty() + provider
        }
        override suspend fun deleteProvider(userId: String, id: String) {
            providersByUser[userId] = providersByUser[userId].orEmpty().filterNot { it.id == id }
        }
        override suspend fun updateProviderApiKey(userId: String, id: String, apiKey: String) {
            updateKeyError?.let { throw it }
            updatedKeys += Triple(userId, id, apiKey)
            providersByUser[userId] = providersByUser[userId].orEmpty().map {
                if (it.id == id) it.copy(apiKey = apiKey) else it
            }
        }
        override suspend fun updateProviderStatus(userId: String, id: String, status: AIProviderStatus, syncTime: Long) {
            statusUpdates += StatusUpdate(userId, id, status)
            providersByUser[userId] = providersByUser[userId].orEmpty().map {
                if (it.id == id) it.copy(status = status, lastSyncAt = syncTime) else it
            }
        }
        override fun getModelsByProvider(userId: String, providerId: String): Flow<List<AIModel>> =
            flowOf(modelsByUser[userId].orEmpty().filter { it.providerId == providerId })
        override fun getAllAvailableModels(userId: String, freeOnly: Boolean): Flow<List<AIModel>> {
            val connectedProviderIds = providersByUser[userId].orEmpty()
                .filter { it.status == AIProviderStatus.CONNECTED }
                .mapTo(HashSet()) { it.id }
            return flowOf(
                modelsByUser[userId].orEmpty().filter {
                    it.providerId in connectedProviderIds && it.isAvailable && (!freeOnly || it.isFree)
                }
            )
        }
        override suspend fun getModelById(userId: String, id: String): AIModel? =
            modelsByUser[userId].orEmpty().firstOrNull { it.id == id }
        override suspend fun syncModels(userId: String, providerId: String): Result<Unit> = syncResult
        override suspend fun testConnection(userId: String, providerId: String): Result<Unit> = connectionResult
        override fun getRecentUsageLogs(userId: String): Flow<List<AIUsageLog>> =
            flowOf(usageLogsByUser[userId].orEmpty())
        override fun getTotalCost(userId: String, since: Long): Flow<Double?> = flowOf(0.0)
        override suspend fun logUsage(log: AIUsageLog) = Unit
        override fun getUserSettings(userId: String): Flow<AIUserSettings?> =
            flowOf(settingsByUser[userId] ?: AIUserSettings(userId = userId))
        override suspend fun updateUserSettings(settings: AIUserSettings) {
            settingsByUser[settings.userId] = settings
        }
        override suspend fun setDefaultModel(userId: String, modelId: String) {
            val current = settingsByUser[userId] ?: AIUserSettings(userId = userId)
            settingsByUser[userId] = current.copy(defaultModelId = modelId)
        }
        override suspend fun getDefaultModel(userId: String): AIModel? {
            val connectedProviderIds = providersByUser[userId].orEmpty()
                .filter { it.status == AIProviderStatus.CONNECTED }
                .mapTo(HashSet()) { it.id }
            val availableModels = modelsByUser[userId].orEmpty().filter {
                it.providerId in connectedProviderIds && it.isAvailable
            }
            val savedModelId = settingsByUser[userId]?.defaultModelId
            return if (savedModelId == null) {
                availableModels.firstOrNull { it.isFree }
            } else {
                availableModels.firstOrNull { it.id == savedModelId }
            }
        }
        override suspend fun generateResponse(
            userId: String, modelId: String, prompt: String, systemInstruction: String?, taskId: String?, taskType: AITaskType
        ): Result<String> = Result.success("test")

        data class StatusUpdate(val userId: String, val providerId: String, val status: AIProviderStatus)
    }
}
