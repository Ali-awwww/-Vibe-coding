package com.example.presentation.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavController
import com.example.R
import com.example.domain.model.Issue
import com.example.domain.model.IssueStatus
import com.example.domain.model.IntegrationType
import com.example.domain.model.Severity
import com.example.presentation.navigation.Screen
import com.example.presentation.ui.components.ConfirmActionDialog
import com.example.presentation.ui.components.MainBottomBar
import com.example.presentation.ui.components.MainSection
import com.example.presentation.ui.components.navigateToMainSection
import com.example.presentation.viewmodel.IssueKey
import com.example.presentation.viewmodel.IssuesViewModel
import com.example.ui.theme.VibeDesignTokens
import java.text.DateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IssuesScreen(
    navController: NavController,
    viewModel: IssuesViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showProjectDialog by remember { mutableStateOf(false) }
    val selectedProject = uiState.selectedProject
    val projectScopeLabel = when {
        uiState.isAllProjectsScope -> stringResource(R.string.issues_all_projects)
        selectedProject != null -> selectedProject.name
        else -> stringResource(R.string.issues_project_unavailable)
    }
    val lastSyncLabel = uiState.lastSyncAt?.let { timestamp ->
        stringResource(
            R.string.issues_last_successful_sync,
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))
        )
    } ?: stringResource(R.string.issues_no_successful_sync)
    val refreshContentDescription = stringResource(R.string.issues_refresh_content_description)
    var severityFilter by remember { mutableStateOf<Severity?>(null) }
    var statusFilter by remember { mutableStateOf<IssueStatus?>(null) }
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    val filteredIssues = remember(uiState.issues, severityFilter, statusFilter, sourceFilter) {
        uiState.issues.filter { issue ->
            (severityFilter == null || issue.severity == severityFilter) &&
                (statusFilter == null || issue.status == statusFilter) &&
                (sourceFilter == null || (sourceFilter == "UNKNOWN" && issue.source == null) || issue.source?.name == sourceFilter)
        }
    }
    val hasActiveIssueFilters = severityFilter != null || statusFilter != null || sourceFilter != null
    val clearIssueFilters: () -> Unit = {
        severityFilter = null
        statusFilter = null
        sourceFilter = null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            MainBottomBar(
                current = MainSection.ISSUES,
                onSelect = { section ->
                    navController.navigateToMainSection(section, selectedProject?.id)
                }
            )
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Text(stringResource(R.string.issues), style = MaterialTheme.typography.titleLarge)
                },
                actions = {
                    // اختيار المشروع من الزر النصي وحده، بلا أيقونة تصفية مكررة.
                    IconButton(
                        onClick = viewModel::syncIssues,
                        modifier = Modifier.semantics {
                            contentDescription = refreshContentDescription
                        },
                        enabled = uiState.projects.isNotEmpty() &&
                            !uiState.isSyncing &&
                            (uiState.selectedProject != null || uiState.isAllProjectsScope)
                    ) {
                        if (uiState.isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.issues_scope_label, projectScopeLabel),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2
                    )
                    Text(
                        stringResource(R.string.issues_relationship_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2
                    )
                    Text(
                        lastSyncLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                if (uiState.projects.isNotEmpty()) {
                    TextButton(onClick = { showProjectDialog = true }) {
                        Text(stringResource(R.string.issues_change_project))
                    }
                }
            }
            val errorMessage = when (uiState.error) {
                IssuesViewModel.ERROR_PROJECT_UNAVAILABLE -> stringResource(R.string.issues_project_unavailable)
                IssuesViewModel.ERROR_SYNC -> stringResource(R.string.issues_sync_error)
                IssuesViewModel.ERROR_LOAD -> stringResource(R.string.issues_load_error)
                else -> null
            }
            if (errorMessage != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("issues_error_card"),
                    shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(errorMessage, color = MaterialTheme.colorScheme.onErrorContainer)
                        if (uiState.issues.isNotEmpty()) {
                            Text(
                                stringResource(R.string.stale_data_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (uiState.error == IssuesViewModel.ERROR_PROJECT_UNAVAILABLE) {
                            TextButton(onClick = { showProjectDialog = true }) {
                                Text(stringResource(R.string.issues_choose_project))
                            }
                        } else {
                            TextButton(onClick = viewModel::retry) {
                                Text(stringResource(R.string.issues_retry))
                            }
                        }
                    }
                }
            }
            if (uiState.statusUpdateError == IssuesViewModel.ERROR_UPDATE) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("issues_status_update_error"),
                    shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.issues_status_update_error),
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        TextButton(onClick = viewModel::dismissStatusUpdateError) {
                            Text(stringResource(R.string.issues_dismiss))
                        }
                    }
                }
            }
            if (uiState.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.testTag("issues_loading_indicator"))
                        Text(stringResource(R.string.loading_slow_hint), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                }
            } else if (uiState.projects.isEmpty() && uiState.error == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("issues_no_projects_state"),
                        shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                stringResource(R.string.no_projects_yet),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.issues_no_projects_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(onClick = { navController.navigateToMainSection(MainSection.MY_APPS) }) {
                                Text(stringResource(R.string.issues_open_projects))
                            }
                        }
                    }
                }
            } else if (
                uiState.issues.isEmpty() &&
                uiState.error == IssuesViewModel.ERROR_SYNC
            ) {
                // قابلة للتمرير: بطاقة الخطأ والترويسة والشريط السفلي
                // قد تترك مساحة أقصر من البطاقة في الشاشات القصيرة أو
                // مع خط كبير، فلا تُقصّ الرسالة دون وسيلة للوصول إليها.
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("issues_sync_empty_state"),
                        shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.32f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                stringResource(R.string.issues_sync_empty_description),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else if (
                uiState.issues.isEmpty() &&
                uiState.error == null
            ) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("issues_empty_state"),
                        shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.BugReport,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                stringResource(R.string.no_issues_found),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.issues_empty_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = viewModel::syncIssues,
                                enabled = uiState.projects.isNotEmpty() &&
                                    !uiState.isSyncing &&
                                    (uiState.selectedProject != null || uiState.isAllProjectsScope)
                            ) {
                                Text(stringResource(R.string.issues_refresh_now))
                            }
                        }
                    }
                }
            } else if (uiState.issues.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("issues_filter_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IssueFilterChip(
                            tag = "issues_filter_severity",
                            title = stringResource(R.string.issues_filter_severity),
                            selected = severityFilter,
                            selectedLabel = severityFilter?.let { issueSeverityLabel(it) }
                                ?: stringResource(R.string.issues_filter_all),
                            options = listOf(
                                null to stringResource(R.string.issues_filter_all),
                                Severity.CRITICAL to issueSeverityLabel(Severity.CRITICAL),
                                Severity.HIGH to issueSeverityLabel(Severity.HIGH),
                                Severity.MEDIUM to issueSeverityLabel(Severity.MEDIUM),
                                Severity.LOW to issueSeverityLabel(Severity.LOW)
                            ),
                            onSelected = { severityFilter = it }
                        )
                        IssueFilterChip(
                            tag = "issues_filter_status",
                            title = stringResource(R.string.issues_filter_status),
                            selected = statusFilter,
                            selectedLabel = statusFilter?.let { issueStatusLabel(it) }
                                ?: stringResource(R.string.issues_filter_all),
                            options = listOf(
                                null to stringResource(R.string.issues_filter_all),
                                IssueStatus.NEW to issueStatusLabel(IssueStatus.NEW),
                                IssueStatus.INVESTIGATING to issueStatusLabel(IssueStatus.INVESTIGATING),
                                IssueStatus.RESOLVED to issueStatusLabel(IssueStatus.RESOLVED),
                                IssueStatus.REOPENED to issueStatusLabel(IssueStatus.REOPENED)
                            ),
                            onSelected = { statusFilter = it }
                        )
                        IssueFilterChip(
                            tag = "issues_filter_source",
                            title = stringResource(R.string.issues_filter_source),
                            selected = sourceFilter,
                            selectedLabel = sourceFilter?.let { key ->
                                if (key == "UNKNOWN") issueSourceLabel(null)
                                else issueSourceLabel(IntegrationType.valueOf(key))
                            } ?: stringResource(R.string.issues_filter_all),
                            options = listOf(
                                null to stringResource(R.string.issues_filter_all),
                                IntegrationType.FIREBASE_CRASHLYTICS.name to issueSourceLabel(IntegrationType.FIREBASE_CRASHLYTICS),
                                IntegrationType.SENTRY.name to issueSourceLabel(IntegrationType.SENTRY),
                                IntegrationType.BUGSNAG.name to issueSourceLabel(IntegrationType.BUGSNAG),
                                IntegrationType.WEBHOOK.name to issueSourceLabel(IntegrationType.WEBHOOK),
                                IntegrationType.CUSTOM.name to issueSourceLabel(IntegrationType.CUSTOM),
                                IntegrationType.ON_DEVICE_WATCHER.name to issueSourceLabel(IntegrationType.ON_DEVICE_WATCHER),
                                "UNKNOWN" to issueSourceLabel(null)
                            ),
                            onSelected = { sourceFilter = it }
                        )
                        if (hasActiveIssueFilters && filteredIssues.isNotEmpty()) {
                            TextButton(onClick = clearIssueFilters) {
                                Text(stringResource(R.string.issues_filter_clear))
                            }
                        }
                    }
                    if (filteredIssues.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Card(
                                modifier = Modifier.fillMaxWidth().testTag("issues_filtered_empty_state"),
                                shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        stringResource(R.string.issues_filter_no_results),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    TextButton(onClick = clearIssueFilters) {
                                        Text(stringResource(R.string.issues_filter_clear))
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("issues_list"),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(filteredIssues, key = { "${it.projectId.length}:${it.projectId}${it.id}" }) { issue ->
                                val projectName = uiState.projects.firstOrNull { it.id == issue.projectId }?.name
                                    ?: stringResource(R.string.issues_project_unknown)
                                IssueItem(
                                    issue = issue,
                                    projectName = projectName,
                                    onClick = {
                                        // Navigate to the matching crash group for this issue.
                                        navController.navigate(
                                            Screen.Crashes(
                                                projectId = issue.projectId,
                                                applicationId = issue.applicationId.takeIf { it.isNotBlank() },
                                                exceptionType = issue.title.takeIf { it.isNotBlank() },
                                                filterTitle = issue.title.takeIf { it.isNotBlank() }
                                            )
                                        )
                                    },
                                    isUpdatingStatus = IssueKey(issue.projectId, issue.id) in uiState.updatingIssueKeys,
                                    onStatusChange = { status -> viewModel.updateIssueStatus(issue.projectId, issue.id, status) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showProjectDialog) {
            AlertDialog(
                onDismissRequest = { showProjectDialog = false },
                title = { Text(stringResource(R.string.select_project)) },
                text = {
                    LazyColumn {
                        item {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.issues_all_projects)) },
                                modifier = Modifier
                                    .testTag("issues_scope_all_projects")
                                    .selectable(
                                        selected = uiState.isAllProjectsScope,
                                        role = Role.RadioButton
                                    ) {
                                        viewModel.selectAllProjects()
                                        showProjectDialog = false
                                    },
                                trailingContent = {
                                    if (uiState.isAllProjectsScope) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            )
                        }
                        items(uiState.projects, key = { it.id.ifBlank { it.name } }) { project ->
                            ListItem(
                                headlineContent = { Text(project.name, maxLines = 2) },
                                modifier = Modifier
                                    .testTag("issues_scope_project_" + project.id)
                                    .selectable(
                                        selected = uiState.selectedProject?.id == project.id,
                                        role = Role.RadioButton
                                    ) {
                                        viewModel.selectProject(project)
                                        showProjectDialog = false
                                    },
                                trailingContent = {
                                    if (uiState.selectedProject?.id == project.id) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showProjectDialog = false }) {
                        Text(stringResource(R.string.issues_dismiss))
                    }
                }
            )
        }
    }
}

@Composable
private fun <T : Any> IssueFilterChip(
    tag: String,
    title: String,
    selected: T?,
    selectedLabel: String,
    options: List<Pair<T?, String>>,
    onSelected: (T?) -> Unit
) {
    var expanded by remember(tag) { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { expanded = true },
            label = {
                Text(
                    "$title: $selectedLabel",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            modifier = Modifier.minimumInteractiveComponentSize().testTag(tag)
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, optionLabel) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        expanded = false
                        onSelected(value)
                    },
                    enabled = selected != value,
                    modifier = Modifier.testTag("${tag}_${value?.toString() ?: "ALL"}")
                )
            }
        }
    }
}

@Composable
private fun issueSeverityLabel(severity: Severity): String = when (severity) {
    Severity.CRITICAL -> stringResource(R.string.crashes_severity_critical)
    Severity.HIGH -> stringResource(R.string.crashes_severity_high)
    Severity.MEDIUM -> stringResource(R.string.crashes_severity_medium)
    Severity.LOW -> stringResource(R.string.crashes_severity_low)
}

@Composable
private fun issueSourceLabel(source: IntegrationType?): String = when (source) {
    IntegrationType.FIREBASE_CRASHLYTICS -> stringResource(R.string.issues_source_firebase_crashlytics)
    IntegrationType.SENTRY -> stringResource(R.string.issues_source_sentry)
    IntegrationType.BUGSNAG -> stringResource(R.string.issues_source_bugsnag)
    IntegrationType.WEBHOOK -> stringResource(R.string.issues_source_webhook)
    IntegrationType.CUSTOM -> stringResource(R.string.issues_source_custom)
    IntegrationType.INTERNAL_QA -> stringResource(R.string.issues_source_internal_qa)
    IntegrationType.ON_DEVICE_WATCHER -> stringResource(R.string.issues_source_on_device_watcher)
    null -> stringResource(R.string.issues_source_unknown)
}

@Composable
fun IssueItem(
    issue: Issue,
    projectName: String,
    onClick: () -> Unit,
    isUpdatingStatus: Boolean = false,
    onStatusChange: (IssueStatus) -> Unit = {}
) {
    var statusMenuExpanded by remember(issue.projectId, issue.id) { mutableStateOf(false) }
    var showResolveConfirm by remember(issue.projectId, issue.id) { mutableStateOf(false) }
    val statusActionDescription = stringResource(
        if (isUpdatingStatus) R.string.issues_updating_status else R.string.issues_change_status
    )
    val sourceLabel = issueSourceLabel(issue.source)
    val severityAccent = when (issue.severity) {
        Severity.LOW -> VibeDesignTokens.Color.Cyan
        Severity.MEDIUM -> VibeDesignTokens.Color.Warning
        Severity.HIGH, Severity.CRITICAL -> VibeDesignTokens.Color.Error
    }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize(),
        shape = RoundedCornerShape(VibeDesignTokens.Shape.Panel),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, severityAccent.copy(alpha = 0.32f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(issue.status)
                Box {
                    IconButton(
                        onClick = { statusMenuExpanded = true },
                        enabled = !isUpdatingStatus,
                        modifier = Modifier.semantics { contentDescription = statusActionDescription }
                    ) {
                        if (isUpdatingStatus) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                    DropdownMenu(
                        expanded = statusMenuExpanded,
                        onDismissRequest = { statusMenuExpanded = false }
                    ) {
                        IssueStatus.values().forEach { status ->
                            DropdownMenuItem(
                                text = { Text(issueStatusLabel(status)) },
                                onClick = {
                                    statusMenuExpanded = false
                                    if (status == IssueStatus.RESOLVED) {
                                        showResolveConfirm = true
                                    } else {
                                        onStatusChange(status)
                                    }
                                },
                                enabled = !isUpdatingStatus && status != issue.status,
                                modifier = Modifier.testTag("issues_status_option_${status.name}")
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                SeverityBadge(issue.severity)
                Spacer(Modifier.weight(1f))
                if (issue.trend != 0f) {
                    val isPositive = issue.trend > 0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (isPositive) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                            contentDescription = null,
                            tint = if (isPositive) VibeDesignTokens.Color.Error else VibeDesignTokens.Color.Success,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "${Math.abs(issue.trend).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPositive) VibeDesignTokens.Color.Error else VibeDesignTokens.Color.Success
                        )
                    }
                }
            }
            Text(
                text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(issue.lastOccurrence)),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 1
            )
            Text(
                text = stringResource(R.string.issues_project_label, projectName),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2
            )
            Text(
                issue.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 3
            )
            Text(
                issue.subtitle,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatItem(
                    label = stringResource(R.string.occurrences),
                    value = issue.occurrenceCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatItem(
                    label = stringResource(R.string.affected_users),
                    value = issue.affectedUsers.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatItem(
                    label = stringResource(R.string.source),
                    value = sourceLabel,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.issues_open_crashes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Default.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (showResolveConfirm) {
        ConfirmActionDialog(
            title = stringResource(R.string.issues_resolve_confirm_title),
            body = stringResource(R.string.issues_resolve_confirm_body),
            confirmLabel = stringResource(R.string.issues_resolve_confirm_button),
            onConfirm = {
                showResolveConfirm = false
                onStatusChange(IssueStatus.RESOLVED)
            },
            onDismiss = { showResolveConfirm = false }
        )
    }
}

@Composable
private fun issueStatusLabel(status: IssueStatus): String = when (status) {
    IssueStatus.NEW -> stringResource(R.string.dashboard_issue_status_new)
    IssueStatus.INVESTIGATING -> stringResource(R.string.dashboard_issue_status_investigating)
    IssueStatus.RESOLVED -> stringResource(R.string.dashboard_issue_status_resolved)
    IssueStatus.REOPENED -> stringResource(R.string.dashboard_issue_status_reopened)
}

@Composable
fun StatusBadge(status: IssueStatus) {
    val color = when (status) {
        IssueStatus.NEW -> VibeDesignTokens.Color.Cyan
        IssueStatus.INVESTIGATING -> VibeDesignTokens.Color.Warning
        IssueStatus.RESOLVED -> VibeDesignTokens.Color.Success
        IssueStatus.REOPENED -> VibeDesignTokens.Color.Error
    }
    Surface(
        color = color.copy(alpha = 0.1f),
        contentColor = color,
        shape = RoundedCornerShape(VibeDesignTokens.Shape.Compact)
    ) {
        Text(
            text = issueStatusLabel(status),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun StatItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2
        )
    }
}
