package com.example.presentation.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.R
import com.example.di.DependencyProvider
import com.example.domain.model.*
import com.example.presentation.navigation.Screen
import com.example.presentation.ui.components.ConfirmActionDialog
import com.example.presentation.viewmodel.IntegrationsUiState
import com.example.presentation.viewmodel.IntegrationsViewModel
import com.example.util.SecurityUtils

@Composable
fun IntegrationsScreen(
    projectId: String,
    navController: NavController
) {
    val context = LocalContext.current
    val viewModel: IntegrationsViewModel = viewModel {
        IntegrationsViewModel(
            DependencyProvider.provideCrashRepository(context),
            DependencyProvider.provideAuthRepository(context)
        )
    }
    val uiState by viewModel.getIntegrations(projectId).collectAsStateWithLifecycle()

    IntegrationsContent(
        uiState = uiState,
        onBack = { navController.popBackStack() },
        onOpenGitHub = { navController.navigate(Screen.GitHubConnect(projectId)) },
        onOpenDebugSymbols = { navController.navigate(Screen.DebugSymbols(projectId)) },
        onOpenSetupGuide = { navController.navigate(Screen.Applications(projectId)) },
        onSync = { viewModel.syncCrashes(projectId) },
        onAddIntegration = { name, type, config ->
            viewModel.addIntegration(projectId, name, type, config)
        },
        onDeleteIntegration = { integrationId ->
            viewModel.deleteIntegration(projectId, integrationId)
        },
        onTestWebhook = { integrationId, payload, signature ->
            viewModel.testWebhookSignature(projectId, integrationId, payload, signature)
        },
        onResultShown = { viewModel.clearSyncResult() }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntegrationsContent(
    uiState: IntegrationsUiState,
    onBack: () -> Unit,
    onOpenGitHub: () -> Unit,
    onOpenDebugSymbols: () -> Unit,
    onOpenSetupGuide: () -> Unit,
    onSync: () -> Unit,
    onAddIntegration: (String, IntegrationType, String) -> Unit,
    onDeleteIntegration: (String) -> Unit,
    onTestWebhook: (String, String, String) -> Unit,
    onResultShown: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var integrationPendingDeletion by remember { mutableStateOf<Integration?>(null) }
    var testWebhookIntegration by remember { mutableStateOf<Integration?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.syncResult, uiState.webhookTestResult) {
        uiState.syncResult?.let {
            snackbarHostState.showSnackbar(it)
            onResultShown()
        }
        uiState.webhookTestResult?.let {
            snackbarHostState.showSnackbar(it)
            onResultShown()
        }
    }

    val canManage = AccessControl.canManageIntegrations(uiState.userRole)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.integrations_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.integrations_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenGitHub) {
                        Icon(
                            Icons.Default.Code,
                            contentDescription = stringResource(R.string.integrations_open_github)
                        )
                    }
                    IconButton(onClick = onOpenDebugSymbols) {
                        Icon(
                            Icons.Default.ManageHistory,
                            contentDescription = stringResource(R.string.debug_symbols)
                        )
                    }
                    IconButton(onClick = onOpenSetupGuide) {
                        Icon(
                            Icons.Default.Build,
                            contentDescription = stringResource(R.string.integrations_open_setup)
                        )
                    }
                    IconButton(onClick = onSync) {
                        Icon(
                            Icons.Default.Sync,
                            contentDescription = stringResource(R.string.integrations_sync)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (canManage) {
                FloatingActionButton(onClick = { showAddDialog = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = stringResource(R.string.integrations_add)
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.integrations_safety_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                if (uiState.isLoading && uiState.integrations.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else if (uiState.integrations.isEmpty()) {
                    EmptyIntegrationsState(
                        canManage = canManage,
                        onAddClick = { showAddDialog = true },
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(uiState.integrations, key = { it.id }) { integration ->
                            SecureIntegrationCard(
                                integration = integration,
                                canManage = canManage,
                                onDelete = { integrationPendingDeletion = integration },
                                onTestWebhook = { testWebhookIntegration = integration }
                            )
                        }
                    }
                }
            }
        }

        if (showAddDialog) {
            AddSecureIntegrationDialog(
                onDismiss = { showAddDialog = false },
                onConfirm = { name, type, config ->
                    onAddIntegration(name, type, config)
                    showAddDialog = false
                }
            )
        }

        integrationPendingDeletion?.let { integration ->
            ConfirmActionDialog(
                title = stringResource(R.string.integrations_delete_confirm_title),
                body = stringResource(R.string.integrations_delete_confirm_body, integration.name),
                confirmLabel = stringResource(R.string.integrations_delete_confirm_button),
                onConfirm = {
                    integrationPendingDeletion = null
                    onDeleteIntegration(integration.id)
                },
                onDismiss = { integrationPendingDeletion = null }
            )
        }

        testWebhookIntegration?.let { integration ->
            TestWebhookDialog(
                integration = integration,
                onDismiss = { testWebhookIntegration = null },
                onVerify = { payload, signature ->
                    onTestWebhook(integration.id, payload, signature)
                    testWebhookIntegration = null
                }
            )
        }
    }
}

@Composable
private fun integrationTypeLabel(type: IntegrationType): String = stringResource(
    when (type) {
        IntegrationType.FIREBASE_CRASHLYTICS -> R.string.integrations_type_firebase
        IntegrationType.SENTRY -> R.string.integrations_type_sentry
        IntegrationType.BUGSNAG -> R.string.integrations_type_bugsnag
        IntegrationType.WEBHOOK -> R.string.integrations_type_webhook
        IntegrationType.CUSTOM -> R.string.integrations_type_custom
        IntegrationType.INTERNAL_QA -> R.string.integrations_type_internal
        IntegrationType.ON_DEVICE_WATCHER -> R.string.integrations_type_watcher
    }
)

@Composable
fun SecureIntegrationCard(
    integration: Integration,
    canManage: Boolean,
    onDelete: () -> Unit,
    onTestWebhook: () -> Unit
) {
    var isConfigVisible by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val icon = when (integration.type) {
                    IntegrationType.FIREBASE_CRASHLYTICS -> Icons.Default.Cloud
                    IntegrationType.SENTRY -> Icons.Default.MonitorHeart
                    IntegrationType.BUGSNAG -> Icons.Default.BugReport
                    else -> Icons.Default.Webhook
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        integration.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        integrationTypeLabel(integration.type),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IntegrationStatusBadge(integration.status)
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.integrations_secret_label),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = { isConfigVisible = !isConfigVisible },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                if (isConfigVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(
                                    if (isConfigVisible) R.string.integrations_secret_hide
                                    else R.string.integrations_secret_show
                                ),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // v1.0.11 (F1): decryptSecret is total now, but composition
                    // must never crash on a corrupt stored secret — guard here
                    // too, so a bad value shows the saved note instead of
                    // killing the screen.
                    val secretText = if (isConfigVisible) {
                        runCatching { SecurityUtils.decryptSecret(integration.configJson) }.getOrElse { "" }
                    } else {
                        runCatching { SecurityUtils.maskSecret(integration.configJson) }.getOrElse { "" }
                    }
                    Text(
                        text = secretText.ifBlank { stringResource(R.string.integrations_secret_saved) },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (integration.type == IntegrationType.WEBHOOK && integration.webhookSecret.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.integrations_webhook_secret_label),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                            // v1.0.11 (F1): same composition guard as above.
                            val webhookSecretText =
                                runCatching { SecurityUtils.maskSecret(integration.webhookSecret) }.getOrElse { "" }
                            Text(
                                webhookSecretText.ifBlank { stringResource(R.string.integrations_secret_saved) },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            )
                        }
                        TextButton(onClick = onTestWebhook) {
                            Text(stringResource(R.string.integrations_test_webhook))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.integrations_rate_limit),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                if (canManage) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.integrations_delete))
                    }
                }
            }
        }
    }
}

@Composable
fun IntegrationStatusBadge(status: IntegrationStatus) {
    val color = when (status) {
        IntegrationStatus.CONNECTED -> Color(0xFF2E7D32)
        IntegrationStatus.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        color = color.copy(alpha = 0.15f),
        contentColor = color,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = stringResource(
                when (status) {
                    IntegrationStatus.CONNECTED -> R.string.integrations_status_connected
                    IntegrationStatus.DISCONNECTED -> R.string.integrations_status_disconnected
                    IntegrationStatus.UNAUTHORIZED -> R.string.integrations_status_unauthorized
                    IntegrationStatus.ERROR -> R.string.integrations_status_error
                    IntegrationStatus.UNKNOWN -> R.string.integrations_status_unknown
                }
            ),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
fun EmptyIntegrationsState(
    canManage: Boolean,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.LinkOff,
            null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.integrations_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.integrations_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (canManage) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAddClick) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.integrations_add))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AddSecureIntegrationDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, IntegrationType, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(IntegrationType.SENTRY) }
    var config by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.integrations_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.integrations_add_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    stringResource(R.string.integrations_add_type),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(IntegrationType.SENTRY, IntegrationType.BUGSNAG, IntegrationType.FIREBASE_CRASHLYTICS, IntegrationType.WEBHOOK).forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(integrationTypeLabel(t)) }
                        )
                    }
                }

                OutlinedTextField(
                    value = config,
                    onValueChange = { config = it },
                    label = { Text(stringResource(R.string.integrations_add_config)) },
                    placeholder = {
                        Text(
                            when (type) {
                                IntegrationType.SENTRY -> "{\"org\": \"acme\", \"project\": \"android\", \"token\": \"sntrys_...\"}"
                                IntegrationType.BUGSNAG -> "{\"projectId\": \"12345\", \"token\": \"bugsnag_token_...\"}"
                                IntegrationType.WEBHOOK -> "{\"endpoint\": \"https://api.mybackend.com/webhook\"}"
                                else -> "{\"apiKey\": \"...\"}"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        stringResource(R.string.integrations_add_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank() && config.isNotBlank()) onConfirm(name, type, config) }
            ) {
                Text(stringResource(R.string.integrations_add_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.integrations_cancel)) }
        }
    )
}

@Composable
fun TestWebhookDialog(
    integration: Integration,
    onDismiss: () -> Unit,
    onVerify: (payload: String, signature: String) -> Unit
) {
    var testPayload by remember { mutableStateOf("{\"event\": \"crash\", \"error\": \"NullPointerException\"}") }
    var testSignature by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.integrations_test_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.integrations_test_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = testPayload,
                    onValueChange = { testPayload = it },
                    label = { Text(stringResource(R.string.integrations_test_payload)) },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = testSignature,
                    onValueChange = { testSignature = it },
                    label = { Text(stringResource(R.string.integrations_test_signature)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onVerify(testPayload, testSignature) }) {
                Text(stringResource(R.string.integrations_test_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.integrations_cancel)) }
        }
    )
}
