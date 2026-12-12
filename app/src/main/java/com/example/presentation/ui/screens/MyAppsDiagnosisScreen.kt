package com.example.presentation.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Surface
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
import com.example.presentation.viewmodel.DiagnosisReport
import com.example.presentation.viewmodel.FirstAidStep
import com.example.presentation.viewmodel.MyAppsDiagnosisConfig
import com.example.presentation.viewmodel.MyAppsDiagnosisViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
                title = {
                    Column {
                        Text(stringResource(R.string.my_apps_diagnosis_title), fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.my_apps_diagnosis_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            // زر بدء التشخيص ثابت ظاهر، لا بعد قائمة التطبيقات الطويلة.
            if (uiState.phase == DiagnosisPhase.IDLE || uiState.phase == DiagnosisPhase.DONE) {
                Surface(shadowElevation = 8.dp) {
                    Button(
                        onClick = { viewModel.startDiagnosis() },
                        enabled = uiState.accessibilityEnabled &&
                            (uiState.selectedPackage != null || uiState.packageInput.isNotBlank()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("diagnosis_start")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.my_apps_diagnosis_start))
                    }
                }
            }
        }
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
                        Spacer(Modifier.height(4.dp))
                        Text(
                            // v1.0.13 (232/ر-8): عدّاد تشخيصات اليوم من
                            // سجل استخدام الذكاء الاصطناعي — يُعاد عند
                            // منتصف الليل.
                            text = stringResource(R.string.my_apps_diagnosis_today_count, uiState.diagnosesToday),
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
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_a11y_steps),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.openAccessibilitySettings() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.my_apps_diagnosis_open_a11y_settings))
                            }
                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = { viewModel.refreshAccessibilityState() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.my_apps_diagnosis_refresh_a11y))
                            }
                        }
                    }
                }
            }

            // بطاقة الصمت (ر-6): الخدمة مفعّلة لكن لا تصل بيانات منذ N ثانية.
            uiState.silenceWarningAr?.let { warning ->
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
                                    text = stringResource(R.string.my_apps_diagnosis_silence_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(warning, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_silence_step1),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_silence_step2),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_silence_step3),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { viewModel.recheckDataFlow() }) {
                                Text(stringResource(R.string.my_apps_diagnosis_silence_recheck))
                            }
                        }
                    }
                }
            }

            when (uiState.phase) {
                DiagnosisPhase.IDLE, DiagnosisPhase.DONE -> {
                    item {
                        Text(
                            text = stringResource(R.string.my_apps_diagnosis_choose_app),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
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
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    if (uiState.filteredApps.isEmpty()) {
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        text = stringResource(R.string.my_apps_diagnosis_no_apps_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = stringResource(R.string.my_apps_diagnosis_no_apps_body),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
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
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    text = stringResource(R.string.my_apps_diagnosis_how_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(stringResource(R.string.my_apps_diagnosis_how_step1), style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(R.string.my_apps_diagnosis_how_step2), style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(R.string.my_apps_diagnosis_how_step3), style = MaterialTheme.typography.bodyMedium)
                            }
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

            // الإسعافات الأولى (ر-4، جولة إصلاح v1.0.11 الثانية — D2):
            // تظهر من التقرير الأولي (pendingConfirmationReport) أثناء
            // الموافقة وأخذ التقرير والانتظار والتحليل — أي قبل تحليل
            // Gemini — ومن التقرير النهائي (latestReport) بعده. كان
            // التعليق القديم يدّعي «قبل تحليل Gemini» بينما البطاقة
            // كانت داخل latestReport وحده، فلا تظهر قبل اكتمال Gemini
            // أبداً في مسار الموافقة؛ الآن الادعاء صحيح.
            val firstAidReport = uiState.latestReport ?: uiState.pendingConfirmationReport
            if (firstAidReport != null && firstAidReport.needsBugReport) {
                item {
                    FirstAidCard(report = firstAidReport, viewModel = viewModel)
                    Spacer(Modifier.height(16.dp))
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
                Column {
                    Text(
                        pending.toSummaryAr() + "\n\n" +
                            stringResource(R.string.my_apps_diagnosis_consent_body)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.answerBugReportConfirmation(true) }) {
                    Text(stringResource(R.string.my_apps_diagnosis_consent_approve))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.declineReportAndDiagnoseWithoutIt() }) {
                    Text(stringResource(R.string.my_apps_diagnosis_consent_without_report))
                }
            }
        )
    }
}

/**
 * بطاقة «الإسعافات الأولى» (v1.0.11 ر-4): خطوات مرتبة من الأرخص للأغلى،
 * كل خطوة تفتح شاشة نظام يفعلها المستخدم بنفسه. مسح البيانات آخر خطوة
 * ومعه تحذير صريح. زر «أعد التشخيص» يعيد المراقبة بعد تجربة الخطوات.
 */
@Composable
private fun FirstAidCard(
    report: DiagnosisReport,
    viewModel: MyAppsDiagnosisViewModel
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val targetPackage = report.target.packageName
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = stringResource(R.string.my_apps_diagnosis_first_aid_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.my_apps_diagnosis_first_aid_subtitle),
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            FirstAidStep.ORDERED.forEachIndexed { index, step ->
                val done = step in uiState.firstAidCompletedSteps
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = done,
                        onCheckedChange = { checked ->
                            if (checked) viewModel.markFirstAidStepDone(step)
                            else viewModel.unmarkFirstAidStep(step)
                        }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "${index + 1}. ${step.labelAr}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(step.detailAr, style = MaterialTheme.typography.bodySmall)
                        if (step.isLastResort) {
                            Text(
                                text = stringResource(R.string.my_apps_diagnosis_first_aid_last_resort),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            when (step) {
                                FirstAidStep.FORCE_STOP,
                                FirstAidStep.CLEAR_CACHE,
                                FirstAidStep.CLEAR_DATA ->
                                    viewModel.openTargetAppSettings(targetPackage)
                                FirstAidStep.UPDATE_APP ->
                                    viewModel.openPlayStorePage(targetPackage)
                                FirstAidStep.UPDATE_WEBVIEW ->
                                    viewModel.openPlayStorePage("com.google.android.webview")
                                FirstAidStep.FREE_SPACE ->
                                    viewModel.openStorageSettings()
                            }
                        }
                    ) {
                        Text(stringResource(R.string.my_apps_diagnosis_first_aid_open))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { viewModel.retryDiagnosisAfterFirstAid() },
                enabled = uiState.phase == DiagnosisPhase.IDLE || uiState.phase == DiagnosisPhase.DONE,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.my_apps_diagnosis_first_aid_retry))
            }
        }
    }
}
