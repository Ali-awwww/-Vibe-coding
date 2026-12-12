package com.example.presentation.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.R
import com.example.presentation.navigation.Screen
import com.example.presentation.ui.components.MainBottomBar
import com.example.presentation.ui.components.MainSection
import com.example.presentation.ui.components.UpdateCheckHost
import com.example.presentation.ui.components.navigateToMainSection
import com.example.presentation.ui.screens.dashboard.*
import com.example.presentation.viewmodel.DashboardUiState
import com.example.presentation.viewmodel.DashboardViewModel
import com.example.ui.theme.VibeDesignTokens

@Composable
fun DashboardScreen(
    navController: NavController,
    onSignOut: () -> Unit,
    viewModel: DashboardViewModel,
    onSignIn: () -> Unit = { navController.navigate(Screen.Login) }
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    DashboardScreenContent(
        uiState = uiState,
        onNavigate = { route -> navController.navigate(route) },
        onSelectProject = viewModel::selectProject,
        onRefresh = viewModel::refresh,
        onMarkNotificationRead = { notificationId, onSuccess ->
            viewModel.markNotificationAsRead(notificationId, onSuccess)
        },
        onMarkAllNotificationsRead = viewModel::markAllNotificationsAsRead,
        onClearNotifications = viewModel::clearAllNotifications,
        onDismissNotificationActionError = viewModel::dismissNotificationActionError,
        onSignOut = onSignOut,
        onSignIn = onSignIn,
        onNavigateToSection = { section ->
            navController.navigateToMainSection(section, uiState.selectedProjectId)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardScreenContent(
    uiState: DashboardUiState,
    onNavigate: (Screen) -> Unit,
    onSelectProject: (String?) -> Unit,
    onRefresh: () -> Unit,
    onMarkNotificationRead: (String, () -> Unit) -> Unit,
    onMarkAllNotificationsRead: () -> Unit,
    onClearNotifications: () -> Unit,
    onSignOut: () -> Unit,
    onSignIn: () -> Unit = {},
    onDismissNotificationActionError: () -> Unit = {},
    onNavigateToSection: (MainSection) -> Unit = { section ->
        when (section) {
            MainSection.HOME -> Unit
            MainSection.MY_APPS -> onNavigate(Screen.Projects)
            MainSection.CRASHES -> onNavigate(Screen.Crashes(projectId = uiState.selectedProjectId))
            MainSection.ISSUES -> onNavigate(Screen.Issues(uiState.selectedProjectId))
            MainSection.SETTINGS -> onNavigate(Screen.Settings)
        }
    }
) {
    var showNotificationsSheet by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }

    val isProjectScopeUnavailable = uiState.error == DashboardViewModel.ERROR_PROJECT_UNAVAILABLE
    val dashboardErrorMessage = when (uiState.error) {
        DashboardViewModel.ERROR_SESSION_EXPIRED -> stringResource(R.string.dashboard_error_session_expired)
        DashboardViewModel.ERROR_CONNECTION -> stringResource(R.string.dashboard_error_connection)
        DashboardViewModel.ERROR_PROJECT_UNAVAILABLE -> stringResource(R.string.dashboard_error_project_unavailable)
        else -> stringResource(R.string.dashboard_error_load)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CosmicDashboardBackdrop(modifier = Modifier.fillMaxSize())

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = VibeDesignTokens.Color.SpacePanel,
                        titleContentColor = VibeDesignTokens.Color.TextPrimary,
                        actionIconContentColor = VibeDesignTokens.Color.Cyan
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeveloperMode,
                                contentDescription = null,
                                tint = VibeDesignTokens.Color.Cyan
                            )
                            Text(
                                text = stringResource(R.string.dashboard_home_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (uiState.isAuthenticated) {
                            IconButton(
                                onClick = onRefresh,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dashboard_refresh_button")
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.dashboard_refresh_content_description)
                                )
                            }
                            IconButton(
                                onClick = { showNotificationsSheet = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dashboard_notifications_button")
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (uiState.unreadNotificationCount > 0) {
                                            Badge {
                                                Text(uiState.unreadNotificationCount.toString())
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Notifications,
                                        contentDescription = stringResource(R.string.dashboard_notifications_content_description)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showSignOutDialog = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dashboard_sign_out_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = stringResource(R.string.dashboard_sign_out_content_description)
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                MainBottomBar(
                    current = MainSection.HOME,
                    onSelect = onNavigateToSection
                )
            }
        ) { innerPadding ->
            if (uiState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .testTag("dashboard_loading"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = VibeDesignTokens.Color.Cyan)
                        Text(stringResource(R.string.loading_slow_hint), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxSize()
                            .testTag("dashboard_lazy_column"),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                item {
                    UpdateCheckHost()
                }
                        if (!uiState.isAuthenticated) {
                            item {
                                DashboardAuthRequiredCard(onSignIn = onSignIn)
                            }
                            return@LazyColumn
                        }

                        if (!uiState.error.isNullOrBlank()) {
                            item {
                              Column {
                                DashboardErrorBanner(
                                    errorMessage = dashboardErrorMessage,
                                    onRetry = if (isProjectScopeUnavailable) {
                                        { onSelectProject(null) }
                                    } else {
                                        onRefresh
                                    },
                                    actionLabel = stringResource(
                                        if (isProjectScopeUnavailable) R.string.dashboard_show_all_projects
                                        else R.string.dashboard_retry
                                    )
                                )
                                if (uiState.projects.isNotEmpty()) {
                                    Text(
                                        stringResource(R.string.stale_data_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VibeDesignTokens.Color.Warning,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                              }
                            }
                        }

                        item {
                            DeveloperSessionHeader(
                                user = uiState.currentUser,
                                isCloudConfigured = uiState.isCloudConfigured
                            )
                        }

                        if (uiState.projects.isEmpty() && uiState.error.isNullOrBlank()) {
                            item {
                                DashboardPanel(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dashboard_onboarding_card")
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = stringResource(R.string.onboarding_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = VibeDesignTokens.Color.TextPrimary
                                        )
                                        Text(
                                            text = stringResource(R.string.onboarding_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = VibeDesignTokens.Color.TextMuted
                                        )
                                        Text(
                                            text = stringResource(R.string.onboarding_step1),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = VibeDesignTokens.Color.TextPrimary
                                        )
                                        Text(
                                            text = stringResource(R.string.onboarding_step2),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = VibeDesignTokens.Color.TextPrimary
                                        )
                                        Text(
                                            text = stringResource(R.string.onboarding_step3),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = VibeDesignTokens.Color.TextPrimary
                                        )
                                        Button(
                                            onClick = { onNavigate(Screen.Projects) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("dashboard_onboarding_button"),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = VibeDesignTokens.Color.Cyan,
                                                contentColor = VibeDesignTokens.Color.OnCyan
                                            )
                                        ) {
                                            Text(
                                                text = stringResource(R.string.onboarding_button),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onNavigate(Screen.TryCrash) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("dashboard_try_crash_button")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.try_crash_entry_button),
                                                color = VibeDesignTokens.Color.TextPrimary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.projects.isNotEmpty()) {
                            item {
                                DashboardSectionHeader(
                                    title = stringResource(R.string.dashboard_choose_project),
                                    badge = stringResource(
                                        if (uiState.selectedProjectId == null) R.string.dashboard_scope_all
                                        else R.string.dashboard_scope_selected
                                    )
                                )
                                Spacer(Modifier.height(8.dp))
                                ProjectContextFilterRow(
                                    projects = uiState.projects,
                                    selectedProjectId = uiState.selectedProjectId,
                                    onSelectProject = onSelectProject
                                )
                            }
                        }

                        if (!isProjectScopeUnavailable) {
                            item {
                                DashboardSectionHeader(
                                    title = stringResource(R.string.dashboard_overview_title),
                                    badge = stringResource(R.string.dashboard_projects_badge, uiState.projectCount)
                                )
                                Spacer(Modifier.height(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        DashboardStatCard(
                                            label = stringResource(R.string.dashboard_stat_projects),
                                            value = uiState.projectCount.toString(),
                                            icon = Icons.Default.Folder,
                                            accent = VibeDesignTokens.Color.Cyan,
                                            tag = "dashboard_kpi_projects",
                                            modifier = Modifier.weight(1f),
                                            onClick = { onNavigate(Screen.Projects) }
                                        )
                                        DashboardStatCard(
                                            label = stringResource(R.string.dashboard_stat_apps),
                                            value = uiState.applicationCount.toString(),
                                            icon = Icons.Default.Apps,
                                            accent = VibeDesignTokens.Color.Violet,
                                            tag = "dashboard_kpi_applications",
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                uiState.selectedProjectId?.let { projectId ->
                                                    onNavigate(Screen.Applications(projectId))
                                                } ?: onNavigate(Screen.Projects)
                                            }
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        DashboardStatCard(
                                            label = stringResource(R.string.dashboard_stat_crashes),
                                            value = uiState.crashCount.toString(),
                                            icon = Icons.Default.BugReport,
                                            accent = VibeDesignTokens.Color.Error,
                                            tag = "dashboard_kpi_crashes",
                                            modifier = Modifier.weight(1f),
                                            onClick = { onNavigate(Screen.Crashes(projectId = uiState.selectedProjectId)) }
                                        )
                                        DashboardStatCard(
                                            label = stringResource(R.string.dashboard_stat_issues),
                                            value = uiState.issueCount.toString(),
                                            icon = Icons.Default.Warning,
                                            accent = VibeDesignTokens.Color.Success,
                                            tag = "dashboard_kpi_issues",
                                            modifier = Modifier.weight(1f),
                                            onClick = { onNavigate(Screen.Issues(uiState.selectedProjectId)) }
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            DashboardSectionHeader(title = stringResource(R.string.dashboard_section_crashes))
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_tool_watcher_title),
                                    subtitle = stringResource(R.string.dashboard_tool_watcher_desc),
                                    icon = Icons.Default.Visibility,
                                    accent = VibeDesignTokens.Color.Cyan,
                                    tag = "dashboard_tool_crash_watcher",
                                    onClick = { onNavigate(Screen.CrashWatcher) }
                                )
                                DashboardToolCard(
                                    title = stringResource(R.string.my_apps_diagnosis_title),
                                    subtitle = stringResource(R.string.my_apps_diagnosis_desc),
                                    icon = Icons.Default.BugReport,
                                    accent = VibeDesignTokens.Color.Cyan,
                                    tag = "dashboard_tool_my_apps_diagnosis",
                                    onClick = { onNavigate(Screen.MyAppsDiagnosis) }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DashboardCompactToolCard(
                                        title = stringResource(R.string.dashboard_tool_analytics_title),
                                        icon = Icons.Default.BarChart,
                                        tag = "dashboard_tool_analytics",
                                        modifier = Modifier.weight(1f),
                                        onClick = { onNavigate(Screen.Analytics(uiState.selectedProjectId)) }
                                    )
                                    DashboardCompactToolCard(
                                        title = stringResource(R.string.dashboard_tool_live_title),
                                        icon = Icons.Default.PlayCircle,
                                        tag = "dashboard_tool_live_testing",
                                        modifier = Modifier.weight(1f),
                                        onClick = { onNavigate(Screen.LiveTesting) }
                                    )
                                }
                            }
                        }

                        item {
                            DashboardSectionHeader(title = stringResource(R.string.dashboard_section_build))
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_tool_builder_title),
                                    subtitle = stringResource(R.string.dashboard_tool_builder_desc),
                                    icon = Icons.Default.RocketLaunch,
                                    accent = VibeDesignTokens.Color.Cyan,
                                    tag = "dashboard_tool_app_builder",
                                    onClick = { onNavigate(Screen.AppBuilder) }
                                )
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_vibe_studio_title),
                                    subtitle = stringResource(R.string.dashboard_vibe_studio_description),
                                    icon = Icons.Default.AutoAwesome,
                                    accent = VibeDesignTokens.Color.Cyan,
                                    tag = "dashboard_tool_vibe_studio",
                                    onClick = { onNavigate(Screen.VibeStudio()) }
                                )
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_release_gate_title),
                                    subtitle = stringResource(R.string.dashboard_release_gate_description),
                                    icon = Icons.Default.FactCheck,
                                    accent = VibeDesignTokens.Color.Success,
                                    tag = "dashboard_tool_quality_gate",
                                    onClick = { onNavigate(Screen.ProductQualityCenter) }
                                )
                            }
                        }

                        item {
                            DashboardSectionHeader(title = stringResource(R.string.dashboard_section_team))
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_ai_models_title),
                                    subtitle = stringResource(R.string.dashboard_ai_models_description),
                                    icon = Icons.Default.Psychology,
                                    accent = VibeDesignTokens.Color.Violet,
                                    tag = "dashboard_tool_ai_models",
                                    onClick = { onNavigate(Screen.AIModels) }
                                )
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_model_teams_title),
                                    subtitle = stringResource(R.string.dashboard_model_teams_description),
                                    icon = Icons.Default.GroupWork,
                                    accent = VibeDesignTokens.Color.Violet,
                                    tag = "dashboard_tool_model_teams",
                                    onClick = { onNavigate(Screen.ModelTeams) }
                                )
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_send_team_task_title),
                                    subtitle = stringResource(R.string.dashboard_send_team_task_description),
                                    icon = Icons.Default.Send,
                                    accent = VibeDesignTokens.Color.Violet,
                                    tag = "dashboard_tool_team_chat",
                                    onClick = { onNavigate(Screen.TeamChat()) }
                                )
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_team_validation_title),
                                    subtitle = stringResource(R.string.dashboard_team_validation_description),
                                    icon = Icons.Default.Verified,
                                    accent = VibeDesignTokens.Color.Violet,
                                    tag = "dashboard_tool_team_validation",
                                    onClick = { onNavigate(Screen.TeamValidation) }
                                )
                            }
                        }

                        item {
                            DashboardSectionHeader(title = stringResource(R.string.dashboard_section_advanced))
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                DashboardToolCard(
                                    title = stringResource(R.string.dashboard_tool_debug_title),
                                    subtitle = stringResource(R.string.dashboard_tool_debug_desc),
                                    icon = Icons.Default.Healing,
                                    accent = VibeDesignTokens.Color.Success,
                                    tag = "dashboard_tool_dev_debug",
                                    onClick = { onNavigate(Screen.DevDebugCenter()) }
                                )
                            }
                        }

                        if (!isProjectScopeUnavailable) {
                            item {
                                DashboardSectionHeader(
                                    title = stringResource(R.string.dashboard_recent_crashes_title),
                                    badge = "${uiState.recentCrashes.size}"
                                )
                            }

                            if (uiState.recentCrashes.isEmpty() && uiState.error.isNullOrBlank()) {
                                item {
                                    DashboardPanel(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("dashboard_empty_crashes_card")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = VibeDesignTokens.Color.Success,
                                                modifier = Modifier.size(40.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.dashboard_no_crashes),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = VibeDesignTokens.Color.TextMuted,
                                                textAlign = TextAlign.Center
                                            )
                                            Button(
                                                onClick = {
                                                    uiState.selectedProjectId?.let { projectId ->
                                                        onNavigate(Screen.Applications(projectId))
                                                    } ?: onNavigate(Screen.Projects)
                                                },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("dashboard_empty_crashes_next_button"),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = VibeDesignTokens.Color.Cyan,
                                                    contentColor = VibeDesignTokens.Color.OnCyan
                                                )
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.dashboard_empty_crashes_next),
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(uiState.recentCrashes, key = { it.id }) { crash ->
                                    DashboardCrashRow(
                                        crash = crash,
                                        onClick = { onNavigate(Screen.CrashDetail(crash.id)) }
                                    )
                                }
                            }

                            item {
                                DashboardSectionHeader(
                                    title = stringResource(R.string.dashboard_recent_issues),
                                    badge = "${uiState.recentIssues.size}"
                                )
                            }

                            if (uiState.recentIssues.isEmpty() && uiState.error.isNullOrBlank()) {
                                item {
                                    DashboardPanel(
                                        modifier = Modifier.fillMaxWidth().testTag("dashboard_empty_issues_card")
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.dashboard_empty_issues),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = VibeDesignTokens.Color.TextMuted,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Button(
                                                onClick = {
                                                    onNavigate(
                                                        Screen.Crashes(projectId = uiState.selectedProjectId)
                                                    )
                                                },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("dashboard_empty_issues_next_button"),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = VibeDesignTokens.Color.Cyan,
                                                    contentColor = VibeDesignTokens.Color.OnCyan
                                                )
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.dashboard_empty_issues_next),
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(uiState.recentIssues, key = { "issue-${it.id}" }) { issue ->
                                    DashboardIssueRow(
                                        issue = issue,
                                        onClick = {
                                            // ضغط المشكلة يفتح أعطالها مباشرة بعنوانها.
                                            onNavigate(
                                                Screen.Crashes(
                                                    projectId = issue.projectId,
                                                    applicationId = issue.applicationId.takeIf { it.isNotBlank() },
                                                    exceptionType = issue.title.takeIf { it.isNotBlank() },
                                                    filterTitle = issue.title.takeIf { it.isNotBlank() }
                                                )
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showSignOutDialog) {
                AlertDialog(
                    onDismissRequest = { showSignOutDialog = false },
                    title = { Text(stringResource(R.string.dashboard_sign_out_content_description)) },
                    text = { Text(stringResource(R.string.dashboard_sign_out_confirm_body)) },
                    confirmButton = {
                        Button(
                            onClick = {
                                showSignOutDialog = false
                                onSignOut()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.testTag("dashboard_sign_out_confirm_button")
                        ) {
                            Text(stringResource(R.string.dashboard_sign_out_content_description))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSignOutDialog = false }) {
                            Text(stringResource(R.string.confirm_action_cancel))
                        }
                    }
                )
            }

            if (showNotificationsSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showNotificationsSheet = false },
                    containerColor = VibeDesignTokens.Color.SpacePanelRaised,
                    contentColor = VibeDesignTokens.Color.TextPrimary
                ) {
                    DashboardNotificationsSheetContent(
                        uiState = uiState,
                        onMarkNotificationRead = onMarkNotificationRead,
                        onMarkAllRead = onMarkAllNotificationsRead,
                        onClearAll = onClearNotifications,
                        onDismissNotificationActionError = onDismissNotificationActionError,
                        onOpenCrash = { crashId ->
                            showNotificationsSheet = false
                            onNavigate(Screen.CrashDetail(crashId))
                        }
                    )
                }
            }
        }
    }
}
