package com.example.screenshots

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.repository.VibeStudioRepositoryImpl
import com.example.domain.model.AgentConnectionStatus
import com.example.domain.model.AIProvider
import com.example.domain.model.AIProviderStatus
import com.example.domain.model.AIModel
import com.example.domain.model.AITaskType
import com.example.domain.model.AIUsageLog
import com.example.domain.model.AIUserSettings
import com.example.domain.model.CrashReport
import com.example.domain.model.DebugSymbolFile
import com.example.domain.model.GitHubBranch
import com.example.domain.model.GitHubConnection
import com.example.domain.model.GitHubRepo
import com.example.domain.model.IntegrationType
import com.example.domain.model.Integration
import com.example.domain.model.IntegrationStatus
import com.example.domain.model.MemberStatus
import com.example.domain.model.ModelTeam
import com.example.domain.model.Project
import com.example.domain.model.RepositoryMapping
import com.example.domain.model.Role
import com.example.domain.model.SdkSetupStatus
import com.example.domain.model.Severity
import com.example.domain.model.SymbolicationReport
import com.example.domain.model.TeamExecution
import com.example.domain.model.TeamMember
import com.example.domain.model.TeamUsageRecord
import com.example.domain.model.TestEvent
import com.example.domain.model.TestSession
import com.example.domain.model.TestSessionStatus
import com.example.domain.model.UserAccount
import com.example.domain.repository.AIModelRepository
import com.example.domain.repository.CrashRepository
import com.example.domain.repository.AIModelTeamRepository
import com.example.domain.repository.GitHubRepository
import com.example.domain.repository.LiveTestingRepository
import com.example.domain.repository.SymbolicationRepository
import com.example.presentation.ui.screens.AnalyticsScreen
import com.example.presentation.ui.screens.CrashDetailScreen
import com.example.presentation.ui.screens.CrashesContent
import com.example.presentation.ui.screens.DebugSymbolsScreen
import com.example.presentation.ui.screens.DevDebugCenterScreen
import com.example.presentation.ui.screens.FixAssistantScreen
import com.example.presentation.ui.screens.FixHistoryScreen
import com.example.presentation.ui.screens.GitHubConnectScreen
import com.example.presentation.ui.screens.IntegrationsContent
import com.example.presentation.ui.screens.IssuesScreen
import com.example.presentation.ui.screens.LiveSessionScreen
import com.example.presentation.ui.screens.LiveTestingScreen
import com.example.presentation.ui.screens.LoginScreen
import com.example.presentation.ui.screens.MyAppsDiagnosisScreen
import com.example.presentation.ui.screens.SettingsScreen
import com.example.presentation.ui.screens.TryCrashScreen
import com.example.presentation.ui.screens.VibeStudioScreen
import com.example.presentation.viewmodel.AnalyticsViewModel
import com.example.presentation.viewmodel.CrashDetailViewModel
import com.example.presentation.viewmodel.CrashesUiState
import com.example.presentation.viewmodel.DebugSymbolsViewModel
import com.example.presentation.viewmodel.DevDebugCenterViewModel
import com.example.presentation.viewmodel.FakeAuthRepository
import com.example.presentation.viewmodel.FakeCrashRepository
import com.example.presentation.viewmodel.FixAssistantViewModel
import com.example.presentation.viewmodel.FixHistoryViewModel
import com.example.presentation.viewmodel.GitHubViewModel
import com.example.presentation.viewmodel.IntegrationsUiState
import com.example.presentation.viewmodel.IssuesViewModel
import com.example.presentation.viewmodel.LiveTestingViewModel
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.MyAppsDiagnosisViewModel
import com.example.presentation.viewmodel.VibeStudioViewModel
import com.example.ui.theme.CrashIntelligenceTheme
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PNG screenshots of the 16 destinations that need fake data, rendered with
 * the existing test fakes (FakeAuthRepository / FakeCrashRepository seeded
 * with one project and one crash, plus inline empty fakes copied from the
 * existing ViewModel tests). VibeStudio and DevDebugCenter use the real
 * VibeStudioRepositoryImpl over an in-memory Room database, as in
 * AppBuilderWizardTest, because the interface has 84 methods.
 *
 * Opt-in only, so the normal unit-test suite stays fast:
 *   ./gradlew :app:testDebugUnitTest -Dscreenshots=true \
 *     --tests "com.example.screenshots.FakeDataScreensScreenshotTest"
 *
 * PNGs land in app/build/screenshots/ (override with -Dscreenshots.dir=<path>),
 * one file per screen: login.png, crash-detail.png, fix-assistant.png,
 * fix-history.png, issues.png, analytics.png, live-testing.png,
 * live-session.png, github-connect.png, debug-symbols.png, vibe-studio.png,
 * dev-debug-center.png, settings.png, my-apps-diagnosis.png, integrations.png, crashes.png.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class FakeDataScreensScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val user = UserAccount(id = "user-1", email = "dev@example.com", displayName = "مطوّر")

    private fun crashRepository() = FakeCrashRepository().apply {
        projects.value = listOf(Project(id = "project-1", name = "تطبيقي", ownerId = "user-1"))
        crashes.value = listOf(
            CrashReport(
                id = "crash-1",
                projectId = "project-1",
                exceptionType = "NullPointerException",
                message = "Attempt to invoke method on a null object reference",
                stackTrace = "java.lang.NullPointerException\n\tat com.example.MainActivity.onCreate(MainActivity.kt:42)"
            )
        )
    }

    // FakeCrashRepository.getCrashDetails always emits null, so wrap it to
    // serve the seeded crash; everything else delegates unchanged.
    private fun seededCrashRepository(): CrashRepository {
        val delegate = crashRepository()
        return object : CrashRepository by delegate {
            override fun getCrashDetails(crashId: String): Flow<CrashReport?> =
                flowOf(delegate.crashes.value.find { it.id == crashId })
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `capture login`() = capture("login") {
        LoginScreen(viewModel = MainViewModel(FakeAuthRepository()), onAuthSuccess = {})
    }

    @Test
    fun `capture try crash`() = capture("try-crash") {
        TryCrashScreen(
            isSignedIn = false,
            onBack = {},
            onCreateAccount = {},
            onOpenDashboard = {},
            initialText = com.example.util.PastedCrashAnalyzer.SAMPLE_CRASH
        )
    }

    @Test
    fun `capture crash detail`() = capture("crash-detail") {
        CrashDetailScreen(
            crashId = "crash-1",
            navController = rememberNavController(),
            viewModel = CrashDetailViewModel(seededCrashRepository(), fakeSymbolicationRepository())
        )
    }

    @Test
    fun `capture crashes`() = capture("crashes") {
        val crashes = listOf(
            CrashReport(
                id = "crash-1",
                projectId = "project-1",
                applicationId = "app-1",
                exceptionType = "NullPointerException",
                message = "توقف التطبيق عند فتح صفحة الطلبات",
                deviceModel = "Infinix HOT 50",
                osVersion = "أندرويد 14",
                appVersion = "1.4.0",
                timestamp = 1_765_440_000_000L,
                severity = Severity.CRITICAL,
                source = IntegrationType.FIREBASE_CRASHLYTICS
            ),
            CrashReport(
                id = "crash-2",
                projectId = "project-1",
                applicationId = "app-1",
                exceptionType = "IllegalStateException",
                message = "توقف التطبيق أثناء حفظ صورة المنتج",
                deviceModel = "Galaxy A15",
                osVersion = "أندرويد 13",
                appVersion = "1.4.0",
                timestamp = 1_765_353_600_000L,
                severity = Severity.HIGH,
                source = IntegrationType.ON_DEVICE_WATCHER
            ),
            CrashReport(
                id = "crash-3",
                projectId = "project-1",
                applicationId = "app-1",
                exceptionType = "OutOfMemoryError",
                message = "نفدت ذاكرة الهاتف عند عرض صور كثيرة",
                deviceModel = "Redmi 12",
                osVersion = "أندرويد 13",
                appVersion = "1.3.2",
                timestamp = 1_765_267_200_000L,
                isResolved = true,
                severity = Severity.MEDIUM,
                source = IntegrationType.SENTRY
            )
        )
        CrashesContent(
            uiState = CrashesUiState(
                crashes = crashes,
                filteredCrashes = crashes,
                visibleCrashes = crashes,
                simulatedQaReports = listOf(
                    crashes.first().copy(
                        id = "qa-1",
                        message = "عطل تجريبي لفحص التطبيق",
                        isSimulatedQaReport = true,
                        source = IntegrationType.INTERNAL_QA
                    )
                ),
                isLoading = false
            ),
            onBack = {},
            onOpenWatcher = {},
            onRefresh = {},
            onSearchQueryChange = {},
            onClearSpecificFilter = {},
            onClearFilters = {},
            onLoadMore = {},
            onApplyFilters = { _, _, _, _ -> },
            onOpenSetupGuide = {},
            onCrashClick = {},
            onAnalyzeClick = {}
        )
    }

    @Test
    fun `capture fix assistant`() = capture("fix-assistant") {
        FixAssistantScreen(
            crashId = "crash-1",
            navController = rememberNavController(),
            viewModel = FixAssistantViewModel(seededCrashRepository()),
            userId = "user-1"
        )
    }

    @Test
    fun `capture fix history`() = capture("fix-history") {
        FixHistoryScreen(
            projectId = "project-1",
            navController = rememberNavController(),
            viewModel = FixHistoryViewModel(crashRepository())
        )
    }

    @Test
    fun `capture issues`() = capture("issues") {
        IssuesScreen(
            navController = rememberNavController(),
            viewModel = IssuesViewModel(crashRepository())
        )
    }

    @Test
    fun `capture analytics`() = capture("analytics") {
        AnalyticsScreen(
            navController = rememberNavController(),
            viewModel = AnalyticsViewModel(crashRepository())
        )
    }

    @Test
    fun `capture live testing`() = capture("live-testing") {
        LiveTestingScreen(
            navController = rememberNavController(),
            viewModel = LiveTestingViewModel(fakeLiveTestingRepository(), crashRepository())
        )
    }

    @Test
    fun `capture live session`() = capture("live-session") {
        LiveSessionScreen(
            sessionId = "session-1",
            navController = rememberNavController(),
            viewModel = LiveTestingViewModel(fakeLiveTestingRepository(), crashRepository())
        )
    }

    @Test
    fun `capture github connect`() = capture("github-connect") {
        GitHubConnectScreen(
            projectId = "project-1",
            navController = rememberNavController(),
            viewModel = GitHubViewModel(fakeGitHubRepository(), "user-1")
        )
    }

    @Test
    fun `capture debug symbols`() = capture("debug-symbols") {
        DebugSymbolsScreen(
            projectId = "project-1",
            navController = rememberNavController(),
            viewModel = DebugSymbolsViewModel(
                fakeSymbolicationRepository(), crashRepository(), "project-1"
            )
        )
    }

    @Test
    fun `capture vibe studio`() {
        val db = inMemoryDb()
        try {
            capture("vibe-studio") {
                VibeStudioScreen(
                    navController = rememberNavController(),
                    viewModel = VibeStudioViewModel(
                        VibeStudioRepositoryImpl(db.vibeStudioDao(), fakeAiModelRepository(), crashRepository(), crashDao = db.crashDao()),
                        fakeTeamRepository(),
                        FakeAuthRepository(user)
                    )
                )
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `capture dev debug center`() {
        val db = inMemoryDb()
        try {
            capture("dev-debug-center") {
                DevDebugCenterScreen(
                    navController = rememberNavController(),
                    viewModel = DevDebugCenterViewModel(
                        VibeStudioRepositoryImpl(db.vibeStudioDao(), fakeAiModelRepository(), crashRepository(), crashDao = db.crashDao()),
                        FakeAuthRepository(user)
                    )
                )
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `capture settings`() = capture("settings") {
        SettingsScreen(
            viewModel = MainViewModel(FakeAuthRepository(user)),
            onSignOut = {},
            navController = rememberNavController()
        )
    }

    @Test
    fun `capture my apps diagnosis`() = capture("my-apps-diagnosis") {
        MyAppsDiagnosisScreen(
            navController = rememberNavController(),
            viewModel = MyAppsDiagnosisViewModel(
                ApplicationProvider.getApplicationContext<Context>(),
                crashRepository(),
                fakeAiModelRepository(),
                FakeAuthRepository(user)
            )
        )
    }

    @Test
    fun `capture integrations`() = capture("integrations") {
        IntegrationsContent(
            uiState = IntegrationsUiState(
                integrations = listOf(
                    Integration(
                        id = "integration-1",
                        projectId = "project-1",
                        name = "أعطال النسخة المنشورة",
                        type = IntegrationType.SENTRY,
                        status = IntegrationStatus.CONNECTED
                    ),
                    Integration(
                        id = "integration-2",
                        projectId = "project-1",
                        name = "رابط إشعارات الخادم",
                        type = IntegrationType.WEBHOOK,
                        status = IntegrationStatus.CONNECTED,
                        webhookSecret = "مفتاح-تجريبي"
                    ),
                    Integration(
                        id = "integration-3",
                        projectId = "project-1",
                        name = "أعطال نسخة التجربة",
                        type = IntegrationType.BUGSNAG,
                        status = IntegrationStatus.ERROR
                    )
                ),
                userRole = Role.OWNER
            ),
            onBack = {},
            onOpenGitHub = {},
            onOpenDebugSymbols = {},
            onOpenSetupGuide = {},
            onSync = {},
            onAddIntegration = { _, _, _ -> },
            onDeleteIntegration = {},
            onTestWebhook = { _, _, _ -> },
            onResultShown = {}
        )
    }

    private fun inMemoryDb(): AppDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(context)
        }
        return Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun fakeSymbolicationRepository() = object : SymbolicationRepository {
        override fun getDebugSymbols(projectId: String): Flow<List<DebugSymbolFile>> =
            flowOf(emptyList())
        override suspend fun uploadDebugSymbol(file: DebugSymbolFile): Result<Unit> =
            Result.success(Unit)
        override suspend fun deleteDebugSymbol(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun symbolicate(crashReport: CrashReport): Result<SymbolicationReport> =
            Result.failure(UnsupportedOperationException())
    }

    private fun fakeLiveTestingRepository() = object : LiveTestingRepository {
        override fun getTestSessions(projectId: String): Flow<List<TestSession>> =
            flowOf(emptyList())
        override fun getTestSessionById(sessionId: String): Flow<TestSession?> = flowOf(null)
        override suspend fun startTestSession(session: TestSession): Result<Unit> =
            Result.success(Unit)
        override suspend fun endTestSession(sessionId: String, status: TestSessionStatus) =
            Result.success(Unit)
        override fun getTestEvents(sessionId: String): Flow<List<TestEvent>> = flowOf(emptyList())
        override suspend fun addTestEvent(event: TestEvent): Result<Unit> = Result.success(Unit)
        override suspend fun updateApplicationSdkStatus(
            applicationId: String, status: SdkSetupStatus
        ) {}
        override suspend fun updateApplicationAgentStatus(
            applicationId: String, status: AgentConnectionStatus
        ) {}
        override suspend fun connectToAgent(applicationId: String): Result<Boolean> =
            Result.success(false)
        override suspend fun sendCommandToAgent(sessionId: String, command: String) =
            Result.success(Unit)
    }

    private fun fakeGitHubRepository() = object : GitHubRepository {
        override suspend fun connectGitHub(userId: String, code: String): Result<Unit> =
            Result.failure(UnsupportedOperationException())
        override suspend fun connectGitHubWithToken(userId: String, token: String) =
            Result.success(Unit)
        override suspend fun disconnectGitHub(userId: String): Result<Unit> = Result.success(Unit)
        override suspend fun getGitHubConnection(userId: String): Result<GitHubConnection?> =
            Result.success(null)
        override suspend fun fetchRepositories(userId: String): Result<List<GitHubRepo>> =
            Result.success(emptyList())
        override suspend fun fetchBranches(
            userId: String, owner: String, repo: String
        ): Result<List<GitHubBranch>> = Result.success(emptyList())
        override suspend fun linkRepositoryToApp(mapping: RepositoryMapping): Result<Unit> =
            Result.success(Unit)
        override fun getMappingsForProject(projectId: String): Flow<List<RepositoryMapping>> =
            flowOf(emptyList())
        override suspend fun getMappingForApp(applicationId: String): RepositoryMapping? = null
        override suspend fun fetchFileContent(
            userId: String, owner: String, repo: String, path: String, ref: String?
        ): Result<String> = Result.success("")
        override suspend fun searchCode(
            userId: String, owner: String, repo: String, query: String, ref: String?
        ): Result<List<String>> = Result.success(emptyList())
        override suspend fun createBranch(
            userId: String, owner: String, repo: String, branchName: String, fromRef: String
        ): Result<String> = Result.success("sha")
        override suspend fun commitChanges(
            userId: String, owner: String, repo: String, branchName: String,
            path: String, content: String, message: String
        ): Result<Unit> = Result.success(Unit)
        override suspend fun createPullRequest(
            userId: String, owner: String, repo: String, title: String,
            head: String, base: String, body: String
        ): Result<String> = Result.success("")
    }

    private fun fakeAiModelRepository() = object : AIModelRepository {
        override fun getProviders(userId: String) = flowOf(emptyList<AIProvider>())
        override suspend fun getProviderById(userId: String, id: String): AIProvider? = null
        override suspend fun addProvider(provider: AIProvider) {}
        override suspend fun deleteProvider(userId: String, id: String) {}
        override suspend fun updateProviderStatus(
            userId: String, id: String, status: AIProviderStatus, syncTime: Long
        ) {}
        override fun getModelsByProvider(userId: String, providerId: String) =
            flowOf(emptyList<AIModel>())
        override fun getAllAvailableModels(userId: String, freeOnly: Boolean) =
            flowOf(emptyList<AIModel>())
        override suspend fun getModelById(userId: String, id: String): AIModel? = null
        override suspend fun syncModels(userId: String, providerId: String) = Result.success(Unit)
        override suspend fun testConnection(userId: String, providerId: String) =
            Result.success(Unit)
        override fun getRecentUsageLogs(userId: String) = flowOf(emptyList<AIUsageLog>())
        override fun getTotalCost(userId: String, since: Long) = flowOf(0.0)
        override suspend fun logUsage(log: AIUsageLog) {}
        override fun getUserSettings(userId: String) = flowOf(null)
        override suspend fun updateUserSettings(settings: AIUserSettings) {}
        override suspend fun setDefaultModel(userId: String, modelId: String) {}
        override suspend fun getDefaultModel(userId: String): AIModel? = null
        override suspend fun generateResponse(
            userId: String,
            modelId: String,
            prompt: String,
            systemInstruction: String?,
            taskId: String?,
            taskType: AITaskType
        ): Result<String> = Result.failure(UnsupportedOperationException())
    }

    private fun fakeTeamRepository() = object : AIModelTeamRepository {
        override fun getTeams(userId: String) = flowOf(emptyList<ModelTeam>())
        override suspend fun getTeamById(teamId: String): ModelTeam? = null
        override suspend fun createTeam(team: ModelTeam) = Result.success(team.id)
        override suspend fun updateTeam(team: ModelTeam) = Result.success(Unit)
        override suspend fun deleteTeam(teamId: String) = Result.success(Unit)
        override fun getTeamExecutions(teamId: String) = flowOf(emptyList<TeamExecution>())
        override suspend fun getExecutionById(executionId: String): TeamExecution? = null
        override suspend fun logExecution(execution: TeamExecution) = Result.success(Unit)
        override suspend fun addTeamMember(teamId: String, member: TeamMember) =
            Result.success(Unit)
        override suspend fun removeTeamMember(teamId: String, memberId: String) =
            Result.success(Unit)
        override suspend fun updateMemberStatus(
            teamId: String, memberId: String, status: MemberStatus,
            currentTask: String?, lastResult: String?
        ) = Result.success(Unit)
        override fun getTeamUsageRecords(teamId: String) = flowOf(emptyList<TeamUsageRecord>())
        override fun getAllTeamUsageRecords(userId: String) = flowOf(emptyList<TeamUsageRecord>())
        override suspend fun logTeamUsage(record: TeamUsageRecord) = Result.success(Unit)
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
