package com.example.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.flow.StateFlow
import com.example.di.DependencyProvider
import com.example.presentation.ui.screens.*
import com.example.presentation.viewmodel.*

@Composable
fun AppNavigation(
    passwordRecoveryLink: StateFlow<String?>,
    onPasswordRecoveryLinkConsumed: () -> Unit,
    alertCrashId: StateFlow<String?> = kotlinx.coroutines.flow.MutableStateFlow(null),
    alertOpenDashboard: StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false),
    onAlertTargetConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val mainViewModel: MainViewModel = viewModel {
        MainViewModel(
            authRepository = DependencyProvider.provideAuthRepository(context),
            networkDiagnosticProvider = { DependencyProvider.inspectAuthNetwork(context) }
        )
    }
    
    val navController = rememberNavController()
    val currentUser by mainViewModel.currentUser.collectAsStateWithLifecycle()
    val recoveryLink by passwordRecoveryLink.collectAsStateWithLifecycle()
    val pendingAlertCrashId by alertCrashId.collectAsStateWithLifecycle()
    val pendingAlertDashboard by alertOpenDashboard.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()

    LaunchedEffect(recoveryLink) {
        val link = recoveryLink ?: return@LaunchedEffect
        mainViewModel.acceptPasswordRecoveryLink(link)
        navController.navigate(Screen.Login) {
            popUpTo(0) { inclusive = true }
            launchSingleTop = true
        }
        onPasswordRecoveryLinkConsumed()
    }

    // ضغط تنبيه: تقرير العطل مباشرة فوق الرئيسية حتى يعود الرجوع إليها،
    // والملخص الصباحي يفتح الرئيسية. ننتظر تسجيل الدخول إن لزم.
    LaunchedEffect(currentUser, pendingAlertCrashId, pendingAlertDashboard) {
        if (currentUser == null) return@LaunchedEffect
        val crashId = pendingAlertCrashId
        when {
            !crashId.isNullOrBlank() -> {
                navController.navigate(Screen.Dashboard) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
                navController.navigate(Screen.CrashDetail(crashId))
                onAlertTargetConsumed()
            }
            pendingAlertDashboard -> {
                navController.navigate(Screen.Dashboard) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
                onAlertTargetConsumed()
            }
        }
    }

    LaunchedEffect(currentUser, backStackEntry) {
        val entry = backStackEntry ?: return@LaunchedEffect
        // «جرّب فوراً» مفتوحة بلا حساب: قيمة فورية قبل إنشاء الحساب.
        if (currentUser == null &&
            !entry.destination.hasRoute<Screen.Login>() &&
            !entry.destination.hasRoute<Screen.TryCrash>()
        ) {
            navController.navigate(Screen.Login) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    val startDestination = if (currentUser == null) Screen.Login else Screen.Dashboard

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable<Screen.Login> {
            LoginScreen(
                viewModel = mainViewModel,
                onTryCrash = { navController.navigate(Screen.TryCrash) },
                onAuthSuccess = {
                    navController.navigate(Screen.Dashboard) {
                        popUpTo(Screen.Login) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
        
        composable<Screen.TryCrash> {
            TryCrashScreen(
                isSignedIn = currentUser != null,
                onBack = { navController.popBackStack() },
                onCreateAccount = {
                    navController.navigate(Screen.Login) { launchSingleTop = true }
                },
                onOpenDashboard = {
                    navController.navigate(Screen.Dashboard) { launchSingleTop = true }
                }
            )
        }

        composable<Screen.Dashboard> {
            val dashboardViewModel: DashboardViewModel = viewModel {
                DashboardViewModel(
                    DependencyProvider.provideCrashRepository(context),
                    DependencyProvider.provideAuthRepository(context),
                    com.example.util.isFirebaseConfigured(context)
                )
            }
            DashboardScreen(
                navController = navController,
                onSignOut = {
                    // Let the auth-state observer navigate only after the provider session is cleared.
                    mainViewModel.signOut()
                },
                viewModel = dashboardViewModel
            )
        }
        
        composable<Screen.Projects> {
            val projectsViewModel: ProjectsViewModel = viewModel {
                ProjectsViewModel(
                    DependencyProvider.provideCrashRepository(context),
                    DependencyProvider.provideAuthRepository(context),
                    com.example.util.isFirebaseConfigured(context)
                )
            }
            ProjectsScreen(navController = navController, viewModel = projectsViewModel)
        }

        composable<Screen.Applications> { backStackEntry ->
            val route: Screen.Applications = backStackEntry.toRoute()
            val projectsViewModel: ProjectsViewModel = viewModel {
                ProjectsViewModel(
                    DependencyProvider.provideCrashRepository(context),
                    DependencyProvider.provideAuthRepository(context),
                    com.example.util.isFirebaseConfigured(context)
                )
            }
            androidx.compose.runtime.LaunchedEffect(route.projectId) {
                if (route.projectId.isNotBlank()) {
                    projectsViewModel.selectProject(route.projectId)
                }
            }
            ProjectsScreen(
                navController = navController,
                viewModel = projectsViewModel,
                initialTab = 1
            )
        }
        
        composable<Screen.CrashDetail> { backStackEntry ->
            val route: Screen.CrashDetail = backStackEntry.toRoute()
            val crashDetailViewModel: CrashDetailViewModel = viewModel {
                CrashDetailViewModel(
                    DependencyProvider.provideCrashRepository(context),
                    DependencyProvider.provideSymbolicationRepository(context),
                    DependencyProvider.provideTeamOrchestrator(context),
                    DependencyProvider.provideAuthRepository(context)
                )
            }
            CrashDetailScreen(crashId = route.crashId, navController = navController, viewModel = crashDetailViewModel)
        }

        composable<Screen.FixAssistant> { backStackEntry ->
            val route: Screen.FixAssistant = backStackEntry.toRoute()
            val fixAssistantViewModel: FixAssistantViewModel = viewModel {
                DependencyProvider.provideFixAssistantViewModel(context)
            }
            val currentUserId = mainViewModel.currentUser.collectAsStateWithLifecycle().value?.id
            FixAssistantScreen(
                crashId = route.crashId,
                navController = navController,
                viewModel = fixAssistantViewModel,
                userId = currentUserId
            )
        }

        composable<Screen.FixHistory> { backStackEntry ->
            val route: Screen.FixHistory = backStackEntry.toRoute()
            val fixHistoryViewModel: FixHistoryViewModel = viewModel {
                DependencyProvider.provideFixHistoryViewModel(context)
            }
            FixHistoryScreen(projectId = route.projectId, navController = navController, viewModel = fixHistoryViewModel)
        }

        composable<Screen.Crashes> { backStackEntry ->
            val route: Screen.Crashes = backStackEntry.toRoute()
            CrashesScreen(
                projectId = route.projectId,
                applicationId = route.applicationId,
                exceptionType = route.exceptionType,
                appVersion = route.appVersion,
                severity = route.severity,
                osName = route.osName,
                filterTitle = route.filterTitle,
                navController = navController
            )
        }

        composable<Screen.Integrations> { backStackEntry ->
            val route: Screen.Integrations = backStackEntry.toRoute()
            IntegrationsScreen(projectId = route.projectId, navController = navController)
        }

        composable<Screen.Issues> { backStackEntry ->
            val route: Screen.Issues = backStackEntry.toRoute()
            val issuesViewModel: IssuesViewModel = viewModel {
                IssuesViewModel(
                    repository = DependencyProvider.provideCrashRepository(context),
                    initialProjectId = route.projectId
                )
            }
            IssuesScreen(navController = navController, viewModel = issuesViewModel)
        }

        composable<Screen.Analytics> { backStackEntry ->
            val route: Screen.Analytics = backStackEntry.toRoute()
            val analyticsViewModel: AnalyticsViewModel = viewModel {
                AnalyticsViewModel(DependencyProvider.provideCrashRepository(context))
            }
            AnalyticsScreen(
                navController = navController,
                viewModel = analyticsViewModel,
                initialProjectId = route.projectId
            )
        }

        composable<Screen.Settings> {
            SettingsScreen(
                viewModel = mainViewModel,
                onSignOut = {
                    // Let the auth-state observer navigate only after the provider session is cleared.
                    mainViewModel.signOut()
                },
                navController = navController
            )
        }

        composable<Screen.LiveTesting> {
            val liveTestingViewModel: LiveTestingViewModel = viewModel {
                LiveTestingViewModel(
                    DependencyProvider.provideLiveTestingRepository(context),
                    DependencyProvider.provideCrashRepository(context)
                )
            }
            LiveTestingScreen(navController = navController, viewModel = liveTestingViewModel)
        }

        composable<Screen.LiveSession> { backStackEntry ->
            val route: Screen.LiveSession = backStackEntry.toRoute()
            val liveTestingViewModel: LiveTestingViewModel = viewModel {
                LiveTestingViewModel(
                    DependencyProvider.provideLiveTestingRepository(context),
                    DependencyProvider.provideCrashRepository(context)
                )
            }
            LiveSessionScreen(sessionId = route.sessionId, navController = navController, viewModel = liveTestingViewModel)
        }

        composable<Screen.SetupGuide> { backStackEntry ->
            val route: Screen.SetupGuide = backStackEntry.toRoute()
            val setupViewModel: SetupGuideViewModel = viewModel {
                SetupGuideViewModel(
                    repository = DependencyProvider.provideSdkIntegrationRepository(context),
                    progressStore = DependencyProvider.provideSetupGuideProgressStore(context),
                    projectId = route.projectId,
                    applicationId = route.applicationId
                )
            }
            SetupGuideScreen(
                projectId = route.projectId,
                applicationId = route.applicationId,
                navController = navController,
                viewModel = setupViewModel
            )
        }

        composable<Screen.GitHubConnect> { backStackEntry ->
            val route: Screen.GitHubConnect = backStackEntry.toRoute()
            val githubViewModel: GitHubViewModel = viewModel {
                GitHubViewModel(
                    DependencyProvider.provideGitHubRepository(context),
                    mainViewModel.currentUser.value?.id ?: ""
                )
            }
            GitHubConnectScreen(projectId = route.projectId, navController = navController, viewModel = githubViewModel)
        }

        composable<Screen.DebugSymbols> { backStackEntry ->
            val route: Screen.DebugSymbols = backStackEntry.toRoute()
            val debugSymbolsViewModel: DebugSymbolsViewModel = viewModel {
                DebugSymbolsViewModel(
                    DependencyProvider.provideSymbolicationRepository(context),
                    DependencyProvider.provideCrashRepository(context),
                    route.projectId
                )
            }
            DebugSymbolsScreen(projectId = route.projectId, navController = navController, viewModel = debugSymbolsViewModel)
        }

        composable<Screen.AIModels> {
            AIModelsScreen(navController = navController)
        }

        composable<Screen.VibeStudio> { backStackEntry ->
            val route: Screen.VibeStudio = backStackEntry.toRoute()
            val vibeViewModel: VibeStudioViewModel = viewModel {
                DependencyProvider.provideVibeStudioViewModel(context)
            }
            VibeStudioScreen(
                initialWorkspaceId = route.initialWorkspaceId,
                navController = navController,
                viewModel = vibeViewModel
            )
        }

        composable<Screen.AppBuilder> {
            val builderViewModel: VibeStudioViewModel = viewModel {
                DependencyProvider.provideVibeStudioViewModel(context)
            }
            com.example.presentation.ui.screens.vibe.AppBuilderWizardScreen(
                navController = navController,
                viewModel = builderViewModel
            )
        }

        composable<Screen.DevDebugCenter> { backStackEntry ->
            val route: Screen.DevDebugCenter = backStackEntry.toRoute()
            val devDebugViewModel: DevDebugCenterViewModel = viewModel {
                DependencyProvider.provideDevDebugCenterViewModel(context)
            }
            DevDebugCenterScreen(
                workspaceId = route.workspaceId,
                navController = navController,
                viewModel = devDebugViewModel
            )
        }

        composable<Screen.ModelTeams> {
            ModelTeamsScreen(navController = navController)
        }

        composable<Screen.CreateTeam> {
            ModelTeamsScreen(navController = navController, initialCreateMode = true)
        }

        composable<Screen.TeamDetail> { backStackEntry ->
            val route: Screen.TeamDetail = backStackEntry.toRoute()
            TeamDetailScreen(navController = navController, teamId = route.teamId)
        }

        composable<Screen.TeamUsage> { backStackEntry ->
            val route: Screen.TeamUsage = backStackEntry.toRoute()
            TeamUsageDashboardScreen(navController = navController, teamId = route.teamId)
        }

        composable<Screen.TeamChat> { backStackEntry ->
            val route: Screen.TeamChat = backStackEntry.toRoute()
            TeamChatScreen(
                navController = navController,
                teamId = route.teamId,
                projectId = route.projectId
            )
        }

        composable<Screen.TeamValidation> {
            com.example.presentation.ui.screens.TeamValidationCenterScreen(navController = navController)
        }

        composable<Screen.ProductQualityCenter> {
            val qualityViewModel: com.example.presentation.viewmodel.ProductQualityCenterViewModel = viewModel {
                DependencyProvider.provideProductQualityCenterViewModel()
            }
            com.example.presentation.ui.screens.quality.ProductQualityCenterScreen(
                navController = navController,
                viewModel = qualityViewModel
            )
        }

        composable<Screen.CrashWatcher> {
            val crashWatcherViewModel: CrashWatcherViewModel = viewModel()
            CrashWatcherScreen(
                navController = navController,
                viewModel = crashWatcherViewModel
            )
        }

        composable<Screen.MyAppsDiagnosis> {
            val diagnosisViewModel: MyAppsDiagnosisViewModel = viewModel {
                DependencyProvider.provideMyAppsDiagnosisViewModel(context)
            }
            MyAppsDiagnosisScreen(
                navController = navController,
                viewModel = diagnosisViewModel
            )
        }
    }
}

