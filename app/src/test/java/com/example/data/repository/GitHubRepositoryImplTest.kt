package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.remote.*
import com.example.domain.model.Application
import com.example.domain.model.RepositoryMapping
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

@RunWith(RobolectricTestRunner::class)
@Config
class GitHubRepositoryImplTest {
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { database.close() }

    @Test
    fun mappingRejectsApplicationThatDoesNotExist() = runBlocking {
        val result = repository().linkRepositoryToApp(RepositoryMapping("missing-app", "project-1", "owner", "repo", "main"))
        assertTrue(result.isFailure)
        assertNull(database.crashDao().getRepositoryMapping("missing-app"))
    }

    @Test
    fun mappingRejectsApplicationOwnedByAnotherProject() = runBlocking {
        database.crashDao().insertApplication(Application("app-1", "project-actual", "App", "com.example.app"))
        val result = repository().linkRepositoryToApp(RepositoryMapping("app-1", "project-requested", "owner", "repo", "main"))
        assertTrue(result.isFailure)
        assertNull(database.crashDao().getRepositoryMapping("app-1"))
    }

    @Test
    fun mappingPersistsWhenApplicationBelongsToTheSelectedProject() = runBlocking {
        database.crashDao().insertApplication(Application("app-1", "project-1", "App", "com.example.app"))
        val mapping = RepositoryMapping("app-1", "project-1", "owner", "repo", "main")
        val result = repository().linkRepositoryToApp(mapping)
        assertTrue(result.isSuccess)
        assertEquals(mapping, database.crashDao().getRepositoryMapping("app-1"))
    }

    // ---- v1.0.12 (D12): empty Bearer guard ----

    @Test
    fun blankDecryptedTokenFailsBeforeAnyNetworkCall() = runBlocking {
        // A stored token that decrypts to "" (plaintext garbage left by a
        // pre-v1.0.9 store, or a corrupt ENC2: value — decryptSecret
        // returns "" on any failure since F1) must fail fast as a missing
        // token instead of going out as an empty "Bearer " header.
        database.crashDao().insertGitHubConnection(
            com.example.domain.model.GitHubConnection(
                userId = "user-1",
                accessToken = "not-a-real-ciphertext",
                username = "octocat"
            )
        )
        val result = repository().fetchRepositories("user-1")
        assertTrue(result.isFailure)
        val failure = result.exceptionOrNull()
        assertTrue(
            "expected a missing-token failure, got: $failure",
            failure is IllegalStateException &&
                failure.message.orEmpty().contains("access token")
        )
    }

    @Test
    fun emptyStoredTokenFailsBeforeAnyNetworkCall() = runBlocking {
        database.crashDao().insertGitHubConnection(
            com.example.domain.model.GitHubConnection(
                userId = "user-1",
                accessToken = "",
                username = "octocat"
            )
        )
        val result = repository().fetchRepositories("user-1")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun validStoredTokenSendsABearerHeader() = runBlocking {
        val recordedHeaders = mutableListOf<String>()
        val api = RecordingGitHubApi(recordedHeaders)
        database.crashDao().insertGitHubConnection(
            com.example.domain.model.GitHubConnection(
                userId = "user-1",
                accessToken = com.example.util.SecurityUtils.encryptSecret("ghp_test-token"),
                username = "octocat"
            )
        )
        val repo = GitHubRepositoryImpl(database.crashDao(), api)
        val result = repo.fetchRepositories("user-1")
        assertTrue(result.isSuccess)
        assertEquals(listOf("Bearer ghp_test-token"), recordedHeaders)
    }

    @Test
    fun pullRequestBuildStateComesFromCheckRuns() = runBlocking {
        val api = RecordingGitHubApi(mutableListOf())
        database.crashDao().insertGitHubConnection(
            com.example.domain.model.GitHubConnection(
                userId = "user-1",
                accessToken = com.example.util.SecurityUtils.encryptSecret("ghp_test-token"),
                username = "octocat"
            )
        )
        val repo = GitHubRepositoryImpl(database.crashDao(), api)
        val result = repo.fetchPullRequestBuildState("user-1", "ali", "app", 7)
        assertTrue(result.isSuccess)
        assertEquals(com.example.domain.model.PrBuildState.FAILED, result.getOrNull())
    }

    private fun repository() = GitHubRepositoryImpl(database.crashDao(), UnusedGitHubApi)
    private object UnusedGitHubApi : GitHubApi {
        override suspend fun getUser(token: String): GitHubUserResponse = error("Not used")
        override suspend fun getRepositories(token: String, sort: String): List<GitHubRepoResponse> = error("Not used")
        override suspend fun getBranches(token: String, owner: String, repo: String): List<GitHubBranchResponse> = error("Not used")
        override suspend fun getFileContent(token: String, owner: String, repo: String, path: String, ref: String?): GitHubContentResponse = error("Not used")
        override suspend fun searchCode(token: String, query: String): GitHubSearchResponse = error("Not used")
        override suspend fun getRef(token: String, owner: String, repo: String, ref: String): GitHubRefResponse = error("Not used")
        override suspend fun createRef(token: String, owner: String, repo: String, body: GitHubCreateRefRequest): GitHubRefResponse = error("Not used")
        override suspend fun updateFile(token: String, owner: String, repo: String, path: String, body: GitHubUpdateFileRequest): GitHubUpdateFileResponse = error("Not used")
        override suspend fun createPullRequest(token: String, owner: String, repo: String, body: GitHubCreatePrRequest): GitHubPrResponse = error("Not used")
        override suspend fun getPullRequest(token: String, owner: String, repo: String, number: Int): GitHubPullRequestDetailResponse = error("Not used")
        override suspend fun getCheckRuns(token: String, owner: String, repo: String, sha: String): GitHubCheckRunsResponse = error("Not used")
    }

    /** Records every Authorization header it receives; all other calls fail. */
    private class RecordingGitHubApi(
        private val recordedHeaders: MutableList<String>
    ) : GitHubApi {
        override suspend fun getUser(token: String): GitHubUserResponse = error("Not used")
        override suspend fun getRepositories(token: String, sort: String): List<GitHubRepoResponse> {
            recordedHeaders += token
            return emptyList()
        }
        override suspend fun getBranches(token: String, owner: String, repo: String): List<GitHubBranchResponse> = error("Not used")
        override suspend fun getFileContent(token: String, owner: String, repo: String, path: String, ref: String?): GitHubContentResponse = error("Not used")
        override suspend fun searchCode(token: String, query: String): GitHubSearchResponse = error("Not used")
        override suspend fun getRef(token: String, owner: String, repo: String, ref: String): GitHubRefResponse = error("Not used")
        override suspend fun createRef(token: String, owner: String, repo: String, body: GitHubCreateRefRequest): GitHubRefResponse = error("Not used")
        override suspend fun updateFile(token: String, owner: String, repo: String, path: String, body: GitHubUpdateFileRequest): GitHubUpdateFileResponse = error("Not used")
        override suspend fun createPullRequest(token: String, owner: String, repo: String, body: GitHubCreatePrRequest): GitHubPrResponse = error("Not used")
        override suspend fun getPullRequest(token: String, owner: String, repo: String, number: Int): GitHubPullRequestDetailResponse {
            recordedHeaders += token
            return GitHubPullRequestDetailResponse(number, "open", GitHubPrHeadResponse("abc123"))
        }
        override suspend fun getCheckRuns(token: String, owner: String, repo: String, sha: String): GitHubCheckRunsResponse {
            assertEquals("abc123", sha)
            return GitHubCheckRunsResponse(
                2,
                listOf(
                    GitHubCheckRunResponse("completed", "success"),
                    GitHubCheckRunResponse("completed", "failure")
                )
            )
        }
    }
}
