package com.example.presentation.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.R
import com.example.presentation.viewmodel.DiagnosisPhase
import com.example.presentation.viewmodel.MyAppsDiagnosisConfig
import com.example.presentation.viewmodel.MyAppsDiagnosisViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyAppsDiagnosisScreen(
    navController: NavController,
    viewModel: MyAppsDiagnosisViewModel
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.refreshAccessibilityState()
    }
    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.my_apps_diagnosis_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // حدود صادقة — تُعرض دائماً أعلى الشاشة.
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_honest_limit),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.my_apps_diagnosis_consent_note),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // حالة خدمة إمكانية الوصول.
            if (!uiState.accessibilityEnabled) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.my_apps_diagnosis_a11y_required),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { viewModel.openAccessibilitySettings() }) {
                                Icon(Icons.Default.Settings, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.my_apps_diagnosis_open_a11y_settings))
                            }
                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = { viewModel.refreshAccessibilityState() }) {
                                Text(stringResource(R.string.my_apps_diagnosis_refresh_a11y))
                            }
                        }
                    }
                }
            }

            when (uiState.phase) {
                DiagnosisPhase.IDLE, DiagnosisPhase.DONE -> {
                    item {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = { viewModel.updateSearchQuery(it) },
                            label = { Text(stringResource(R.string.my_apps_diagnosis_search_apps)) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diagnosis_search")
                        )
                    }
                    item {
                        OutlinedTextField(
                            value = uiState.packageInput,
                            onValueChange = { viewModel.updatePackageInput(it) },
                            label = { Text(stringResource(R.string.my_apps_diagnosis_package_hint)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Text(
                            text = stringResource(R.string.my_apps_diagnosis_watch_duration),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MyAppsDiagnosisConfig.WATCH_OPTIONS_MS.forEach { optionMs ->
                                val minutes = (optionMs / 60_000L).toInt()
                                FilterChip(
                                    selected = uiState.watchDurationMs == optionMs,
                                    onClick = { viewModel.setWatchDuration(optionMs) },
                                    label = {
                                        Text(
                                            when (minutes) {
                                                1 -> stringResource(R.string.my_apps_diagnosis_one_minute)
                                                3 -> stringResource(R.string.my_apps_diagnosis_three_minutes)
                                                else -> stringResource(R.string.my_apps_diagnosis_five_minutes)
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                    items(uiState.filteredApps.take(100)) { app ->
                        val selected = uiState.selectedPackage == app.packageName
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectApp(app) },
                            colors = if (selected) {
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            } else {
                                CardDefaults.cardColors()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(app.appName, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (selected) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                                }
                            }
                        }
                    }
                    if (uiState.filteredApps.size > 100) {
                        item {
                            Text(
                                text = stringResource(
                                    R.string.my_apps_diagnosis_more_apps,
                                    uiState.filteredApps.size - 100
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = { viewModel.startDiagnosis() },
                            enabled = uiState.accessibilityEnabled &&
                                (uiState.selectedPackage != null || uiState.packageInput.isNotBlank()),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diagnosis_start")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.my_apps_diagnosis_start))
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }

                DiagnosisPhase.RUNNING,
                DiagnosisPhase.AWAITING_CONSENT,
                DiagnosisPhase.TAKING_BUG_REPORT,
                DiagnosisPhase.ANALYZING -> {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = uiState.progressText
                                        ?: stringResource(R.string.my_apps_diagnosis_working),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(
                                        R.string.my_apps_diagnosis_elapsed,
                                        uiState.elapsedSeconds
                                    ),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { viewModel.cancelDiagnosis() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.my_apps_diagnosis_cancel))
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }

                DiagnosisPhase.WAITING_FOR_SHARED_REPORT -> {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.BugReport, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = uiState.progressText
                                            ?: stringResource(R.string.my_apps_diagnosis_share_guidance),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = uiState.pastedReportText,
                            onValueChange = { viewModel.updatePastedReportText(it) },
                            label = { Text(stringResource(R.string.my_apps_diagnosis_paste_label)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                        )
                    }
                    item {
                        Button(
                            onClick = { viewModel.submitPastedReport() },
                            enabled = uiState.pastedReportText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.my_apps_diagnosis_analyze_pasted))
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { viewModel.cancelDiagnosis() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.my_apps_diagnosis_cancel))
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            // النتيجة النهائية.
            uiState.latestReport?.let { report ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_result_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(report.toSummaryAr(), style = MaterialTheme.typography.bodyMedium)
                            if (report.analysisAr.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.my_apps_diagnosis_analysis_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(report.analysisAr, style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = { viewModel.dismissReport() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.my_apps_diagnosis_new_diagnosis))
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    // حوار الموافقة على أخذ تقرير الأخطاء (120 ثانية ثم يُعتبر رفضاً).
    val pending = uiState.pendingConfirmationReport
    if (uiState.phase == DiagnosisPhase.AWAITING_CONSENT && pending != null) {
        AlertDialog(
            onDismissRequest = { viewModel.answerBugReportConfirmation(false) },
            title = { Text(stringResource(R.string.my_apps_diagnosis_consent_title)) },
            text = {
                Text(
                    pending.toSummaryAr() + "\n\n" +
                        stringResource(R.string.my_apps_diagnosis_consent_body)
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.answerBugReportConfirmation(true) }) {
                    Text(stringResource(R.string.my_apps_diagnosis_consent_approve))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.answerBugReportConfirmation(false) }) {
                    Text(stringResource(R.string.my_apps_diagnosis_consent_decline))
                }
            }
        )
    }
}
