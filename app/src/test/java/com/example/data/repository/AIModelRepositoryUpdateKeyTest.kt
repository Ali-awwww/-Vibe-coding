package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AIProviderDao
import com.example.data.local.AppDatabase
import com.example.data.remote.HuggingFaceApi
import com.example.data.remote.OpenRouterApi
import com.example.domain.model.AIModel
import com.example.domain.model.AIProvider
import com.example.domain.model.AIProviderFailureKind
import com.example.domain.model.AIProviderOperationException
import com.example.domain.model.AIProviderStatus
import com.example.domain.model.AIProviderType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * v1.0.12 (F3): updateProviderApiKey edits the key of an existing
 * provider — the provider id and its synced models must survive, the
 * stored key must become the new one, and the status must drop back to
 * DISCONNECTED (the new key is untested). Real in-memory Room DB, same
 * pattern as AIModelRepositoryFirebaseAiTest; encrypt/decrypt are
 * identity lambdas here so the stored value is asserted directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config
class AIModelRepositoryUpdateKeyTest {

    private lateinit var database: AppDatabase
    private lateinit var aiProviderDao: AIProviderDao
    private lateinit var openRouterApi: OpenRouterApi
    private lateinit var huggingFaceApi: HuggingFaceApi

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        aiProviderDao = database.aiProviderDao()
        openRouterApi = noopProxy()
        huggingFaceApi = noopProxy()
    }

    @After
    fun tearDown() {
        database.close()
    }

    // Local copy of the noop-proxy helper (the one in
    // AIModelRepositoryFirebaseAiTest is private to that class).
    private inline fun <reified T> noopProxy(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ ->
            throw UnsupportedOperationException("Noop proxy")
        } as T

    private fun repository() = AIModelRepositoryImpl(
        aiProviderDao = aiProviderDao,
        openRouterApi = openRouterApi,
        huggingFaceApi = huggingFaceApi,
        encryptSecret = { it },
        decryptSecret = { it },
        nowMillis = { 4321L }
    )

    private suspend fun seedProvider(
        userId: String = "user-1",
        providerId: String = "provider-1",
        key: String = "sk-or-v1-old-key",
        status: AIProviderStatus = AIProviderStatus.CONNECTED
    ) {
        aiProviderDao.insertProvider(
            AIProvider(
                id = providerId,
                userId = userId,
                name = "My OpenRouter",
                type = AIProviderType.OPEN_ROUTER,
                apiKey = key,
                status = status,
                lastSyncAt = 999L
            )
        )
        aiProviderDao.insertModels(
            listOf(
                AIModel(id = "$providerId:model-a", providerId = providerId, name = "Model A"),
                AIModel(id = "$providerId:model-b", providerId = providerId, name = "Model B")
            )
        )
    }

    @Test
    fun updateKeyKeepsProviderIdAndModelsAndStoresTheNewKey() = runBlocking {
        seedProvider()
        val repo = repository()

        repo.updateProviderApiKey("user-1", "provider-1", "sk-or-v1-new-key")

        val provider = repo.getProviderById("user-1", "provider-1")
        assertEquals("provider-1", provider?.id)
        assertEquals("My OpenRouter", provider?.name)
        assertEquals("sk-or-v1-new-key", provider?.apiKey)
        // The new key is untested: status drops back to DISCONNECTED.
        assertEquals(AIProviderStatus.DISCONNECTED, provider?.status)
        assertEquals(4321L, provider?.lastSyncAt)
        // Synced models survive — no deleteModelsByProvider here, unlike delete.
        val models = repo.getModelsByProvider("user-1", "provider-1").first()
        assertEquals(listOf("Model A", "Model B"), models.map { it.name })
    }

    @Test
    fun updateKeyTrimsWhitespace() = runBlocking {
        seedProvider()
        repository().updateProviderApiKey("user-1", "provider-1", "  sk-or-v1-trimmed  ")
        assertEquals(
            "sk-or-v1-trimmed",
            repository().getProviderById("user-1", "provider-1")?.apiKey
        )
    }

    @Test
    fun updateKeyRejectsBlankKey() = runBlocking {
        seedProvider()
        val error = runCatching {
            repository().updateProviderApiKey("user-1", "provider-1", "   ")
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        // The old key is untouched.
        assertEquals("sk-or-v1-old-key", repository().getProviderById("user-1", "provider-1")?.apiKey)
    }

    @Test
    fun updateKeyRejectsUnknownProviderAsMisconfigured() = runBlocking {
        val error = runCatching {
            repository().updateProviderApiKey("user-1", "missing-provider", "sk-or-v1-x")
        }.exceptionOrNull()
        assertTrue(error is AIProviderOperationException)
        assertEquals(
            AIProviderFailureKind.MISCONFIGURED,
            (error as AIProviderOperationException).kind
        )
    }

    @Test
    fun updateKeyRejectsBuiltInPlatformProvider() = runBlocking {
        val repo = AIModelRepositoryImpl(
            aiProviderDao = aiProviderDao,
            openRouterApi = openRouterApi,
            huggingFaceApi = huggingFaceApi,
            enablePlatformFirebaseAi = true
        )
        val userId = "firebase-user-3"
        val error = runCatching {
            repo.updateProviderApiKey(
                userId,
                FirebaseAiModelCatalog.platformProviderId(userId),
                "sk-or-v1-x"
            )
        }.exceptionOrNull()
        assertTrue(error is UnsupportedOperationException)
    }

    @Test
    fun updateKeyForAnotherUserDoesNotTouchTheProvider() = runBlocking {
        seedProvider()
        val error = runCatching {
            repository().updateProviderApiKey("user-2", "provider-1", "sk-or-v1-x")
        }.exceptionOrNull()
        assertTrue(error is AIProviderOperationException)
        assertEquals("sk-or-v1-old-key", repository().getProviderById("user-1", "provider-1")?.apiKey)
        assertNull(repository().getProviderById("user-2", "provider-1"))
    }

}
