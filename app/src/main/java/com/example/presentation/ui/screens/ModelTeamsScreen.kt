package com.example.presentation.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.di.DependencyProvider
import com.example.domain.model.*
import com.example.presentation.navigation.Screen
import com.example.presentation.ui.screens.teams.CosmicTeamsBackdrop
import com.example.presentation.ui.screens.teams.CreateTeamWizard
import com.example.presentation.ui.screens.teams.DeleteTeamConfirmDialog
import com.example.presentation.ui.screens.teams.TeamsAuthRequiredCard
import com.example.presentation.ui.screens.teams.TeamsListSection
import com.example.presentation.viewmodel.ModelTeamsUiState
import com.example.presentation.viewmodel.ModelTeamsViewModel
import com.example.ui.theme.VibeDesignTokens

@Composable
fun ModelTeamsScreen(
    navController: NavController,
    initialCreateMode: Boolean = false,
    viewModel: ModelTeamsViewModel = run {
        val context = LocalContext.current
        viewModel { DependencyProvider.provideModelTeamsViewModel(context) }
    }
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(initialCreateMode, uiState.isAuthenticated) {
        if (initialCreateMode && uiState.isAuthenticated && !uiState.isCreating) {
            viewModel.startCreateTeam()
        }
    }

    ModelTeamsScreenContent(
        uiState = uiState,
        onBack = {
            if (uiState.isCreating && !initialCreateMode) {
                viewModel.cancelCreate()
            } else {
                navController.popBackStack()
            }
        },
        // تنقّل بلا تكديس: إن كانت الوجهة نفسها موجودة في المكدس نرجع إليها بدل إنشاء نسخة جديدة.
        onNavigateToValidation = {
            if (!navController.popBackStack(Screen.TeamValidation, false)) {
                navController.navigate(Screen.TeamValidation)
            }
        },
        onNavigateToModels = {
            if (!navController.popBackStack(Screen.AIModels, false)) {
                navController.navigate(Screen.AIModels)
            }
        },
        onNavigateToChat = {
            if (!navController.popBackStack(Screen.TeamChat(), false)) {
                navController.navigate(Screen.TeamChat())
            }
        },
        onNavigateToLogin = {
            if (!navController.popBackStack(Screen.Login, false)) {
                navController.navigate(Screen.Login)
            }
        },
        onNavigateToTeamDetail = { team ->
            if (!navController.popBackStack(Screen.TeamDetail(team.id), false)) {
                navController.navigate(Screen.TeamDetail(team.id))
            }
        },
        onNavigateToTeamUsage = { team ->
            if (!navController.popBackStack(Screen.TeamUsage(team.id), false)) {
                navController.navigate(Screen.TeamUsage(team.id))
            }
        },
        onOpenCreatedTeamChat = { team ->
            viewModel.dismissCreatedTeam()
            // في وضع الإنشاء المباشر نغلق شاشة الإنشاء أولاً حتى لا يرجع المستخدم إليها بعد فتح الفريق.
            if (initialCreateMode) navController.popBackStack()
            if (!navController.popBackStack(Screen.TeamChat(team.id), false)) {
                navController.navigate(Screen.TeamChat(team.id))
            }
        },
        onOpenCreatedTeamDetail = { team ->
            viewModel.dismissCreatedTeam()
            if (initialCreateMode) navController.popBackStack()
            if (!navController.popBackStack(Screen.TeamDetail(team.id), false)) {
                navController.navigate(Screen.TeamDetail(team.id))
            }
        },
        onDismissCreatedTeam = { viewModel.dismissCreatedTeam() },
        onStartCreateTeam = { viewModel.startCreateTeam() },
        onCancelCreate = {
            if (initialCreateMode) {
                viewModel.cancelCreate()
                navController.popBackStack()
            } else {
                viewModel.cancelCreate()
            }
        },
        onUpdateNewTeamInfo = viewModel::updateNewTeamInfo,
        onUpdateCollaborationStyle = viewModel::updateCollaborationStyle,
        onUpdateTeamSettings = viewModel::updateTeamSettings,
        onUpdateTeamGovernance = viewModel::updateTeamGovernance,
        onAddMember = viewModel::addMemberToNewTeam,
        onRemoveMember = viewModel::removeMemberFromNewTeam,
        onSaveTeam = { viewModel.saveTeam() },
        onUseTemplate = { viewModel.useTemplate(it) },
        onRequestDeleteTeam = { viewModel.requestDeleteTeam(it) },
        onConfirmDeleteTeam = { viewModel.confirmDeleteTeam() },
        onDismissDeleteTeam = { viewModel.dismissDeleteTeam() },
        onRefresh = { viewModel.refresh() },
        onClearError = { viewModel.clearError() },
        onClearStatusMessage = { viewModel.clearStatusMessage() }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelTeamsScreenContent(
    uiState: ModelTeamsUiState,
    onBack: () -> Unit,
    onNavigateToValidation: () -> Unit,
    onNavigateToModels: () -> Unit = {},
    onNavigateToChat: () -> Unit,
    onNavigateToLogin: () -> Unit,
    onNavigateToTeamDetail: (ModelTeam) -> Unit,
    onNavigateToTeamUsage: (ModelTeam) -> Unit,
    onStartCreateTeam: () -> Unit,
    onCancelCreate: () -> Unit,
    onUpdateNewTeamInfo: (String, String, String) -> Unit,
    onUpdateCollaborationStyle: (CollaborationStyle) -> Unit,
    onUpdateTeamSettings: (TeamSettings) -> Unit,
    onUpdateTeamGovernance: (TeamGovernanceSettings) -> Unit,
    onAddMember: (AIModel, TeamRole) -> Unit,
    onRemoveMember: (String) -> Unit,
    onSaveTeam: () -> Unit,
    onUseTemplate: (ModelTeam) -> Unit,
    onRequestDeleteTeam: (ModelTeam) -> Unit,
    onConfirmDeleteTeam: () -> Unit,
    onDismissDeleteTeam: () -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onClearStatusMessage: () -> Unit,
    onOpenCreatedTeamChat: (ModelTeam) -> Unit = {},
    onOpenCreatedTeamDetail: (ModelTeam) -> Unit = {},
    onDismissCreatedTeam: () -> Unit = {}
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            onClearError()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            onClearStatusMessage()
        }
    }

    if (uiState.isCreating) {
        BackHandler(onBack = onCancelCreate)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CosmicTeamsBackdrop(modifier = Modifier.fillMaxSize())

        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = VibeDesignTokens.Color.SpacePanel.copy(alpha = 0.92f),
                        titleContentColor = VibeDesignTokens.Color.TextPrimary,
                        navigationIconContentColor = VibeDesignTokens.Color.TextPrimary,
                        actionIconContentColor = VibeDesignTokens.Color.Cyan
                    ),
                    title = {
                        Text(
                            text = if (uiState.isCreating) "إنشاء فريق جديد" else "فرق الذكاء",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("teams_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                        }
                    },
                    actions = {
                        // أثناء إنشاء فريق لا معنى للمحادثة/الفحص: يبقى التركيز على الإنشاء فقط.
                        if (uiState.isAuthenticated && !uiState.isCreating) {
                            TextButton(
                                onClick = onNavigateToChat,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("teams_chat_action")
                            ) {
                                Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("محادثة الفريق", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = onNavigateToValidation,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("teams_validation_action")
                            ) {
                                Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("فحص الفريق", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (uiState.isAuthenticated && !uiState.isCreating) {
                    FloatingActionButton(
                        onClick = onStartCreateTeam,
                        containerColor = VibeDesignTokens.Color.Cyan,
                        contentColor = VibeDesignTokens.Color.OnCyan,
                        modifier = Modifier.testTag("new_team_fab")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "إنشاء فريق جديد")
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)
                ) {
                    when {
                        !uiState.isAuthenticated -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TeamsAuthRequiredCard(
                                    title = "سجّل الدخول لإدارة فرقك",
                                    subtitle = "سجّل الدخول لعرض فرقك واستخدام القوالب الجاهزة.",
                                    onSignIn = onNavigateToLogin,
                                    modifier = Modifier.testTag("model_teams_auth_card")
                                )
                            }
                        }

                        uiState.isCreating -> {
                            CreateTeamWizard(
                                uiState = uiState,
                                onUpdateInfo = onUpdateNewTeamInfo,
                                onSelectCollaborationStyle = onUpdateCollaborationStyle,
                                onUpdateSettings = onUpdateTeamSettings,
                                onUpdateGovernance = onUpdateTeamGovernance,
                                onAddMember = onAddMember,
                                onRemoveMember = onRemoveMember,
                                onCancel = onCancelCreate,
                                onSave = onSaveTeam,
                                onOpenModels = onNavigateToModels
                            )
                        }

                        else -> {
                            TeamsListSection(
                                uiState = uiState,
                                onTeamClick = onNavigateToTeamDetail,
                                onUsageClick = onNavigateToTeamUsage,
                                onDeleteRequest = onRequestDeleteTeam,
                                onTemplateClick = onUseTemplate,
                                onStartCreate = onStartCreateTeam,
                                onRefresh = onRefresh,
                                onDismissError = onClearError
                            )
                        }
                    }
                }
            }
        }

        uiState.pendingDeleteTeam?.let { team ->
            DeleteTeamConfirmDialog(
                team = team,
                isMutating = uiState.isMutating,
                onConfirm = onConfirmDeleteTeam,
                onDismiss = onDismissDeleteTeam
            )
        }

        // خطوة تالية واضحة بعد إنشاء فريق (يدوياً أو من قالب) بدل رسالة عابرة فقط.
        uiState.createdTeam?.let { team ->
            AlertDialog(
                onDismissRequest = onDismissCreatedTeam,
                containerColor = VibeDesignTokens.Color.SpacePanelRaised,
                title = {
                    Text(
                        text = "تم إنشاء الفريق",
                        color = VibeDesignTokens.Color.TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = "فريق \"${team.name}\" جاهز الآن بأعضائه (${team.members.size}). ماذا تريد أن تفعل؟",
                        color = VibeDesignTokens.Color.TextMuted
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { onOpenCreatedTeamChat(team) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VibeDesignTokens.Color.Cyan,
                            contentColor = VibeDesignTokens.Color.OnCyan
                        ),
                        modifier = Modifier.testTag("created_team_start_task_button")
                    ) {
                        Text("ابدأ مهمة الآن", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(
                            onClick = { onOpenCreatedTeamDetail(team) },
                            modifier = Modifier.testTag("created_team_view_button")
                        ) {
                            Text("عرض الفريق", color = VibeDesignTokens.Color.Cyan)
                        }
                        TextButton(onClick = onDismissCreatedTeam) {
                            Text("لاحقاً", color = VibeDesignTokens.Color.TextMuted)
                        }
                    }
                }
            )
        }
    }
}
