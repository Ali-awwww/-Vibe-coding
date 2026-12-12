package com.example.presentation.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.di.DependencyProvider
import com.example.domain.validation.ValidationCategory
import com.example.presentation.ui.screens.validation.CrashSandboxTab
import com.example.presentation.ui.screens.validation.ValidationMatrixTab
import com.example.presentation.ui.screens.validation.ValidationReportTab
import com.example.presentation.ui.screens.validation.VibeSandboxTab
import com.example.presentation.viewmodel.TeamValidationUiState
import com.example.presentation.viewmodel.TeamValidationViewModel
import com.example.presentation.viewmodel.ValidationTab

@Composable
fun TeamValidationCenterScreen(
    navController: NavController
) {
    val context = LocalContext.current
    val viewModel: TeamValidationViewModel = viewModel {
        DependencyProvider.provideTeamValidationViewModel(context)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val reportExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { destination ->
        if (destination != null) viewModel.exportMarkdownReport(context, destination)
    }

    TeamValidationContent(
        uiState = uiState,
        onBack = { navController.popBackStack() },
        onSelectTab = viewModel::selectTab,
        onRunAll = viewModel::runAllMatrixTests,
        onCancel = viewModel::cancelMatrixTests,
        onExportReport = { reportExportLauncher.launch("team-validation-report.md") },
        onDismissMessage = viewModel::dismissMessage,
        onFilterCategory = viewModel::filterCategory,
        onToggleExpandTest = viewModel::toggleExpandTest,
        onRunSingleTest = viewModel::runSingleTest,
        onRunVibeSandbox = viewModel::runVibeSandbox,
        onRunCrashSandbox = viewModel::runCrashSandbox
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamValidationContent(
    uiState: TeamValidationUiState,
    onBack: () -> Unit,
    onSelectTab: (ValidationTab) -> Unit,
    onRunAll: () -> Unit,
    onCancel: () -> Unit,
    onExportReport: () -> Unit,
    onDismissMessage: () -> Unit,
    onFilterCategory: (ValidationCategory?) -> Unit,
    onToggleExpandTest: (Int) -> Unit,
    onRunSingleTest: (Int) -> Unit,
    onRunVibeSandbox: () -> Unit,
    onRunCrashSandbox: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.exportSuccessMessage) {
        uiState.exportSuccessMessage?.let {
            snackbarHostState.showSnackbar(it)
            onDismissMessage()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            onDismissMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "فحص الفريق",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "تأكد أن فريقك يعمل كما يجب",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("validation_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (uiState.matrixProgress.isRunning) {
                                onCancel()
                            } else {
                                onRunAll()
                            }
                        },
                        modifier = Modifier.testTag("top_bar_run_validation")
                    ) {
                        Icon(
                            imageVector = if (uiState.matrixProgress.isRunning) {
                                Icons.Default.StopCircle
                            } else {
                                Icons.Default.PlayCircle
                            },
                            contentDescription = if (uiState.matrixProgress.isRunning) {
                                "إيقاف الفحص"
                            } else {
                                "تشغيل كل الفحوص"
                            }
                        )
                    }
                    IconButton(
                        onClick = onExportReport,
                        enabled = uiState.summaryReport != null && !uiState.isExporting,
                        modifier = Modifier.testTag("top_bar_export_report")
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = "حفظ التقرير")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryScrollableTabRow(
                selectedTabIndex = uiState.selectedTab.ordinal,
                edgePadding = 16.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                ValidationTab.entries.forEach { tab ->
                    Tab(
                        selected = uiState.selectedTab == tab,
                        onClick = { onSelectTab(tab) },
                        text = {
                            Text(
                                text = tab.simpleLabel(),
                                fontWeight = if (uiState.selectedTab == tab) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        icon = {
                            when (tab) {
                                ValidationTab.MATRIX_20 -> Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                ValidationTab.VIBE_SANDBOX -> Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                                ValidationTab.CRASH_SANDBOX -> Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                                ValidationTab.REPORT -> Icon(Icons.Default.Assessment, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    )
                }
            }

            when (uiState.selectedTab) {
                ValidationTab.MATRIX_20 -> ValidationMatrixTab(
                    uiState = uiState,
                    onRunAll = onRunAll,
                    onCancel = onCancel,
                    onFilterCategory = onFilterCategory,
                    onToggleExpandTest = onToggleExpandTest,
                    onRunSingleTest = onRunSingleTest
                )
                ValidationTab.VIBE_SANDBOX -> VibeSandboxTab(
                    uiState = uiState,
                    onRun = onRunVibeSandbox
                )
                ValidationTab.CRASH_SANDBOX -> CrashSandboxTab(
                    uiState = uiState,
                    onRun = onRunCrashSandbox
                )
                ValidationTab.REPORT -> ValidationReportTab(
                    uiState = uiState,
                    onExportReport = onExportReport
                )
            }
        }
    }
}

private fun ValidationTab.simpleLabel(): String = when (this) {
    ValidationTab.MATRIX_20 -> "الفحوص"
    ValidationTab.VIBE_SANDBOX -> "تجربة البناء"
    ValidationTab.CRASH_SANDBOX -> "تجربة الأعطال"
    ValidationTab.REPORT -> "التقرير"
}
