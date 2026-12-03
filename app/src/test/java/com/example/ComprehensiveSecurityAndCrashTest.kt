package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.remote.BugsnagApi
import com.example.data.remote.SentryApi
import com.example.data.repository.CrashRepositoryImpl
import com.example.domain.model.*
import com.example.domain.repository.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config
@OptIn(ExperimentalCoroutinesApi::class)
class ComprehensiveSecurityAndCrashTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var database: AppDatabase
    private lateinit var crashRepository: CrashRepository
    private lateinit var context: Context
    private var activeUserId: String? = null
    private var githubSearchCalls = 0
    private var githubFileFetchCalls = 0
    private var githubBranchCalls = 0
    private var githubCommitCalls = 0
    private var githubPullRequestCalls = 0
    private var githubSearchResults: List<String> = emptyList()
    private var githubBaseFileContent = ""
    private var githubBranchFileContent: String? = null

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext<Context>()
        activeUserId = null
        githubSearchCalls = 0
        githubFileFetchCalls = 0
        githubBranchCalls = 0
        githubCommitCalls = 0
        githubPullRequestCalls = 0
        githubSearchResults = emptyList()
        githubBaseFileContent = ""
        githubBranchFileContent = null

        // Initialize Firebase for repository dependencies
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(context)
        }

        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        
        val fakeSentryApi = object : SentryApi {
            override suspend fun getIssues(authToken: String, orgSlug: String, projectSlug: String, query: String?) = emptyList<com.example.data.remote.SentryIssue>()
            override suspend fun getIssueEvents(authToken: String, issueId: String) = emptyList<com.example.data.remote.SentryEvent>()
        }
        val fakeBugsnagApi = object : BugsnagApi {
            override suspend fun getErrors(authToken: String, projectId: String, perPage: Int) = emptyList<com.example.data.remote.BugsnagError>()
            override suspend fun getErrorEvents(authToken: String, errorId: String, perPage: Int) = emptyList<com.example.data.remote.BugsnagEvent>()
        }
        val fakeGithubRepo = object : GitHubRepository {
            override suspend fun connectGitHub(userId: String, code: String) = Result.success(Unit)
            override suspend fun connectGitHubWithToken(userId: String, token: String) = Result.success(Unit)
            override suspend fun disconnectGitHub(userId: String) = Result.success(Unit)
            override suspend fun getGitHubConnection(userId: String) = Result.success(null)
            override suspend fun fetchRepositories(userId: String) = Result.success(emptyList<GitHubRepo>())
            override suspend fun fetchBranches(userId: String, owner: String, repo: String) = Result.success(emptyList<GitHubBranch>())
            override suspend fun linkRepositoryToApp(mapping: RepositoryMapping) = Result.success(Unit)
            override fun getMappingsForProject(projectId: String) = kotlinx.coroutines.flow.flowOf(emptyList<RepositoryMapping>())
            override suspend fun getMappingForApp(applicationId: String) = null
            override suspend fun fetchFileContent(userId: String, owner: String, repo: String, path: String, ref: String?): Result<String> {
                githubFileFetchCalls++
                val content = if (ref != null && ref != "main" && githubBranchFileContent != null) {
                    githubBranchFileContent!!
                } else {
                    githubBaseFileContent
                }
                return Result.success(content)
            }
            override suspend fun searchCode(userId: String, owner: String, repo: String, query: String, ref: String?): Result<List<String>> {
                githubSearchCalls++
                return Result.success(githubSearchResults)
            }
            override suspend fun createBranch(userId: String, owner: String, repo: String, branchName: String, fromRef: String): Result<String> {
                githubBranchCalls++
                return Result.success("sha")
            }
            override suspend fun commitChanges(userId: String, owner: String, repo: String, branchName: String, path: String, content: String, message: String): Result<Unit> {
                githubCommitCalls++
                return Result.success(Unit)
            }
            override suspend fun createPullRequest(userId: String, owner: String, repo: String, title: String, head: String, base: String, body: String): Result<String> {
                githubPullRequestCalls++
                return Result.success("https://github.com/test/pr/1")
            }
        }
        val fakeSymbolicationRepo = object : SymbolicationRepository {
            override fun getDebugSymbols(projectId: String) = kotlinx.coroutines.flow.flowOf(emptyList<DebugSymbolFile>())
            override suspend fun uploadDebugSymbol(file: DebugSymbolFile) = Result.success(Unit)
            override suspend fun deleteDebugSymbol(id: String) = Result.success(Unit)
            override suspend fun symbolicate(crashReport: CrashReport) = Result.success(
                SymbolicationReport(SymbolicationStatus.SUCCESSFULLY_SYMBOLICATED, emptyList())
            )
        }
        val fakeAiModelRepo = object : AIModelRepository {
            override fun getProviders(userId: String) = kotlinx.coroutines.flow.flowOf(emptyList<AIProvider>())
            override suspend fun getProviderById(userId: String, id: String) = null
            override suspend fun addProvider(provider: AIProvider) {}
            override suspend fun deleteProvider(userId: String, id: String) {}
            override suspend fun updateProviderStatus(userId: String, id: String, status: AIProviderStatus, syncTime: Long) {}
            override fun getModelsByProvider(userId: String, providerId: String) = kotlinx.coroutines.flow.flowOf(emptyList<AIModel>())
            override fun getAllAvailableModels(userId: String, freeOnly: Boolean) = kotlinx.coroutines.flow.flowOf(emptyList<AIModel>())
            override suspend fun getModelById(userId: String, id: String) = null
            override suspend fun syncModels(userId: String, providerId: String) = Result.success(Unit)
            override suspend fun testConnection(userId: String, providerId: String) = Result.success(Unit)
            override fun getRecentUsageLogs(userId: String) = kotlinx.coroutines.flow.flowOf(emptyList<AIUsageLog>())
            override fun getTotalCost(userId: String, since: Long) = kotlinx.coroutines.flow.flowOf(0.0)
            override suspend fun logUsage(log: AIUsageLog) {}
            override fun getUserSettings(userId: String) = kotlinx.coroutines.flow.flowOf(null)
            override suspend fun updateUserSettings(settings: AIUserSettings) {}
            override suspend fun setDefaultModel(userId: String, modelId: String) {}
            override suspend fun getDefaultModel(userId: String) = null
            override suspend fun generateResponse(userId: String, modelId: String, prompt: String, systemInstruction: String?, taskId: String?, taskType: AITaskType) = Result.success("")
        }

        val fakeAuthRepository = object : AuthRepository {
            override val currentUser: kotlinx.coroutines.flow.Flow<UserAccount?> =
                kotlinx.coroutines.flow.flow { emit(activeUserId?.let { UserAccount(id = it) }) }

            override fun getCurrentUserSync(): UserAccount? =
                activeUserId?.let { UserAccount(id = it) }

            override suspend fun signUp(
                email: String,
                password: String,
                displayName: String,
                organization: String
            ): Result<UserAccount> = Result.failure(UnsupportedOperationException())

            override suspend fun signIn(email: String, password: String): Result<UserAccount> =
                Result.failure(UnsupportedOperationException())

            override suspend fun signOut() {
                activeUserId = null
            }

            override suspend fun resetPassword(email: String, newPassword: String): Result<Unit> =
                Result.failure(UnsupportedOperationException())

            override suspend fun signInWithGoogle(idToken: String): Result<Unit> =
                Result.failure(UnsupportedOperationException())
        }

        // Use local Room storage with a mutable Firebase identity; do not bypass the project identity guard.
        crashRepository = CrashRepositoryImpl(
            firestore = null,
            crashDao = database.crashDao(),
            sentryApi = fakeSentryApi,
            bugsnagApi = fakeBugsnagApi,
            githubRepository = fakeGithubRepo,
            symbolicationRepository = fakeSymbolicationRepo,
            aiModelRepository = fakeAiModelRepo,
            auth = null,
            authRepository = fakeAuthRepository,
            currentUserIdProvider = { activeUserId }
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `test RBAC AccessControl rules logic`() {
        // Owner checks
        assertTrue(AccessControl.canDeleteProject(Role.OWNER))
        assertTrue(AccessControl.canManageProject(Role.OWNER))
        assertTrue(AccessControl.canManageMembers(Role.OWNER))
        
        // Admin checks
        assertFalse(AccessControl.canDeleteProject(Role.ADMIN))
        assertTrue(AccessControl.canManageProject(Role.ADMIN))
        assertTrue(AccessControl.canPurgeData(Role.ADMIN))
        
        // Developer checks
        assertFalse(AccessControl.canManageMembers(Role.DEVELOPER))
        assertTrue(AccessControl.canResolveCrashes(Role.DEVELOPER))
        
        // Viewer checks
        assertFalse(AccessControl.canResolveCrashes(Role.VIEWER))
        assertFalse(AccessControl.canManageIntegrations(Role.VIEWER))
    }

    @Test
    fun `test multi-tenant isolation - user cannot see other user projects`() = runTest(testDispatcher) {
        val userA = "user_a"
        val userB = "user_b"
        
        val projA = Project(id = "p_a", name = "Project A", ownerId = userA)
        val projB = Project(id = "p_b", name = "Project B", ownerId = userB)

        activeUserId = userA
        crashRepository.addProject(projA)
        activeUserId = userB
        crashRepository.addProject(projB)

        activeUserId = userA
        val projectsForA = crashRepository.getProjectsForUser(userA).first()
        assertEquals(1, projectsForA.size)
        assertEquals("p_a", projectsForA[0].id)

        activeUserId = userB
        val projectsForB = crashRepository.getProjectsForUser(userB).first()
        assertEquals(1, projectsForB.size)
        assertEquals("p_b", projectsForB[0].id)
    }

    @Test
    fun simulatedQaReportsRequireAnAuthenticatedOwnedProjectScope() = runTest(testDispatcher) {
        val userA = "qa_user_a"
        val userB = "qa_user_b"
        activeUserId = userA
        crashRepository.addProject(Project(id = "qa_project_a", name = "QA A", ownerId = userA))
        activeUserId = userB
        crashRepository.addProject(Project(id = "qa_project_b", name = "QA B", ownerId = userB))

        val dao = database.crashDao()
        dao.insertCrash(
            CrashReport(
                id = "qa_report_a",
                projectId = "qa_project_a",
                userId = userA,
                isSimulatedQaReport = true,
                exceptionType = "IllegalStateException",
                message = "owned QA report"
            )
        )
        dao.insertCrash(
            CrashReport(
                id = "qa_report_b",
                projectId = "qa_project_b",
                userId = userB,
                isSimulatedQaReport = true,
                exceptionType = "IllegalArgumentException",
                message = "foreign QA report"
            )
        )
        dao.insertCrash(
            CrashReport(
                id = "qa_legacy_unowned",
                projectId = "qa_project_a",
                userId = "",
                isSimulatedQaReport = true,
                exceptionType = "RuntimeException",
                message = "legacy QA report in an owned project"
            )
        )

        activeUserId = null
        assertTrue(crashRepository.getSimulatedQaReports().first().isEmpty())

        activeUserId = userA
        assertEquals(
            setOf("qa_report_a", "qa_legacy_unowned"),
            crashRepository.getSimulatedQaReports().first().map { it.id }.toSet()
        )

        activeUserId = userB
        assertEquals(
            setOf("qa_report_b"),
            crashRepository.getSimulatedQaReports().first().map { it.id }.toSet()
        )
    }

    @Test
    fun `local cached data and notification mutations stay within active user projects`() = runTest(testDispatcher) {
        val userA = "local_user_a"
        val userB = "local_user_b"

        activeUserId = userA
        crashRepository.addProject(Project(id = "local_project_a", name = "A", ownerId = userA))
        activeUserId = userB
        crashRepository.addProject(Project(id = "local_project_b", name = "B", ownerId = userB))

        val dao = database.crashDao()
        dao.insertCrash(
            CrashReport(
                id = "local_crash_a",
                projectId = "local_project_a",
                applicationId = "local_app_a",
                userId = userA,
                exceptionType = "IllegalStateException",
                message = "owned crash",
                stackTrace = "at A.kt:1"
            )
        )
        dao.insertCrash(
            CrashReport(
                id = "local_crash_b",
                projectId = "local_project_b",
                applicationId = "local_app_b",
                userId = userB,
                exceptionType = "IllegalArgumentException",
                message = "foreign crash",
                stackTrace = "at B.kt:1"
            )
        )
        dao.insertIssue(Issue(id = "local_issue_a", projectId = "local_project_a", title = "Owned issue"))
        dao.insertIssue(Issue(id = "local_issue_b", projectId = "local_project_b", title = "Foreign issue"))
        dao.insertNotification(
            SystemNotification(
                id = "local_notification_a",
                projectId = "local_project_a",
                ownerUserId = userA,
                title = "Owned",
                message = "A"
            )
        )
        dao.insertNotification(
            SystemNotification(
                id = "local_notification_b",
                projectId = "local_project_b",
                ownerUserId = userB,
                title = "Foreign",
                message = "B"
            )
        )
        dao.insertNotification(
            SystemNotification(
                id = "local_global_notification_a",
                ownerUserId = userA,
                title = "Owned global",
                message = "A"
            )
        )
        dao.insertNotification(
            SystemNotification(
                id = "local_global_notification_b",
                ownerUserId = userB,
                title = "Foreign global",
                message = "B"
            )
        )

        activeUserId = userA

        assertEquals(setOf("local_crash_a"), crashRepository.getAllCrashes().first().map { it.id }.toSet())
        assertEquals(setOf("local_issue_a"), crashRepository.getAllIssues().first().map { it.id }.toSet())
        assertEquals(
            setOf("local_notification_a", "local_global_notification_a"),
            crashRepository.getNotifications().first().map { it.id }.toSet()
        )
        assertEquals(2, crashRepository.getUnreadNotificationCount().first())

        assertTrue(crashRepository.getLatestCrashes("local_project_b").first().isEmpty())
        assertNull(crashRepository.getCrashDetails("local_crash_b").first())
        assertTrue(crashRepository.getIssues("local_project_b").first().isEmpty())
        assertNull(crashRepository.getIssueDetails("local_project_b", "local_issue_b").first())
        assertTrue(crashRepository.getNotificationsForProject("local_project_b").first().isEmpty())

        val foreignNotificationWrite = runCatching {
            crashRepository.addNotification(
                SystemNotification(id = "foreign_write", projectId = "local_project_b", title = "Foreign", message = "B")
            )
        }
        assertTrue(foreignNotificationWrite.isFailure)

        val foreignOwnerNotificationWrite = runCatching {
            crashRepository.addNotification(
                SystemNotification(
                    id = "foreign_owner_write",
                    ownerUserId = userB,
                    title = "Foreign global",
                    message = "B"
                )
            )
        }
        assertTrue(foreignOwnerNotificationWrite.isFailure)

        val foreignNotificationRead = runCatching {
            crashRepository.markNotificationAsRead("local_notification_b")
        }
        assertTrue(foreignNotificationRead.isFailure)
        val foreignGlobalNotificationRead = runCatching {
            crashRepository.markNotificationAsRead("local_global_notification_b")
        }
        assertTrue(foreignGlobalNotificationRead.isFailure)
        assertFalse(
            dao.getNotificationsForUserAndProject(userB, "local_project_b").first().single().isRead
        )
        assertFalse(
            dao.getNotificationsForUser(userB).first().single { it.id == "local_global_notification_b" }.isRead
        )

        crashRepository.markAllNotificationsAsRead()
        assertTrue(dao.getNotificationsForUser(userA).first().all { it.isRead })
        assertTrue(dao.getNotificationsForUser(userB).first().none { it.isRead })

        crashRepository.clearNotifications()
        assertTrue(dao.getNotificationsForUser(userA).first().isEmpty())
        assertEquals(2, dao.getNotificationsForUser(userB).first().size)

        activeUserId = userB
        assertEquals(
            setOf("local_notification_b", "local_global_notification_b"),
            crashRepository.getNotifications().first().map { it.id }.toSet()
        )
        assertEquals(2, crashRepository.getUnreadNotificationCount().first())
        activeUserId = userA

        // Writes and secondary repository surfaces must enforce the same owner boundary.
        val foreignCrashWrite = runCatching {
            crashRepository.addCrash(
                CrashReport(
                    id = "foreign_crash_write",
                    projectId = "local_project_b",
                    exceptionType = "SecurityException",
                    message = "must not be stored"
                )
            )
        }
        assertTrue(foreignCrashWrite.isFailure)

        val foreignIssueWrite = runCatching {
            crashRepository.addIssue(Issue(id = "foreign_issue_write", projectId = "local_project_b", title = "must not be stored"))
        }
        assertTrue(foreignIssueWrite.isFailure)

        crashRepository.updateCrashStatus("local_crash_b", true)
        assertFalse(dao.getCrashDetails("local_crash_b").first()?.isResolved ?: true)
        assertTrue(crashRepository.getProjectMembers("local_project_b").first().isEmpty())
        assertTrue(crashRepository.getAuditLogsForProject("local_project_b").first().isEmpty())
        assertTrue(crashRepository.getFixSuggestions("local_crash_b").first().isEmpty())

        val syntheticInvite = crashRepository.addProjectMember(
            "local_project_a", "not-registered@example.com", Role.DEVELOPER, userA
        )
        assertTrue(syntheticInvite.isFailure)

        dao.insertVerification(
            CrashVerificationRecord(id = "owned_verification", projectId = "local_project_a", crashId = "local_crash_a")
        )
        dao.insertVerification(
            CrashVerificationRecord(id = "foreign_verification", projectId = "local_project_b", crashId = "local_crash_b")
        )
        assertEquals(
            setOf("owned_verification"),
            crashRepository.getAllVerifications().first().map { it.id }.toSet()
        )

        val forgedVerification = runCatching {
            crashRepository.addVerificationRecord(
                CrashVerificationRecord(
                    id = "forged_verification",
                    projectId = "local_project_a",
                    crashId = "local_crash_a",
                    status = VerificationStatus.FIX_VERIFIED_IN_TEST
                )
            )
        }
        assertTrue(forgedVerification.isFailure)

        dao.insertIntegration(
            Integration(
                id = "owned_webhook",
                projectId = "local_project_a",
                type = IntegrationType.WEBHOOK,
                webhookSecret = "test-signing-secret"
            )
        )
        val unsignedWebhook = crashRepository.validateWebhook(
            projectId = "local_project_a",
            integrationId = "owned_webhook",
            payload = """{"event":"test"}""",
            signatureHeader = null
        )
        assertTrue(unsignedWebhook.isSuccess)
        assertFalse(unsignedWebhook.getOrThrow())

        val purgeWithoutTransactionalPath = crashRepository.purgeOldCrashes("local_project_a", userA)
        assertTrue(purgeWithoutTransactionalPath.isFailure)

        val simulatedVerification = crashRepository.verifyFix(
            crashId = "local_crash_a",
            fixSuggestionId = null,
            newVersion = "2.0",
            buildId = "not-a-real-build",
            scenarioName = "not-executed",
            simulatedOutcome = VerificationStatus.FIX_VERIFIED_IN_TEST
        )
        assertTrue(simulatedVerification.isSuccess)
        val simulatedRecord = simulatedVerification.getOrThrow()
        assertEquals(VerificationStatus.INCONCLUSIVE, simulatedRecord.status)
        assertFalse(simulatedRecord.environmentValid)
    }



    @Test
    fun projectAuditAndVerificationStreamsDropRowsWhenProjectAccessIsRevoked() = runTest(testDispatcher) {
        val userId = "project_audit_scope_user"
        val projectId = "project_audit_scope_project"
        activeUserId = userId
        crashRepository.addProject(Project(id = projectId, name = "Scoped project", ownerId = userId))

        val dao = database.crashDao()
        dao.insertCrash(
            CrashReport(
                id = "audit_scope_crash",
                projectId = projectId,
                userId = userId,
                exceptionType = "IllegalStateException",
                message = "Crash for verification"
            )
        )
        dao.insertProjectMember(
            ProjectMember(
                projectId = projectId,
                userId = "member_user",
                userEmail = "member@example.com",
                role = Role.DEVELOPER
            )
        )
        dao.insertAuditLog(
            AuditLog(
                id = "scope_audit_log",
                projectId = projectId,
                userId = userId,
                action = "PROJECT_UPDATED",
                details = "Scoped audit event"
            )
        )
        dao.insertVerification(
            CrashVerificationRecord(
                id = "scope_verification",
                projectId = projectId,
                crashId = "audit_scope_crash"
            )
        )
        dao.insertFixSuggestion(
            FixSuggestion(
                id = "scope_fix_suggestion",
                crashId = "audit_scope_crash",
                originalCode = "throw oldError()",
                suggestedCode = "throw newError()",
                explanation = "Scoped fix suggestion"
            )
        )
        dao.insertCrash(
            CrashReport(
                id = "scope_qa_report",
                projectId = projectId,
                userId = userId,
                exceptionType = "IllegalArgumentException",
                message = "Scoped QA fixture",
                isSimulatedQaReport = true
            )
        )

        val members = MutableStateFlow<List<ProjectMember>>(emptyList())
        val projectAudit = MutableStateFlow<List<AuditLog>>(emptyList())
        val recentAudit = MutableStateFlow<List<AuditLog>>(emptyList())
        val allVerifications = MutableStateFlow<List<CrashVerificationRecord>>(emptyList())
        val projectVerifications = MutableStateFlow<List<CrashVerificationRecord>>(emptyList())
        val crashVerifications = MutableStateFlow<List<CrashVerificationRecord>>(emptyList())
        val qaReports = MutableStateFlow<List<CrashReport>>(emptyList())
        val fixSuggestions = MutableStateFlow<List<FixSuggestion>>(emptyList())
        backgroundScope.launch(testDispatcher) {
            crashRepository.getProjectMembers(projectId).collect { members.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getAuditLogsForProject(projectId).collect { projectAudit.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getRecentAuditLogs().collect { recentAudit.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getAllVerifications().collect { allVerifications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getVerificationsByProject(projectId).collect { projectVerifications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getVerificationsByCrash("audit_scope_crash").collect { crashVerifications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getSimulatedQaReports().collect { qaReports.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getFixSuggestions("audit_scope_crash").collect { fixSuggestions.value = it }
        }

        members.first { it.singleOrNull()?.userId == "member_user" }
        projectAudit.first { it.singleOrNull()?.id == "scope_audit_log" }
        recentAudit.first { it.singleOrNull()?.id == "scope_audit_log" }
        allVerifications.first { it.singleOrNull()?.id == "scope_verification" }
        projectVerifications.first { it.singleOrNull()?.id == "scope_verification" }
        crashVerifications.first { it.singleOrNull()?.id == "scope_verification" }
        qaReports.first { it.singleOrNull()?.id == "scope_qa_report" }
        fixSuggestions.first { it.singleOrNull()?.id == "scope_fix_suggestion" }

        dao.deleteProject(projectId)

        members.first { it.isEmpty() }
        projectAudit.first { it.isEmpty() }
        recentAudit.first { it.isEmpty() }
        allVerifications.first { it.isEmpty() }
        projectVerifications.first { it.isEmpty() }
        crashVerifications.first { it.isEmpty() }
        qaReports.first { it.isEmpty() }
        fixSuggestions.first { it.isEmpty() }
    }

    @Test
    fun projectSpecificDiagnosticStreamsDropRowsWhenProjectAccessIsRevoked() = runTest(testDispatcher) {
        val userId = "project_screen_scope_user"
        val projectId = "project_screen_scope_project"
        activeUserId = userId
        crashRepository.addProject(Project(id = projectId, name = "Scoped project", ownerId = userId))

        val dao = database.crashDao()
        dao.insertApplication(
            Application(id = "screen_application", projectId = projectId, ownerId = userId, name = "Screen app")
        )
        dao.insertCrash(
            CrashReport(
                id = "screen_crash",
                projectId = projectId,
                userId = userId,
                exceptionType = "IllegalStateException",
                message = "Screen crash"
            )
        )
        dao.insertIssue(Issue(id = "screen_issue", projectId = projectId, title = "Screen issue"))
        dao.insertIntegration(
            Integration(id = "screen_integration", projectId = projectId, name = "Screen integration")
        )

        val applications = MutableStateFlow<List<Application>>(emptyList())
        val crashes = MutableStateFlow<List<CrashReport>>(emptyList())
        val crashDetails = MutableStateFlow<CrashReport?>(null)
        val issues = MutableStateFlow<List<Issue>>(emptyList())
        val issueDetails = MutableStateFlow<Issue?>(null)
        val integrations = MutableStateFlow<List<Integration>>(emptyList())
        backgroundScope.launch(testDispatcher) {
            crashRepository.getApplications(projectId).collect { applications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getLatestCrashes(projectId, null).collect { crashes.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getCrashDetails("screen_crash").collect { crashDetails.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getIssues(projectId).collect { issues.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getIssueDetails(projectId, "screen_issue").collect { issueDetails.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getIntegrations(projectId).collect { integrations.value = it }
        }

        applications.first { it.singleOrNull()?.id == "screen_application" }
        crashes.first { it.singleOrNull()?.id == "screen_crash" }
        crashDetails.first { it?.id == "screen_crash" }
        issues.first { it.singleOrNull()?.id == "screen_issue" }
        issueDetails.first { it?.id == "screen_issue" }
        integrations.first { it.singleOrNull()?.id == "screen_integration" }

        // All records remain cached; authorization changes must still invalidate every
        // active project-scoped diagnostic stream without waiting for a data-table write.
        dao.deleteProject(projectId)

        applications.first { it.isEmpty() }
        crashes.first { it.isEmpty() }
        crashDetails.first { it == null }
        issues.first { it.isEmpty() }
        issueDetails.first { it == null }
        integrations.first { it.isEmpty() }
    }

    @Test
    fun duplicateIssueIdsRemainDistinctAndStatusMutationTargetsOnlySelectedProject() = runTest(testDispatcher) {
        val userId = "duplicate_issue_scope_user"
        val firstProjectId = "duplicate_issue_project_a"
        val secondProjectId = "duplicate_issue_project_b"
        activeUserId = userId
        crashRepository.addProject(Project(id = firstProjectId, name = "Alpha", ownerId = userId))
        crashRepository.addProject(Project(id = secondProjectId, name = "Beta", ownerId = userId))

        val dao = database.crashDao()
        dao.insertIssue(Issue(id = "shared_issue", projectId = firstProjectId, title = "Alpha issue"))
        dao.insertIssue(Issue(id = "shared_issue", projectId = secondProjectId, title = "Beta issue"))

        assertEquals(2, crashRepository.getAllIssues().first().size)

        crashRepository.updateIssueStatus(
            secondProjectId,
            "shared_issue",
            com.example.domain.model.IssueStatus.RESOLVED
        )

        val issuesByProject = crashRepository.getAllIssues().first().associateBy { it.projectId }
        assertEquals(com.example.domain.model.IssueStatus.NEW, issuesByProject[firstProjectId]?.status)
        assertEquals(com.example.domain.model.IssueStatus.RESOLVED, issuesByProject[secondProjectId]?.status)
    }

    @Test
    fun projectDataStreamsDropRowsWhenProjectAccessIsRevoked() = runTest(testDispatcher) {
        val userId = "project_data_scope_user"
        val projectId = "project_data_scope_project"
        activeUserId = userId
        crashRepository.addProject(Project(id = projectId, name = "Scoped project", ownerId = userId))

        val dao = database.crashDao()
        dao.insertApplication(
            Application(id = "scoped_application", projectId = projectId, ownerId = userId, name = "Scoped app")
        )
        dao.insertCrash(
            CrashReport(
                id = "scoped_crash",
                projectId = projectId,
                userId = userId,
                exceptionType = "IllegalStateException",
                message = "Scoped crash"
            )
        )
        dao.insertIssue(Issue(id = "scoped_issue", projectId = projectId, title = "Scoped issue"))

        val applications = MutableStateFlow<List<Application>>(emptyList())
        val crashes = MutableStateFlow<List<CrashReport>>(emptyList())
        val issues = MutableStateFlow<List<Issue>>(emptyList())
        backgroundScope.launch(testDispatcher) {
            crashRepository.getAllApplications().collect { applications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getAllCrashes().collect { crashes.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getAllIssues().collect { issues.value = it }
        }

        applications.first { it.singleOrNull()?.id == "scoped_application" }
        crashes.first { it.singleOrNull()?.id == "scoped_crash" }
        issues.first { it.singleOrNull()?.id == "scoped_issue" }

        // Cached records remain stored, but a revoked project must no longer be
        // visible through any active project-aggregating read stream.
        dao.deleteProject(projectId)

        applications.first { it.isEmpty() }
        crashes.first { it.isEmpty() }
        issues.first { it.isEmpty() }
    }

    @Test
    fun notificationStreamsDropProjectRowsWhenProjectAccessIsRevoked() = runTest(testDispatcher) {
        val userId = "notification_scope_user"
        val projectId = "notification_scope_project"
        activeUserId = userId
        crashRepository.addProject(Project(id = projectId, name = "Scoped project", ownerId = userId))

        val dao = database.crashDao()
        dao.insertNotification(
            SystemNotification(
                id = "project_notification",
                projectId = projectId,
                ownerUserId = userId,
                title = "Project alert",
                message = "Visible while project access exists"
            )
        )
        dao.insertNotification(
            SystemNotification(
                id = "global_notification",
                ownerUserId = userId,
                title = "Account alert",
                message = "Remains visible without project access"
            )
        )

        val allNotifications = MutableStateFlow<List<SystemNotification>>(emptyList())
        val projectNotifications = MutableStateFlow<List<SystemNotification>>(emptyList())
        val unreadCount = MutableStateFlow(-1)
        backgroundScope.launch(testDispatcher) {
            crashRepository.getNotifications().collect { allNotifications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getNotificationsForProject(projectId).collect { projectNotifications.value = it }
        }
        backgroundScope.launch(testDispatcher) {
            crashRepository.getUnreadNotificationCount().collect { unreadCount.value = it }
        }

        allNotifications.first { rows -> rows.map { it.id }.toSet() == setOf("project_notification", "global_notification") }
        projectNotifications.first { rows -> rows.singleOrNull()?.id == "project_notification" }
        unreadCount.first { it == 2 }

        // Removing project access does not delete cached notification rows. The active
        // subscriptions must nevertheless stop exposing them immediately.
        dao.deleteProject(projectId)

        allNotifications.first { rows -> rows.map { it.id } == listOf("global_notification") }
        projectNotifications.first { it.isEmpty() }
        unreadCount.first { it == 1 }
    }

    @Test
    fun `fix generation rejects unknown source locations before searching GitHub`() = runTest(testDispatcher) {
        val crash = seedFixContext()
        val diagnosis = AIDiagnosis(
            crashId = crash.id,
            sourceLocation = "Unknown",
            certainty = DiagnosisCertainty.UNKNOWN
        )

        val result = crashRepository.generateFixSuggestion(crash, diagnosis)

        assertTrue(result.isFailure)
        assertEquals(0, githubSearchCalls)
        assertEquals(0, githubFileFetchCalls)
    }

    @Test
    fun `fix generation rejects source lines absent from raw or symbolicated evidence`() = runTest(testDispatcher) {
        val crash = seedFixContext()
        val diagnosis = AIDiagnosis(
            crashId = crash.id,
            sourceLocation = "ProfileFragment.kt:75",
            certainty = DiagnosisCertainty.HIGHLY_LIKELY
        )

        val result = crashRepository.generateFixSuggestion(crash, diagnosis)

        assertTrue(result.isFailure)
        assertEquals(0, githubSearchCalls)
        assertEquals(0, githubFileFetchCalls)
    }

    @Test
    fun `fix generation rejects ambiguous repository files instead of choosing the first result`() = runTest(testDispatcher) {
        val crash = seedFixContext()
        githubSearchResults = listOf(
            "app/src/main/java/com/example/ProfileFragment.kt",
            "feature/src/main/java/com/example/ProfileFragment.kt"
        )
        val diagnosis = AIDiagnosis(
            crashId = crash.id,
            sourceLocation = "ProfileFragment.kt:74",
            certainty = DiagnosisCertainty.CONFIRMED
        )

        val result = crashRepository.generateFixSuggestion(crash, diagnosis)

        assertTrue(result.isFailure)
        assertEquals(1, githubSearchCalls)
        assertEquals(0, githubFileFetchCalls)
    }

    @Test
    fun `PR creation refuses a source file changed since fix generation`() = runTest(testDispatcher) {
        val crash = seedFixContext()
        val fix = seedFixSuggestion(crash.id)
        githubBaseFileContent = "fun changedSinceSuggestion() {}"
        database.crashDao().insertFixSuggestion(fix)

        val result = crashRepository.applyFixAndCreatePR(fix.id, "fix-user")

        assertTrue(result.isFailure)
        assertEquals(1, githubFileFetchCalls)
        assertEquals(0, githubBranchCalls)
        assertEquals(0, githubCommitCalls)
        assertEquals(0, githubPullRequestCalls)
        assertEquals(FixStatus.PROPOSED, database.crashDao().getFixSuggestionById(fix.id)?.status)
    }

    @Test
    fun `PR creation rechecks the branch source before committing to avoid a base race`() = runTest(testDispatcher) {
        val crash = seedFixContext()
        val fix = seedFixSuggestion(crash.id)
        githubBaseFileContent = fix.originalCode
        githubBranchFileContent = "fun changedAfterBranchCreation() {}"
        database.crashDao().insertFixSuggestion(fix)

        val result = crashRepository.applyFixAndCreatePR(fix.id, "fix-user")

        assertTrue(result.isFailure)
        assertEquals(2, githubFileFetchCalls)
        assertEquals(1, githubBranchCalls)
        assertEquals(0, githubCommitCalls)
        assertEquals(0, githubPullRequestCalls)
    }

    @Test
    fun `test crash lifecycle from creation to resolution`() = runTest(testDispatcher) {
        val userId = "dev_1"
        val projectId = "proj_123"
        val appId = "app_android"
        activeUserId = userId

        // 1. Setup Project & App
        crashRepository.addProject(Project(id = projectId, name = "Test Proj", ownerId = userId))
        crashRepository.addApplication(Application(id = appId, projectId = projectId, name = "Android App"))
        
        // 2. Ingest Crash
        val crashId = UUID.randomUUID().toString()
        val report = CrashReport(
            id = crashId,
            projectId = projectId,
            applicationId = appId,
            exceptionType = "NullPointerException",
            message = "Attempt to invoke virtual method on null object reference",
            stackTrace = "at com.example.MainActivity.onCreate(MainActivity.kt:25)",
            severity = Severity.CRITICAL
        )
        crashRepository.addCrash(report)
        
        // 3. Verify Reception
        val crash = crashRepository.getCrashDetails(crashId).first()
        assertNotNull(crash)
        assertEquals("NullPointerException", crash?.exceptionType)
        
        // 4. Resolve Crash
        crashRepository.updateCrashStatus(crashId, true)
        val resolvedCrash = crashRepository.getCrashDetails(crashId).first()
        assertTrue(resolvedCrash?.isResolved == true)
        
        // 5. Verify in resolved filter
        val allCrashes = crashRepository.getLatestCrashes(projectId).first()
        assertTrue(allCrashes.any { it.id == crashId && it.isResolved })
    }

    private suspend fun seedFixContext(): CrashReport {
        val userId = "fix-user"
        val projectId = "fix-project"
        val applicationId = "fix-app"
        activeUserId = userId
        crashRepository.addProject(Project(id = projectId, name = "Fix Project", ownerId = userId))
        crashRepository.addApplication(Application(id = applicationId, projectId = projectId, name = "Fix App"))
        database.crashDao().insertRepositoryMapping(
            RepositoryMapping(
                applicationId = applicationId,
                projectId = projectId,
                repoOwner = "test-owner",
                repoName = "test-repo",
                defaultBranch = "main"
            )
        )
        val report = CrashReport(
            id = "fix-crash",
            projectId = projectId,
            applicationId = applicationId,
            userId = userId,
            exceptionType = "IllegalStateException",
            message = "Invalid application state",
            stackTrace = "at com.example.ProfileFragment.onCreate(ProfileFragment.kt:74)"
        )
        crashRepository.addCrash(report)
        return crashRepository.getCrashDetails(report.id).first()
            ?: error("Seeded crash was not available to the active user.")
    }

    private fun seedFixSuggestion(crashId: String): FixSuggestion = FixSuggestion(
        id = "fix-suggestion-1",
        crashId = crashId,
        originalCode = "fun original() {}",
        suggestedCode = "fun updated() {}",
        filePath = "app/src/main/java/com/example/ProfileFragment.kt",
        branchName = "fix/illegal-state-exception-abcde",
        status = FixStatus.PROPOSED
    )

    @Test
    fun `test AES-GCM credential masking and encryption logic`() = runTest(testDispatcher) {
        val rawConfig = "{\"apiKey\": \"secret-12345-key\"}"
        // v1.0.9: plaintext is REFUSED, not masked — decryptSecret no longer
        // returns unencrypted material, so maskSecret has nothing to mask and
        // returns "". A plaintext value must never surface, even masked.
        val maskedPlaintext = com.example.util.SecurityUtils.maskSecret(rawConfig)
        assertEquals("", maskedPlaintext)
        assertFalse(maskedPlaintext.contains("secret-12345"))

        val encrypted = try {
            com.example.util.SecurityUtils.encryptSecret(rawConfig)
        } catch (error: java.security.KeyStoreException) {
            org.junit.Assume.assumeNoException(
                "Android Keystore is unavailable in Robolectric; run the AES-GCM check on device.",
                error
            )
            return@runTest
        }
        
        assertNotEquals(rawConfig, encrypted)
        assertTrue(encrypted.length > rawConfig.length)
        
        val decrypted = com.example.util.SecurityUtils.decryptSecret(encrypted)
        assertEquals(rawConfig, decrypted)
    }

    @Test
    fun `legacy ENC secrets are dropped instead of decrypted with embedded key`() {
        val legacyPayload = "ENC:c29tZS1sZWdhY3ktY2lwaGVydGV4dA=="
        assertEquals("", com.example.util.SecurityUtils.decryptSecret(legacyPayload))
        assertEquals("", com.example.util.SecurityUtils.maskSecret(legacyPayload))
    }

    @Test
    fun `plaintext secrets are refused instead of decrypted (v1_0_9)`() {
        assertEquals("", com.example.util.SecurityUtils.decryptSecret("secret-12345-key"))
        assertEquals("", com.example.util.SecurityUtils.decryptSecret("{\"apiKey\": \"secret-12345-key\"}"))
        assertEquals("", com.example.util.SecurityUtils.maskSecret("secret-12345-key"))
        assertEquals("", com.example.util.SecurityUtils.decryptSecret(""))
    }

    @Test
    fun `simulated QA reports are excluded from real crash feeds and issues`() = runTest(testDispatcher) {
        val userId = "dev_qa_isolation"
        val projectId = "proj_qa_isolation"
        activeUserId = userId
        crashRepository.addProject(Project(id = projectId, name = "Isolation Proj", ownerId = userId))

        crashRepository.addCrash(
            CrashReport(
                id = "real_prod_crash",
                projectId = projectId,
                userId = userId,
                exceptionType = "IllegalStateException",
                message = "Real device crash",
                stackTrace = "at com.example.App.run(App.kt:10)",
                severity = Severity.HIGH,
                source = IntegrationType.SENTRY,
                isSimulatedQaReport = false
            )
        )
        crashRepository.addCrash(
            CrashReport(
                id = "simulated_qa_crash",
                projectId = projectId,
                userId = userId,
                exceptionType = "AssertionError",
                message = "Simulated failure",
                stackTrace = "at Sandbox.kt:1",
                severity = Severity.LOW,
                source = IntegrationType.INTERNAL_QA,
                isSimulatedQaReport = true
            )
        )

        val latestReal = crashRepository.getLatestCrashes(projectId).first()
        val allReal = crashRepository.getAllCrashes().first()
        val pagedReal = crashRepository.getCrashPage(projectId, null, null, 20).crashes
        val simulatedOnly = crashRepository.getSimulatedQaReports(projectId).first()
        val issues = crashRepository.getIssues(projectId).first()

        assertEquals(listOf("real_prod_crash"), latestReal.map { it.id })
        assertEquals(listOf("real_prod_crash"), allReal.map { it.id })
        assertEquals(listOf("real_prod_crash"), pagedReal.map { it.id })
        assertEquals(listOf("simulated_qa_crash"), simulatedOnly.map { it.id })
        assertEquals(1, issues.size)
        assertEquals("IllegalStateException", issues.first().title)
    }
}
