package com.example.presentation.ui.screens.quality

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.domain.model.quality.*
import com.example.presentation.navigation.Screen
import com.example.presentation.viewmodel.ProductQualityCenterViewModel
import com.example.presentation.viewmodel.QualityCenterTab
import com.example.ui.components.EngCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.JetBrainsMono
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductQualityCenterScreen(
    navController: NavController,
    viewModel: ProductQualityCenterViewModel
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(uiState.feedbackMessage) {
        uiState.feedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissFeedbackMessage()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissFeedbackMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "جاهزية النشر",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "هل تطبيقك جاهز للنشر؟",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.popBackStack() },
                        modifier = Modifier.testTag("quality_center_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.runAuditScan() },
                        enabled = !uiState.isScanning,
                        modifier = Modifier.testTag("run_quality_audit_button")
                    ) {
                        Icon(Icons.Default.PlayCircle, contentDescription = "أعد الفحص")
                    }
                    IconButton(
                        onClick = { viewModel.exportAcceptanceReport(context) },
                        modifier = Modifier.testTag("export_acceptance_report_button")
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
            // Tabs
            PrimaryTabRow(
                selectedTabIndex = uiState.activeTab.ordinal,
                modifier = Modifier.fillMaxWidth()
            ) {
                QualityCenterTab.values().forEach { tab ->
                    Tab(
                        selected = uiState.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = {
                            Text(
                                text = tab.labelAr,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (uiState.activeTab == tab) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        modifier = Modifier.testTag("tab_${tab.name.lowercase()}")
                    )
                }
            }

            if (uiState.isScanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            val assessment = uiState.assessment
            if (assessment == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                when (uiState.activeTab) {
                    QualityCenterTab.OVERVIEW_GATE -> OverviewGateTabContent(
                        assessment = assessment,
                        isScanning = uiState.isScanning,
                        onRunAudit = { viewModel.runAuditScan() },
                        onInspectScreen = { screenId ->
                            val screen = assessment.screenAudits.find { it.screenId == screenId }
                            viewModel.inspectScreen(screen)
                        }
                    )
                    QualityCenterTab.SCREENS_MATRIX -> ScreensMatrixTabContent(
                        screenAudits = assessment.screenAudits,
                        selectedModule = uiState.selectedModuleFilter,
                        selectedStatus = uiState.selectedStatusFilter,
                        searchQuery = uiState.searchQuery,
                        onModuleSelected = { viewModel.setModuleFilter(it) },
                        onStatusSelected = { viewModel.setStatusFilter(it) },
                        onSearchChanged = { viewModel.setSearchQuery(it) },
                        onScreenClicked = { viewModel.inspectScreen(it) }
                    )
                    QualityCenterTab.BLOCKERS_INTEGRATIONS -> BlockersIntegrationsTabContent(
                        assessment = assessment
                    )
                    QualityCenterTab.AUDIT_REPORT -> AuditReportTabContent(
                        markdown = assessment.auditSummaryMarkdown,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("تقرير الجاهزية", assessment.auditSummaryMarkdown)
                            clipboard.setPrimaryClip(clip)
                        },
                        onExport = { viewModel.exportAcceptanceReport(context) }
                    )
                }
            }
        }
    }

    // Inspection Dialog
    uiState.selectedScreenForInspection?.let { record ->
        ScreenQualityInspectorDialog(
            record = record,
            onDismiss = { viewModel.inspectScreen(null) },
            onLaunchScreen = { routeClass ->
                val message = navigateToInspectedScreen(navController, routeClass)
                if (message != null) {
                    coroutineScope.launch { snackbarHostState.showSnackbar(message) }
                }
            }
        )
    }
}

/**
 * يفتح الشاشة المفحوصة إن كانت وجهتها معروفة ومباشرة فقط.
 * عند وجهة غير معروفة لا يتنقل تخميناً إلى شاشة قريبة، بل يعيد رسالة للعرض.
 * يعيد null عند نجاح التنقل، ونص الرسالة عند عدمه.
 */
private fun navigateToInspectedScreen(navController: NavController, routeClass: String): String? {
    return try {
        when {
            routeClass.contains("ProductQualityCenter") -> "أنت في هذه الشاشة الآن"
            routeClass.contains("Login") -> { navController.navigate(Screen.Login); null }
            routeClass.contains("Dashboard") -> { navController.navigate(Screen.Dashboard); null }
            routeClass.contains("Projects") -> { navController.navigate(Screen.Projects); null }
            routeClass.contains("Crashes") -> { navController.navigate(Screen.Crashes()); null }
            routeClass.contains("Issues") -> { navController.navigate(Screen.Issues()); null }
            routeClass.contains("Analytics") -> { navController.navigate(Screen.Analytics()); null }
            routeClass.contains("LiveTesting") -> { navController.navigate(Screen.LiveTesting); null }
            routeClass.contains("AIModels") -> { navController.navigate(Screen.AIModels); null }
            routeClass.contains("VibeStudio") -> { navController.navigate(Screen.VibeStudio()); null }
            routeClass.contains("DevDebugCenter") -> { navController.navigate(Screen.DevDebugCenter()); null }
            routeClass.contains("TeamValidation") -> { navController.navigate(Screen.TeamValidation); null }
            routeClass.contains("ModelTeams") -> { navController.navigate(Screen.ModelTeams); null }
            routeClass.contains("Settings") -> { navController.navigate(Screen.Settings); null }
            routeClass.contains("CrashWatcher") -> { navController.navigate(Screen.CrashWatcher); null }
            routeClass.contains("MyAppsDiagnosis") -> { navController.navigate(Screen.MyAppsDiagnosis); null }
            routeClass.contains("AppBuilder") -> { navController.navigate(Screen.AppBuilder); null }
            // شاشات تحتاج بيانات محددة (عطل بعينه، فريق بعينه…) أو وجهات غير
            // معروفة: لا معاينة مباشرة لها، ولا نخمّن وجهة بديلة.
            else -> "لا معاينة لهذه الشاشة بعد"
        }
    } catch (_: Exception) {
        "لا معاينة لهذه الشاشة بعد"
    }
}

@Composable
private fun OverviewGateTabContent(
    assessment: QualityGateAssessment,
    isScanning: Boolean,
    onRunAudit: () -> Unit,
    onInspectScreen: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            // Main Verdict Card
            EngCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        when (assessment.verdict) {
                            GateVerdictStatus.PRODUCTION_READY -> Color(0xFF238636)
                            GateVerdictStatus.BLOCKED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.tertiary
                        },
                        RoundedCornerShape(8.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = when (assessment.verdict) {
                                    GateVerdictStatus.PRODUCTION_READY -> Icons.Default.CheckCircle
                                    GateVerdictStatus.BLOCKED -> Icons.Default.Cancel
                                    else -> Icons.Default.Warning
                                },
                                contentDescription = null,
                                tint = when (assessment.verdict) {
                                    GateVerdictStatus.PRODUCTION_READY -> Color(0xFF3FB950)
                                    GateVerdictStatus.BLOCKED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.tertiary
                                },
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = assessment.verdict.labelAr,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "جاهز بنسبة ${assessment.overallCompletionPercentage.toInt()}%",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                fontFamily = JetBrainsMono
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { assessment.overallCompletionPercentage / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = Color(0xFF3FB950),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )

                    Text(
                        text = when (assessment.verdict) {
                            GateVerdictStatus.PRODUCTION_READY ->
                                "فحصنا شاشات التطبيق الـ ${assessment.totalScreens} ولم نجد ما يمنع النشر."
                            GateVerdictStatus.BLOCKED ->
                                "فحصنا شاشات التطبيق الـ ${assessment.totalScreens} ووجدنا ${assessment.criticalBlockersCount} مانعاً يجب إصلاحه قبل النشر. انظر تبويب «الموانع»."
                            else ->
                                "فحصنا شاشات التطبيق الـ ${assessment.totalScreens}. النشر ممكن، لكن راجع الملاحظات أولاً."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onRunAudit,
                        enabled = !isScanning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rerun_quality_audit_button")
                    ) {
                        Text(if (isScanning) "جارٍ الفحص..." else "أعد الفحص الآن")
                    }
                }
            }
        }

        item {
            // Metrics Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    title = "شاشات مفحوصة",
                    value = "${assessment.totalScreens}",
                    icon = Icons.Default.GridView,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "جاهزة للنشر",
                    value = "${assessment.productionReadyScreens}",
                    icon = Icons.Default.Verified,
                    color = Color(0xFF3FB950),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "موانع النشر",
                    value = "${assessment.criticalBlockersCount}",
                    icon = Icons.Default.Block,
                    color = if (assessment.criticalBlockersCount > 0) MaterialTheme.colorScheme.error else Color(0xFF3FB950),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "اختبارات ناجحة",
                    value = "${assessment.e2eTestsPassedCount}/${assessment.e2eTestsTotalCount}",
                    icon = Icons.Default.FactCheck,
                    color = Color(0xFF3FB950),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            SectionHeader(title = "شروط النشر")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReleaseConditionItem(
                    title = "لا شاشات أساسية مفقودة",
                    passed = assessment.screenAudits.none { it.status == ScreenCompletionStatus.NOT_STARTED }
                )
                ReleaseConditionItem(
                    title = "التنقل بين الشاشات سليم",
                    passed = assessment.screenAudits.all { it.evaluations[CompletionCriterion.HAS_VALID_NAVIGATION]?.isSatisfied == true }
                )
                ReleaseConditionItem(
                    title = "لا أزرار شكلية أو وهمية",
                    passed = assessment.screenAudits.all { it.evaluations[CompletionCriterion.HAS_REAL_OPERATIONS]?.isSatisfied == true }
                )
                ReleaseConditionItem(
                    title = "لا ثغرات ولا تسريب مفاتيح",
                    passed = assessment.securityAuditPassed
                )
                ReleaseConditionItem(
                    title = "نجاح كل الاختبارات (${assessment.e2eTestsPassedCount}/${assessment.e2eTestsTotalCount})",
                    passed = assessment.e2eTestsTotalCount > 0 &&
                        assessment.e2eTestsPassedCount == assessment.e2eTestsTotalCount
                )
                ReleaseConditionItem(
                    title = "التصميم متسق في الشاشات",
                    passed = assessment.designAuditPassed
                )
            }
        }
    }
}

@Composable
private fun ScreensMatrixTabContent(
    screenAudits: List<ScreenAuditRecord>,
    selectedModule: ScreenModule?,
    selectedStatus: ScreenCompletionStatus?,
    searchQuery: String,
    onModuleSelected: (ScreenModule?) -> Unit,
    onStatusSelected: (ScreenCompletionStatus?) -> Unit,
    onSearchChanged: (String) -> Unit,
    onScreenClicked: (ScreenAuditRecord) -> Unit
) {
    val filteredScreens = remember(screenAudits, selectedModule, selectedStatus, searchQuery) {
        screenAudits.filter { screen ->
            val matchModule = selectedModule == null || screen.module == selectedModule
            val matchStatus = selectedStatus == null || screen.status == selectedStatus
            val matchSearch = searchQuery.isBlank() ||
                    screen.screenName.contains(searchQuery, ignoreCase = true) ||
                    screen.screenNameAr.contains(searchQuery, ignoreCase = true) ||
                    screen.routeClass.contains(searchQuery, ignoreCase = true)
            matchModule && matchStatus && matchSearch
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            // Search field
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("screen_search_field"),
                placeholder = { Text("ابحث عن شاشة...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true
            )
        }

        item {
            // Module Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedModule == null,
                    onClick = { onModuleSelected(null) },
                    label = { Text("الكل (${screenAudits.size})") }
                )
                ScreenModule.values().forEach { module ->
                    val count = screenAudits.count { it.module == module }
                    FilterChip(
                        selected = selectedModule == module,
                        onClick = { onModuleSelected(if (selectedModule == module) null else module) },
                        label = { Text("${module.titleAr} ($count)") }
                    )
                }
            }
        }

        item {
            // Status Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedStatus == null,
                    onClick = { onStatusSelected(null) },
                    label = { Text("كل الحالات") }
                )
                listOf(
                    ScreenCompletionStatus.PRODUCTION_READY,
                    ScreenCompletionStatus.VERIFIED,
                    ScreenCompletionStatus.UI_IN_PROGRESS,
                    ScreenCompletionStatus.BLOCKED
                ).forEach { status ->
                    val count = screenAudits.count { it.status == status }
                    if (count > 0) {
                        FilterChip(
                            selected = selectedStatus == status,
                            onClick = { onStatusSelected(if (selectedStatus == status) null else status) },
                            label = { Text("${status.labelAr} ($count)") }
                        )
                    }
                }
            }
        }

        items(filteredScreens) { screen ->
            ScreenAuditCard(screen = screen, onClick = { onScreenClicked(screen) })
        }
    }
}

@Composable
private fun ScreenAuditCard(
    screen: ScreenAuditRecord,
    onClick: () -> Unit
) {
    EngCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("screen_card_${screen.screenId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = screen.screenNameAr,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    color = when (screen.status) {
                        ScreenCompletionStatus.PRODUCTION_READY -> Color(0xFF238636).copy(alpha = 0.2f)
                        ScreenCompletionStatus.VERIFIED -> Color(0xFF1F6FEB).copy(alpha = 0.2f)
                        ScreenCompletionStatus.FAILED, ScreenCompletionStatus.BLOCKED -> MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                        else -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = screen.status.labelAr,
                        color = when (screen.status) {
                            ScreenCompletionStatus.PRODUCTION_READY -> Color(0xFF3FB950)
                            ScreenCompletionStatus.VERIFIED -> Color(0xFF58A6FF)
                            ScreenCompletionStatus.FAILED, ScreenCompletionStatus.BLOCKED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.tertiary
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = screen.module.titleAr,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Text(
                    text = "أنجزت ${screen.satisfiedApplicableCriteria} من ${screen.totalApplicableCriteria} (${screen.completionRate.toInt()}%)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMono
                )
            }

            Text(
                text = "اضغط لعرض تفاصيل فحصها",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BlockersIntegrationsTabContent(
    assessment: QualityGateAssessment
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(title = "خدمات الربط")
            Spacer(Modifier.height(8.dp))
            Text(
                text = "هذه الشاشة لا تفحص اتصال الخدمات بنفسها؛ تحقق من كل خدمة في شاشة ربط الخدمات قبل النشر.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IntegrationStatusItem(
                    name = "Sentry",
                    type = "جمع أعطال التطبيق",
                    status = "غير مفحوصة هنا",
                    isWorking = false
                )
                IntegrationStatusItem(
                    name = "Bugsnag",
                    type = "جمع أعطال التطبيق",
                    status = "غير مفحوصة هنا",
                    isWorking = false
                )
                IntegrationStatusItem(
                    name = "GitHub",
                    type = "قراءة كود تطبيقاتك",
                    status = "غير مفحوصة هنا",
                    isWorking = false
                )
                IntegrationStatusItem(
                    name = "نماذج الذكاء المجانية",
                    type = "تحليل الأعطال واقتراح الإصلاح",
                    status = "غير مفحوصة هنا",
                    isWorking = false
                )
                IntegrationStatusItem(
                    name = "حسابك على السحابة",
                    type = "تسجيل الدخول وحماية بياناتك",
                    status = "غير مفحوصة هنا",
                    isWorking = false
                )
                IntegrationStatusItem(
                    name = "حفظ البيانات على الجهاز",
                    type = "بياناتك تبقى محفوظة على هاتفك",
                    status = "غير مفحوصة هنا",
                    isWorking = false
                )
            }
        }

        item {
            SectionHeader(title = "سلامة التنقل")
            Spacer(Modifier.height(8.dp))
            EngCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("شاشات يمكن الوصول إليها", fontWeight = FontWeight.SemiBold)
                        Text("${assessment.routesTestedCount} شاشة", color = Color(0xFF3FB950))
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الرجوع من كل شاشة", fontWeight = FontWeight.SemiBold)
                        Text(
                            "لا يُفحص تلقائياً — جرّبه يدوياً",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val brokenRoutes = assessment.screenAudits.count {
                            it.evaluations[CompletionCriterion.HAS_VALID_NAVIGATION]?.isSatisfied != true
                        }
                        Text("شاشات لم تجتز فحص التنقل", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (brokenRoutes == 0) "لا شيء في هذا الفحص" else "$brokenRoutes شاشة",
                            color = if (brokenRoutes == 0) Color(0xFF3FB950)
                            else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditReportTabContent(
    markdown: String,
    onCopy: () -> Unit,
    onExport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onExport,
                modifier = Modifier
                    .weight(1f)
                    .testTag("export_report_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("حفظ التقرير")
            }

            OutlinedButton(
                onClick = onCopy,
                modifier = Modifier
                    .weight(1f)
                    .testTag("copy_report_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("نسخ التقرير")
            }
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                item {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = markdown,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMono
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono, color = color)
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun ReleaseConditionItem(
    title: String,
    passed: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (passed) Icons.Default.CheckCircle else Icons.Default.Cancel,
                contentDescription = null,
                tint = if (passed) Color(0xFF3FB950) else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Surface(
                color = if (passed) Color(0xFF238636).copy(alpha = 0.2f) else MaterialTheme.colorScheme.error.copy(alpha = 0.2f),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = if (passed) "سليم" else "يحتاج إصلاحاً",
                    color = if (passed) Color(0xFF3FB950) else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun IntegrationStatusItem(
    name: String,
    type: String,
    status: String,
    isWorking: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                Text(type, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(
                color = if (isWorking) Color(0xFF238636).copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = status,
                    color = if (isWorking) Color(0xFF3FB950) else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMono,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}
