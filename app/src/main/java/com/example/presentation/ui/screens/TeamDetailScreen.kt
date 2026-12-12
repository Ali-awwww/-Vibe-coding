package com.example.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.di.DependencyProvider
import com.example.domain.model.*
import com.example.presentation.navigation.Screen
import com.example.presentation.ui.components.PreExecutionEstimationDialog
import com.example.presentation.ui.components.TeamGovernanceDialog
import com.example.presentation.viewmodel.TeamDetailUiState
import com.example.presentation.viewmodel.TeamDetailViewModel

@Composable
fun TeamDetailScreen(navController: NavController, teamId: String) {
    val context = LocalContext.current
    val viewModel: TeamDetailViewModel = viewModel {
        DependencyProvider.provideTeamDetailViewModel(context, teamId)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    TeamDetailContent(
        uiState = uiState,
        onBack = { navController.popBackStack() },
        // تنقّل بلا تكديس: الرجوع لنسخة المحادثة/الاستعمال الموجودة في المكدس إن وُجدت.
        onOpenChat = {
            if (!navController.popBackStack(Screen.TeamChat(teamId), false)) {
                navController.navigate(Screen.TeamChat(teamId))
            }
        },
        onOpenUsage = {
            if (!navController.popBackStack(Screen.TeamUsage(teamId), false)) {
                navController.navigate(Screen.TeamUsage(teamId))
            }
        },
        onNavigateToLogin = {
            if (!navController.popBackStack(Screen.Login, false)) {
                navController.navigate(Screen.Login)
            }
        },
        onEditGovernance = { viewModel.setGovernanceDialogVisible(true) },
        onRetry = { viewModel.refresh() },
        onRemoveMember = { viewModel.removeMember(it) },
        onTaskPromptChange = { viewModel.updateTaskPrompt(it) },
        onExecuteTask = { viewModel.executeTeamTask() },
        onEstimateTask = { viewModel.requestEstimation() },
        onConfirmEstimation = { viewModel.executeTeamTask() },
        onDismissEstimation = { viewModel.dismissEstimation() },
        onSaveGovernance = { viewModel.updateGovernance(it) },
        onDismissGovernance = { viewModel.setGovernanceDialogVisible(false) },
        onErrorShown = { viewModel.clearError() }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamDetailContent(
    uiState: TeamDetailUiState,
    onBack: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenUsage: () -> Unit,
    onEditGovernance: () -> Unit,
    onRetry: () -> Unit,
    onRemoveMember: (String) -> Unit,
    onTaskPromptChange: (String) -> Unit,
    onExecuteTask: () -> Unit,
    onEstimateTask: () -> Unit,
    onConfirmEstimation: () -> Unit,
    onDismissEstimation: () -> Unit,
    onSaveGovernance: (TeamGovernanceSettings) -> Unit,
    onDismissGovernance: () -> Unit,
    onErrorShown: () -> Unit,
    onNavigateToLogin: () -> Unit = {}
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var memberPendingRemoval by remember { mutableStateOf<TeamMember?>(null) }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            onErrorShown()
        }
    }

    Scaffold(
        containerColor = com.example.ui.theme.VibeDesignTokens.Color.SpaceBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        uiState.team?.name ?: "تفاصيل الفريق",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = com.example.ui.theme.VibeDesignTokens.Color.SpaceBackground,
                    titleContentColor = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary,
                    navigationIconContentColor = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary,
                    actionIconContentColor = com.example.ui.theme.VibeDesignTokens.Color.Cyan
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(com.example.ui.theme.VibeDesignTokens.Color.SpaceBackground)
                .padding(innerPadding)
        ) {
            when {
                uiState.isLoading -> Box(
                    modifier = Modifier.fillMaxSize().testTag("team_detail_loading"),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = com.example.ui.theme.VibeDesignTokens.Color.Cyan)
                }

                !uiState.isAuthenticated -> TeamDetailStatePanel(
                    title = "يلزم تسجيل الدخول",
                    message = TeamDetailViewModel.AUTH_REQUIRED_MESSAGE,
                    onRetry = null,
                    actionLabel = "تسجيل الدخول",
                    onAction = onNavigateToLogin
                )

                uiState.team == null -> TeamDetailStatePanel(
                    title = "لم نجد هذا الفريق",
                    message = uiState.loadError ?: "ربما حُذف الفريق أو لم تعد لديك صلاحية الوصول إليه.",
                    onRetry = onRetry
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("team_detail_content"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    uiState.team?.let { team ->
                        item {
                            TeamInfoSection(
                                team = team,
                                onViewUsage = onOpenUsage,
                                onEditGovernance = onEditGovernance
                            )
                        }

                        item {
                            Button(
                                onClick = onOpenChat,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("team_detail_send_task_button")
                            ) {
                                Icon(Icons.Default.Chat, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("أرسل مهمة للفريق", fontWeight = FontWeight.Bold)
                            }
                        }

                        item {
                            Text("أعضاء الفريق", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary)
                        }

                        if (team.members.isEmpty()) {
                            item {
                                Text(
                                    "لا أعضاء في هذا الفريق بعد.",
                                    color = com.example.ui.theme.VibeDesignTokens.Color.TextMuted,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                                )
                            }
                        } else {
                            items(team.members, key = { it.id }) { member ->
                                MemberStatusCard(
                                    member = member,
                                    capabilities = uiState.memberCapabilities[member.id].orEmpty(),
                                    onRemove = { memberPendingRemoval = member },
                                    removeEnabled = !uiState.isMutating
                                )
                            }
                        }

                        item {
                            HorizontalDivider(color = com.example.ui.theme.VibeDesignTokens.Color.Grid)
                            Spacer(Modifier.height(8.dp))
                            Text("مهمة سريعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary)
                        }

                        item {
                            ExecutionInputSection(
                                prompt = uiState.taskPrompt,
                                onPromptChange = onTaskPromptChange,
                                onExecute = onExecuteTask,
                                onEstimate = onEstimateTask,
                                isLoading = uiState.isExecuting || uiState.currentExecution?.status == ExecutionStatus.EXECUTING,
                                isEstimating = uiState.isEstimating,
                                hasMembers = team.members.isNotEmpty()
                            )
                        }

                        uiState.currentExecution?.let { execution ->
                            item { ExecutionStatusSection(execution) }

                            if (execution.sharedMemory.entries.isNotEmpty()) {
                                item { SharedMemorySection(execution.sharedMemory) }
                            }

                            if (execution.messages.isNotEmpty()) {
                                item {
                                    AgentMessagesSection(
                                        messages = execution.messages,
                                        memberNames = team.members.associate { it.id to it.name }
                                    )
                                }
                            }

                            item {
                                Text("خطوات العمل", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary)
                            }

                            items(execution.steps, key = { it.id }) { step ->
                                ExecutionStepCard(step)
                            }
                        }

                        // «مهام سابقة» تبقى ظاهرة حتى أثناء تنفيذ مهمة حالية (دون تكرار الحالية نفسها).
                        val previousExecutions = uiState.executions.filter { it.id != uiState.currentExecution?.id }
                        if (previousExecutions.isNotEmpty()) {
                            item {
                                Text("مهام سابقة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary)
                            }
                            items(previousExecutions, key = { it.id }) { previousExecution ->
                                ExecutionHistoryItem(previousExecution)
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.showEstimationDialog && uiState.preEstimation != null) {
        PreExecutionEstimationDialog(
            estimation = uiState.preEstimation!!,
            onConfirm = onConfirmEstimation,
            onDismiss = onDismissEstimation
        )
    }

    if (uiState.showGovernanceDialog && uiState.team != null) {
        TeamGovernanceDialog(
            currentSettings = uiState.team!!.governance,
            onSave = onSaveGovernance,
            onDismiss = onDismissGovernance,
            isSaving = uiState.isMutating
        )
    }

    memberPendingRemoval?.let { member ->
        AlertDialog(
            onDismissRequest = { if (!uiState.isMutating) memberPendingRemoval = null },
            title = { Text("إزالة العضو؟") },
            text = { Text("هل تريد إزالة ${member.name} من هذا الفريق؟") },
            confirmButton = {
                TextButton(
                    enabled = !uiState.isMutating,
                    onClick = {
                        onRemoveMember(member.id)
                        memberPendingRemoval = null
                    }
                ) {
                    Text("إزالة")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isMutating,
                    onClick = { memberPendingRemoval = null }
                ) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
internal fun TeamDetailStatePanel(
    title: String,
    message: String,
    onRetry: (() -> Unit)?,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp)
            .testTag("team_detail_unavailable"),
        color = com.example.ui.theme.VibeDesignTokens.Color.SpacePanel,
        shape = RoundedCornerShape(com.example.ui.theme.VibeDesignTokens.Shape.Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.VibeDesignTokens.Color.Grid)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.Groups,
                contentDescription = null,
                tint = com.example.ui.theme.VibeDesignTokens.Color.Warning,
                modifier = Modifier.size(32.dp)
            )
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = com.example.ui.theme.VibeDesignTokens.Color.TextMuted
            )
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.example.ui.theme.VibeDesignTokens.Color.Cyan,
                        contentColor = com.example.ui.theme.VibeDesignTokens.Color.OnCyan
                    ),
                    modifier = Modifier.testTag("team_detail_state_action_button")
                ) {
                    Text(actionLabel)
                }
            }
            if (onRetry != null) {
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.example.ui.theme.VibeDesignTokens.Color.Cyan,
                        contentColor = com.example.ui.theme.VibeDesignTokens.Color.OnCyan
                    )
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إعادة المحاولة")
                }
            }
        }
    }
}

@Composable
fun TeamInfoSection(
    team: ModelTeam,
    onViewUsage: () -> Unit,
    onEditGovernance: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(team.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (team.description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(team.description, style = MaterialTheme.typography.bodyMedium)
            }
            if (team.goal.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Flag, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("الهدف: ${team.goal}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))
            
            // حدود عمل الفريق داخل بطاقة المعلومات
            Surface(
                color = if (team.governance.freeOnly) Color(0xFF1B5E20).copy(alpha = 0.1f) else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f),
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (team.governance.freeOnly) Color(0xFF2E7D32).copy(alpha = 0.3f) else MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (team.governance.freeOnly) Icons.Default.CheckCircle else Icons.Default.Security,
                            null,
                            tint = if (team.governance.freeOnly) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (team.governance.freeOnly) "نماذج مجانية فقط" else "أعلى تكلفة مسموحة: ${formatCostUsd(team.governance.maxTeamCostUsd)} دولار",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (team.governance.freeOnly) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onViewUsage, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Icon(Icons.Default.BarChart, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("استعمال الفريق", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onEditGovernance,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("team_detail_governance_button")
            ) {
                Text("حدود عمل الفريق")
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabelValue("طريقة العمل", team.collaborationStyle.labelAr)
                LabelValue("حدّ الطلبات", team.governance.maxApiRequests.toString())
                LabelValue("يعملون معاً حتى", team.governance.maxParallelRequests.toString())
            }
        }
    }
}

@Composable
fun LabelValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun MemberStatusCard(
    member: TeamMember,
    capabilities: List<AICapability> = emptyList(),
    onRemove: (() -> Unit)? = null,
    removeEnabled: Boolean = true
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.VibeDesignTokens.Color.SpacePanel)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = when (member.status) {
                    MemberStatus.WORKING -> com.example.ui.theme.VibeDesignTokens.Color.Cyan
                    MemberStatus.COMPLETED -> com.example.ui.theme.VibeDesignTokens.Color.Success
                    MemberStatus.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.outline
                },
                shape = CircleShape,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        when (member.status) {
                            MemberStatus.WORKING -> Icons.Default.Autorenew
                            MemberStatus.COMPLETED -> Icons.Default.Check
                            MemberStatus.FAILED -> Icons.Default.ErrorOutline
                            else -> Icons.Default.Person
                        },
                        contentDescription = null,
                        tint = com.example.ui.theme.VibeDesignTokens.Color.OnCyan
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(member.name, fontWeight = FontWeight.Bold, color = com.example.ui.theme.VibeDesignTokens.Color.TextPrimary)
                Text(
                    "${member.role.labelAr} • ${member.status.labelAr()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = com.example.ui.theme.VibeDesignTokens.Color.TextMuted
                )
                if (member.modelId.isNotBlank()) {
                    Text(
                        "النموذج: ${member.modelId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.example.ui.theme.VibeDesignTokens.Color.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (member.providerId.isNotBlank()) {
                    Text(
                        "الخدمة: ${member.providerId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.example.ui.theme.VibeDesignTokens.Color.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (capabilities.isNotEmpty()) {
                    Text(
                        "القدرات: ${capabilities.joinToString(" • ") { it.labelAr() }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.example.ui.theme.VibeDesignTokens.Color.Cyan,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (member.instructions.isNotBlank()) {
                    Text(
                        "التعليمات: ${member.instructions}",
                        style = MaterialTheme.typography.bodySmall,
                        color = com.example.ui.theme.VibeDesignTokens.Color.TextMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (member.status == MemberStatus.WORKING) {
                    Text(
                        "يعمل الآن على: ${member.currentTask ?: "مهمة جارية"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = com.example.ui.theme.VibeDesignTokens.Color.Cyan
                    )
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        color = com.example.ui.theme.VibeDesignTokens.Color.Cyan
                    )
                }
            }
            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    enabled = removeEnabled,
                    modifier = Modifier.testTag("team_detail_remove_member_${member.id}")
                ) {
                    Icon(
                        Icons.Default.PersonRemove,
                        contentDescription = "إزالة ${member.name}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
private fun AICapability.labelAr(): String = when (this) {
    AICapability.CODING -> "برمجة"
    AICapability.REASONING -> "تفكير وتحليل"
    AICapability.LONG_CONTEXT -> "قراءة نصوص طويلة"
    AICapability.STREAMING -> "رد فوري"
    AICapability.FUNCTION_CALLING -> "استخدام الأدوات"
    AICapability.VISION -> "فهم الصور"
    AICapability.AGENTIC -> "تنفيذ المهام بنفسه"
}

private fun MemberStatus.labelAr(): String = when (this) {
    MemberStatus.IDLE -> "جاهز"
    MemberStatus.ASSIGNED -> "مكلّف بمهمة"
    MemberStatus.WORKING -> "يعمل الآن"
    MemberStatus.WAITING -> "ينتظر دوره"
    MemberStatus.COMPLETED -> "أنهى مهمته"
    MemberStatus.FAILED -> "تعثّر"
    MemberStatus.RATE_LIMITED -> "ينتظر تجدّد حد الاستخدام"
}

private fun ExecutionStatus.labelAr(): String = when (this) {
    ExecutionStatus.PENDING -> "بانتظار البدء"
    ExecutionStatus.EXECUTING -> "يعمل الآن"
    ExecutionStatus.PAUSED -> "متوقف مؤقتاً"
    ExecutionStatus.COMPLETED -> "اكتملت"
    ExecutionStatus.FAILED -> "تعثّرت"
    ExecutionStatus.CANCELLED -> "أُلغيت"
}

private fun StepStatus.labelAr(): String = when (this) {
    StepStatus.PENDING -> "بانتظار البدء"
    StepStatus.IN_PROGRESS -> "جارية الآن"
    StepStatus.COMPLETED -> "اكتملت"
    StepStatus.FAILED -> "تعثّرت"
    StepStatus.SKIPPED -> "تم تخطّيها"
}

private fun formatCostUsd(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

@Composable
fun ExecutionInputSection(
    prompt: String,
    onPromptChange: (String) -> Unit,
    onExecute: () -> Unit,
    onEstimate: () -> Unit,
    isLoading: Boolean,
    isEstimating: Boolean = false,
    hasMembers: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!hasMembers) {
            Text(
                text = "لا أعضاء في هذا الفريق بعد، فلا يمكن إرسال مهمة سريعة. أضف عضواً أولاً.",
                style = MaterialTheme.typography.bodySmall,
                color = com.example.ui.theme.VibeDesignTokens.Color.Warning,
                modifier = Modifier.testTag("team_detail_no_members_reason")
            )
        }
        OutlinedTextField(
            value = prompt,
            onValueChange = onPromptChange,
            label = { Text("اكتب ما تريد من الفريق") },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isLoading && hasMembers
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onEstimate,
                modifier = Modifier.weight(1f),
                enabled = !isLoading && !isEstimating && hasMembers && prompt.isNotBlank()
            ) {
                if (isEstimating) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Calculate, null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("تقدير التكلفة", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = onExecute,
                modifier = Modifier.weight(1.3f),
                enabled = !isLoading && hasMembers && prompt.isNotBlank()
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Icon(Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(6.dp))
                    Text("ابدأ العمل", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun ExecutionStatusSection(execution: TeamExecution) {
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = when(execution.status) {
                ExecutionStatus.COMPLETED -> Color(0xFFE8F5E9)
                ExecutionStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("حالة المهمة: ${execution.status.labelAr()}", fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (execution.status == ExecutionStatus.EXECUTING) CircularProgressIndicator(modifier = Modifier.size(16.dp))
            }
            if (execution.finalResult != null) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("النتيجة النهائية", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(execution.finalResult))
                        copied = true
                    }) {
                        Icon(if (copied) Icons.Default.Check else Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (copied) "تم النسخ" else "نسخ")
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        execution.finalResult,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "لن يُطبَّق أي إصلاح على تطبيقك دون موافقتك.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SharedMemorySection(memory: SharedMemory) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Psychology, null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(8.dp))
                Text("ملاحظات الفريق", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            memory.entries.takeLast(5).forEach { entry ->
                Row(modifier = Modifier.padding(vertical = 4.dp)) {
                    Surface(
                        color = when(entry.type) {
                            MemoryType.DECISION -> Color(0xFF2E7D32)
                            MemoryType.FACT -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.outline
                        },
                        shape = CircleShape,
                        modifier = Modifier.size(6.dp).align(Alignment.CenterVertically)
                    ) {}
                    Spacer(Modifier.width(8.dp))
                    Text(entry.content, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun ExecutionStepCard(step: ExecutionStep) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(start = if (step.dependsOnIds.isNotEmpty()) 24.dp else 0.dp),
        border = if (step.status == StepStatus.FAILED) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error) else null
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stepMemberTitle(step), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                if (step.retryCount > 0) {
                    Text("محاولات إضافية: ${step.retryCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(end = 8.dp))
                }
                StepStatusBadge(step.status)
            }
            Text("المهمة: ${step.task}", style = MaterialTheme.typography.bodySmall)
            
            if (step.dependsOnIds.isNotEmpty()) {
                Text(
                    if (step.dependsOnIds.size == 1) "تبدأ بعد انتهاء الخطوة السابقة"
                    else "تبدأ بعد انتهاء ${step.dependsOnIds.size} خطوات سابقة",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            if (step.error != null) {
                Text("سبب التعثّر: ${step.error}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }

            if (step.output != null) {
                Spacer(Modifier.height(8.dp))
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(4.dp)) {
                    Text(step.output, modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
        }
    }
}

private fun stepMemberTitle(step: ExecutionStep): String {
    val roleAr = TeamRole.entries.firstOrNull { it.name == step.role }?.labelAr
    return if (roleAr != null) "${step.memberName} • $roleAr" else step.memberName
}

@Composable
fun StepStatusBadge(status: StepStatus) {
    val color = when(status) {
        StepStatus.COMPLETED -> Color(0xFF2E7D32)
        StepStatus.FAILED -> MaterialTheme.colorScheme.error
        StepStatus.IN_PROGRESS -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(color = color.copy(alpha = 0.1f), contentColor = color, shape = CircleShape) {
        Text(status.labelAr(), modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun AgentMessagesSection(
    messages: List<AgentMessage>,
    memberNames: Map<String, String> = emptyMap()
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Chat, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("رسائل الفريق", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            messages.takeLast(3).forEach { msg ->
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text("من: ${memberNames[msg.fromMemberId] ?: "عضو في الفريق"}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text(msg.content, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Divider(modifier = Modifier.alpha(0.2f).padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
fun ExecutionHistoryItem(execution: TeamExecution) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(execution.prompt, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row {
                Text(java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(execution.startedAt)), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text(execution.status.labelAr(), style = MaterialTheme.typography.labelSmall, color = if (execution.status == ExecutionStatus.COMPLETED) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error)
            }
        }
    }
}
