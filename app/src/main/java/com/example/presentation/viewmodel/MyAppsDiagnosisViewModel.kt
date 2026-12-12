package com.example.presentation.viewmodel

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AIUsageLog
import com.example.domain.model.CrashReport
import com.example.domain.model.IntegrationType
import com.example.domain.model.Severity
import com.example.domain.repository.AIModelRepository
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CrashRepository
import com.example.domain.repository.GeminiDailyQuotaExceededException
import com.example.domain.model.AITaskType
import com.example.service.MyAppsDiagnosisAccessibilityService
import com.example.util.bugreport.BugReportDriver
import com.example.util.bugreport.BugReportInbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.zip.ZipInputStream

private const val TAG = "MyAppsDiagnosisViewModel"

/** أقصى ما يُقرأ من ملف zip المشارَك (تقرير الأخطاء الكامل عشرات الميغابايت). */
private const val MAX_ZIP_TEXT_CHARS = 2_000_000

enum class DiagnosisPhase {
    IDLE,
    RUNNING,
    /** بانتظار إجابة المستخدم في حوار تأكيد تقرير الأخطاء. */
    AWAITING_CONSENT,
    TAKING_BUG_REPORT,
    WAITING_FOR_SHARED_REPORT,
    ANALYZING,
    DONE
}

data class MyAppsDiagnosisUiState(
    val allApps: List<MonitoredAppItem> = emptyList(),
    val searchQuery: String = "",
    val selectedPackage: String? = null,
    val packageInput: String = "",
    val watchDurationMs: Long = MyAppsDiagnosisConfig.DEFAULT_WATCH_MS,
    val phase: DiagnosisPhase = DiagnosisPhase.IDLE,
    val progressText: String? = null,
    val elapsedSeconds: Int = 0,
    val latestReport: DiagnosisReport? = null,
    /** تقرير بانتظار تأكيد أخذ تقرير الأخطاء (يُعرض في الحوار). */
    val pendingConfirmationReport: DiagnosisReport? = null,
    val statusMessage: String? = null,
    val accessibilityEnabled: Boolean = false,
    val pastedReportText: String = "",
    /** خطوات الإسعافات الأولى التي أكّد المستخدم إتمامها (v1.0.11 ر-4). */
    val firstAidCompletedSteps: Set<FirstAidStep> = emptySet(),
    /** الحزمة التي تنتمي إليها [firstAidCompletedSteps] (v1.0.13 —
     * D10/372: خطوات تطبيق لا تُنسخ إلى تقرير تطبيق آخر). */
    val firstAidStepsPackage: String? = null,
    /**
     * تحذير الصمت (v1.0.11 ر-6): نص البطاقة إن مضت 60 ثانية بلا قراءة
     * صالحة أثناء المراقبة رغم تفعيل الخدمة؛ null إن كانت البيانات تصل.
     */
    val silenceWarningAr: String? = null,
    /** ثواني الصمت الحالية (بلا قراءة صالحة) أثناء المراقبة. */
    val silenceSeconds: Int = 0,
    /**
     * عدد تشخيصات اليوم الناجحة (232/ر-8 — v1.0.13): من سجل استخدام
     * الذكاء الاصطناعي (AIUsageLog) لا من عدّاد جديد — يُعاد عند
     * منتصف الليل المحلي. 0 قبل تحميل السجل أو بلا مستخدم مسجَّل.
     */
    val diagnosesToday: Int = 0
) {
    val filteredApps: List<MonitoredAppItem>
        get() = allApps.filter { app ->
            val q = searchQuery.trim().lowercase()
            q.isEmpty() ||
                app.appName.lowercase().contains(q) ||
                app.packageName.lowercase().contains(q)
        }

    val selectedApp: MonitoredAppItem?
        get() = allApps.firstOrNull { it.packageName == selectedPackage }
}

/**
 * ثواني الصمت بعد [blankStreak] قراءة متتالية بلا حزمة أمامية مقروءة
 * (D9): تُعاد من العدّاد عند كل قراءة، فتنمو مع استمرار الصمت بدل
 * تجمّدها عند 60. خالصة لتُختبر على JVM مباشرة.
 */
internal fun silenceSecondsFor(blankStreak: Int): Int =
    (blankStreak * MyAppsDiagnosisConfig.POLL_INTERVAL_MS / 1000L).toInt()

/** نص بطاقة الصمت بعد [seconds] ثانية (D9: يُبنى من العدّاد الحالي). */
internal fun silenceWarningAr(seconds: Int): String =
    "المراقبة مفعّلة منذ $seconds ثانية لكنها لا ترى التطبيق المفتوح."

/**
 * عدد تشخيصات اليوم من سجل استخدام الذكاء الاصطناعي (232/ر-8 —
 * v1.0.13): سجلات مهمة ROOT_CAUSE_DIAGNOSIS الناجحة منذ بداية اليوم
 * المحلي (منتصف الليل). خالصة لتُختبر على JVM مباشرة.
 * قيد موثّق: السجل يُقرأ عبر getRecentUsageLogs (آخر 100 سجل) —
 * فيوم بأكثر من 100 استدعاء ذكاء اصطناعي يُقلَّل عدّه؛ عملياً
 * مستحيل للتشخيصات، والعدّاد إعلامي لا رقابي. والمحاولات الفاشلة
 * (بلا تشخيص مسلَّم) لا تُحسب — العدّاد عدّاد تشخيصات لا محاولات.
 */
internal fun diagnosesToday(logs: List<AIUsageLog>, nowMs: Long): Int {
    val calendar = java.util.Calendar.getInstance()
    calendar.timeInMillis = nowMs
    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
    calendar.set(java.util.Calendar.MINUTE, 0)
    calendar.set(java.util.Calendar.SECOND, 0)
    calendar.set(java.util.Calendar.MILLISECOND, 0)
    val startOfDayMs = calendar.timeInMillis
    return logs.count {
        it.taskType == AITaskType.ROOT_CAUSE_DIAGNOSIS && it.isSuccess && it.timestamp >= startOfDayMs
    }
}

/** يمسح بطاقة الصمت وعدّادها (D9) — عند عودة البيانات أو انتهاء التشخيص. */
internal fun MyAppsDiagnosisUiState.withoutSilence(): MyAppsDiagnosisUiState =
    copy(silenceWarningAr = null, silenceSeconds = 0)

/**
 * انتقال DONE عند اكتمال التشخيص (D9 + D10 + حارس سباق الإلغاء) —
 * خالص ليُختبر على JVM مباشرة:
 * - لا يُطبَّق إن كان الطور IDLE أصلاً: أي أن [cancelDiagnosis] سبق
 *   فأنهى التشخيص (أثناء AWAITING_CONSENT مثلاً)، فلا تستبدل حالة
 *   الإلغاء بشاشة DONE. هذا هو إغلاق السباق: التحديث نفسه ذري
 *   (MutableStateFlow.update) فيرى طور الإلغاء الذي ضبطه
 *   cancelDiagnosis متزامناً على الخيط نفسه، فيعيد الحالة كما هي.
 *   (أما complete(false) نفسه فلا سباق فيه: CompletableDeferred
 *   يُكمل مرة واحدة فقط، فالإجابة والإلغاء لا يستأنفان الانتظار مرتين.)
 * - يمسح بطاقة الصمت (D9): لا تبقى «لا تصل بيانات» على شاشة DONE.
 * - ينسخ خطوات الإسعافات المكتملة إلى التقرير النهائي (D10).
 */
/**
 * نطاق خطوات الإسعافات بهدف التشخيص (v1.0.13 — D10/372): خطوات
 * التطبيق السابق لا تُنسخ إلى تقرير تطبيق آخر. إعادة تشخيص الهدف
 * نفسه تُبقي الخطوات (زر «جرّبتها — أعد التشخيص»)؛ وهدف جديد يبدأ
 * بقائمة فارغة. خالصة لتُختبر على JVM مباشرة. النطاق يُطبَّق عند
 * بدء التشخيص (startDiagnosis) لا عند اختيار التطبيق — فاختيار
 * تطبيق ثم العودة إلى السابق قبل التشخيص لا يمحو خطواته.
 */
internal fun MyAppsDiagnosisUiState.withFirstAidScopedTo(targetPackage: String): MyAppsDiagnosisUiState =
    when {
        // خطوات بلا وسم (سُجلت قبل أي تشخيص) يعتمدها أول هدف يُشخَّص.
        firstAidStepsPackage == null -> copy(firstAidStepsPackage = targetPackage)
        firstAidStepsPackage == targetPackage -> this
        else -> copy(firstAidCompletedSteps = emptySet(), firstAidStepsPackage = targetPackage)
    }

/** الحزمة الحالية من وجهة نظر خطوات الإسعافات: هدف آخر تقرير، أو المختار، أو المدخول. */
internal fun MyAppsDiagnosisUiState.firstAidCurrentPackage(): String? =
    latestReport?.target?.packageName
        ?: pendingConfirmationReport?.target?.packageName
        ?: selectedPackage
        ?: packageInput.trim().takeIf { it.isNotBlank() }

internal fun MyAppsDiagnosisUiState.withDiagnosisDone(
    report: DiagnosisReport
): MyAppsDiagnosisUiState {
    if (phase == DiagnosisPhase.IDLE) return this
    return copy(
        phase = DiagnosisPhase.DONE,
        progressText = null,
        elapsedSeconds = 0,
        // D2 (جولة ثانية v1.0.11): التقرير النهائي حلّ محل التقرير
        // الأولي — امسح الأولي هنا فقط.
        latestReport = report.copy(firstAidCompletedSteps = firstAidCompletedSteps.toList()),
        pendingConfirmationReport = null,
        silenceWarningAr = null,
        silenceSeconds = 0
    )
}

/**
 * انتقال ما بعد الموافقة (D2 — جولة إصلاح ثانية v1.0.12): بعد انتهاء
 * انتظار askBugReportConfirmation لا يُعاد الطور إلى RUNNING إلا إن
 * كان ما زال AWAITING_CONSENT. فإلغاء التشخيص أثناء الانتظار يضبط
 * الطور IDLE متزامناً (في cancelDiagnosis)، وتحديث RUNNING غير
 * المشروط كان يعيد إحياءه، فيسمح لتحديث DONE المتأخر باستبدال حالة
 * الإلغاء — وكان الإصلاح يعمل في الإنتاج بترتيب إلغاء المهمة لا
 * ببنية الكود. هنا يغلق الحارس السباق بنيوياً: في مسار بلا مهمة
 * (الإلغاء لا يلغي كوروتين الانتظار) يبقى الطور IDLE ولا تقرير.
 * مسار المهلة (120 ثانية بلا إجابة) لا يتأثر: الطور ما زال
 * AWAITING_CONSENT فينتقل إلى RUNNING كالسابق. خالص ليُختبر على
 * JVM مباشرة.
 */
internal fun MyAppsDiagnosisUiState.withConsentResolved(): MyAppsDiagnosisUiState {
    if (phase != DiagnosisPhase.AWAITING_CONSENT) return this
    return copy(
        phase = DiagnosisPhase.RUNNING,
        progressText = "جارٍ أخذ تقرير الأخطاء…"
    )
}

class MyAppsDiagnosisViewModel(
    private val appContext: Context,
    private val crashRepository: CrashRepository,
    private val aiModelRepository: AIModelRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _state = MutableStateFlow(MyAppsDiagnosisUiState())
    val state: StateFlow<MyAppsDiagnosisUiState> = _state.asStateFlow()

    private var diagnosisJob: Job? = null
    private var confirmationDeferred: CompletableDeferred<Boolean>? = null
    private var usageLogsJob: Job? = null

    init {
        refreshAccessibilityState()
        loadInstalledApps()
        observeUsageLogs()
    }

    /**
     * يراقب سجل استخدام الذكاء الاصطناعي لعدّاد «تشخيصات اليوم»
     * (232/ر-8 — v1.0.13): كل سجل تشخيص ناجح جديد يرفع العدّاد
     * تلقائياً عبر التدفق. بلا مستخدم مسجَّل يبقى العدّاد 0؛ وتُعاد
     * المراقبة عند بدء كل تشخيص (startDiagnosis) في حال سجّل
     * المستخدم دخوله بعد إنشاء الشاشة.
     */
    private fun observeUsageLogs() {
        val userId = authRepository.getCurrentUserSync()?.id ?: return
        usageLogsJob?.cancel()
        usageLogsJob = viewModelScope.launch {
            aiModelRepository.getRecentUsageLogs(userId).collect { logs ->
                _state.update { it.copy(diagnosesToday = diagnosesToday(logs, System.currentTimeMillis())) }
            }
        }
    }

    /** هل خدمة إمكانية الوصول الخاصة بالتشخيص مفعّلة في النظام؟ */
    fun refreshAccessibilityState() {
        val component = android.content.ComponentName(
            appContext,
            MyAppsDiagnosisAccessibilityService::class.java
        ).flattenToString()
        val enabledServices = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val enabled = enabledServices.split(":").any { it == component } ||
            MyAppsDiagnosisAccessibilityService.instance != null
        _state.update { it.copy(accessibilityEnabled = enabled) }
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun loadInstalledApps() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val pm = appContext.packageManager
                val selfPackage = appContext.packageName
                val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolveInfos = pm.queryIntentActivities(
                    launcherIntent,
                    PackageManager.MATCH_ALL
                )
                val launcherPackages = resolveInfos.mapTo(HashSet()) {
                    it.activityInfo.packageName
                }
                val allPackages = pm.getInstalledPackages(0)
                val apps = allPackages.mapNotNull { packageInfo ->
                    val pkgName = packageInfo.packageName
                    if (pkgName == selfPackage) return@mapNotNull null
                    val isLauncher = launcherPackages.contains(pkgName)
                    val appInfo = packageInfo.applicationInfo
                    val isSystem = (appInfo?.flags?.and(android.content.pm.ApplicationInfo.FLAG_SYSTEM)) != 0
                    if (!isLauncher && isSystem) return@mapNotNull null
                    // applicationInfo قابل لأن يكون null — لا !! أبداً (درس الإصلاح العاجل v1.0.16).
                    val appName = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: pkgName
                    val versionName = packageInfo.versionName ?: "1.0"
                    MonitoredAppItem(
                        packageName = pkgName,
                        appName = appName,
                        versionName = versionName,
                        isSystemApp = isSystem,
                        isSelected = _state.value.selectedPackage == pkgName
                    )
                }.sortedBy { it.appName.lowercase(java.util.Locale.ROOT) }
                _state.update { it.copy(allApps = apps) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load installed apps", e)
                _state.update {
                    it.copy(statusMessage = "تعذّر تحميل قائمة التطبيقات: ${e.localizedMessage}")
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun selectApp(app: MonitoredAppItem) {
        _state.update { it.copy(selectedPackage = app.packageName, packageInput = "") }
    }

    fun updatePackageInput(input: String) {
        _state.update { it.copy(packageInput = input, selectedPackage = null) }
    }

    fun setWatchDuration(durationMs: Long) {
        _state.update { it.copy(watchDurationMs = durationMs) }
    }

    fun updatePastedReportText(text: String) {
        _state.update { it.copy(pastedReportText = text) }
    }

    fun startDiagnosis() {
        if (_state.value.phase == DiagnosisPhase.RUNNING ||
            _state.value.phase == DiagnosisPhase.AWAITING_CONSENT ||
            _state.value.phase == DiagnosisPhase.TAKING_BUG_REPORT ||
            _state.value.phase == DiagnosisPhase.WAITING_FOR_SHARED_REPORT ||
            _state.value.phase == DiagnosisPhase.ANALYZING
        ) return
        refreshAccessibilityState()
        if (!_state.value.accessibilityEnabled) {
            _state.update {
                it.copy(statusMessage = "فعّل خدمة إمكانية الوصول «تشخيص تطبيقاتي» أولاً من إعدادات النظام.")
            }
            return
        }
        val target = resolveTarget() ?: return
        observeUsageLogs()
        _state.update {
            // v1.0.13 (D10/372): نطاق خطوات الإسعافات بهدف التشخيص —
            // إعادة تشخيص الهدف نفسه تُبقي الخطوات (زر «جرّبتها —
            // أعد التشخيص»)، وهدف جديد يبدأ بقائمة فارغة فلا تُنسخ
            // خطوات التطبيق السابق إلى تقريره.
            it.withFirstAidScopedTo(target.packageName).copy(
                phase = DiagnosisPhase.RUNNING,
                progressText = "جارٍ فتح «${target.label}»…",
                elapsedSeconds = 0,
                latestReport = null,
                pendingConfirmationReport = null,
                statusMessage = null,
                silenceWarningAr = null,
                silenceSeconds = 0
            )
        }
        diagnosisJob = viewModelScope.launch {
            try {
                val watchMs = _state.value.watchDurationMs
                val startedAtMs = System.currentTimeMillis()
                val report = runWatch(target, watchMs, startedAtMs)
                if (report != null) {
                    // D9/D10 + حارس الإلغاء: الانتقال إلى DONE عبر
                    // withDiagnosisDone — يمسح الصمت، وينسخ خطوات
                    // الإسعافات إلى التقرير، ولا يُطبَّق إن أُلغي
                    // التشخيص أثناء الانتظار (الطور IDLE).
                    _state.update { it.withDiagnosisDone(report) }
                }
            } catch (e: CancellationException) {
                _state.update {
                    it.withoutSilence().copy(
                        phase = DiagnosisPhase.IDLE,
                        progressText = null,
                        statusMessage = "تم إلغاء التشخيص."
                    )
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Diagnosis failed", e)
                _state.update {
                    it.withoutSilence().copy(
                        phase = DiagnosisPhase.IDLE,
                        progressText = null,
                        statusMessage = "تعذّر إكمال التشخيص: ${e.localizedMessage}"
                    )
                }
            }
        }
    }

    /**
     * حلقة المراقبة كاملة: إطلاق → مراقبة → (عند الخروج/الانهيار) موافقة →
     * تقرير أخطاء → انتظار المشاركة → تحليل → حفظ. تعيد التقرير النهائي،
     * أو null إن أُلغي التشخيص أثناء الموافقة.
     */
    private suspend fun runWatch(
        target: DiagnosisTarget,
        watchMs: Long,
        startedAtMs: Long
    ): DiagnosisReport? {
        // الخدمة قد تكون مفعّلة في الإعدادات ولم تُربط بعد — نمهلها 5 ثوانٍ.
        var service = MyAppsDiagnosisAccessibilityService.instance
        repeat(10) {
            if (service != null) return@repeat
            delay(500L)
            service = MyAppsDiagnosisAccessibilityService.instance
        }
        val boundService = service
            ?: return DiagnosisReport(
                target = target,
                startedAtMs = startedAtMs,
                outcome = DiagnosisOutcome.CANCELLED,
                aliveMs = 0L,
                watchedMs = watchMs,
                noteAr = "خدمة إمكانية الوصول غير مفعّلة."
            )
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(target.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return DiagnosisReport(
                target = target,
                startedAtMs = startedAtMs,
                outcome = DiagnosisOutcome.LAUNCH_FAILED,
                aliveMs = 0L,
                watchedMs = watchMs,
                noteAr = "لا يمكن فتح التطبيق على هذا الهاتف."
            )
        runCatching { appContext.startActivity(launchIntent) }.onFailure {
            return DiagnosisReport(
                target = target,
                startedAtMs = startedAtMs,
                outcome = DiagnosisOutcome.LAUNCH_FAILED,
                aliveMs = 0L,
                watchedMs = watchMs,
                noteAr = "تعذّر فتح التطبيق: ${it.localizedMessage}"
            )
        }

        val machine = MyAppsDiagnosisStateMachine(
            targetPackage = target.packageName,
            watchDurationMs = watchMs,
            launchedAtMs = startedAtMs
        )
        var nullStreak = 0
        // v1.0.11 (ر-6): قراءات متتالية بلا حزمة أمامية مقروءة رغم وصول
        // اللقطة نفسها — الخدمة مفعّلة لكن لا تصل بيانات. قراءة عابرة
        // بلا حزمة طبيعية (نافذة انتقالية)؛ 60 ثانية متتالية ليست كذلك.
        var blankStreak = 0
        var silenceWarned = false
        var tick: MyAppsDiagnosisStateMachine.TickResult? = null
        while (true) {
            delay(MyAppsDiagnosisConfig.POLL_INTERVAL_MS)
            val nowMs = System.currentTimeMillis()
            val snapshot = boundService.captureCurrentScreen()
            if (snapshot == null) {
                // الخدمة انقطعت — بضع قراءات فارغة متتالية تُنهي التشخيص برسالة واضحة.
                if (++nullStreak > 6) {
                    return DiagnosisReport(
                        target = target,
                        startedAtMs = startedAtMs,
                        outcome = DiagnosisOutcome.CANCELLED,
                        aliveMs = tick?.aliveMs ?: 0L,
                        watchedMs = watchMs,
                        noteAr = "انقطعت خدمة إمكانية الوصول أثناء المراقبة."
                    )
                }
                continue
            }
            nullStreak = 0
            if (snapshot.foregroundPackage.isBlank()) {
                blankStreak++
                val silenceMs = blankStreak * MyAppsDiagnosisConfig.POLL_INTERVAL_MS
                if (silenceMs >= MyAppsDiagnosisConfig.SILENCE_WARNING_AFTER_MS) {
                    // D9: العدّاد يتحدّث مع استمرار الصمت — يُعاد حسابه
                    // من blankStreak عند كل قراءة، فلا يتجمد عند 60.
                    val seconds = silenceSecondsFor(blankStreak)
                    if (!silenceWarned || seconds != _state.value.silenceSeconds) {
                        silenceWarned = true
                        _state.update {
                            it.copy(
                                silenceSeconds = seconds,
                                silenceWarningAr = silenceWarningAr(seconds)
                            )
                        }
                    }
                }
            } else {
                blankStreak = 0
                if (silenceWarned) {
                    // عادت البيانات — أخفِ البطاقة.
                    silenceWarned = false
                    _state.update { it.withoutSilence() }
                }
            }
            tick = machine.onTick(
                foregroundPackage = snapshot.foregroundPackage,
                crashDialogVisible = snapshot.crashDialogVisible,
                anrDialogVisible = snapshot.anrDialogVisible,
                nowMs = nowMs
            )
            _state.update {
                it.copy(
                    elapsedSeconds = ((nowMs - startedAtMs) / 1000L).toInt(),
                    progressText = when (machine.currentState) {
                        MyAppsDiagnosisStateMachine.State.LAUNCHING -> "جارٍ فتح «${target.label}»…"
                        MyAppsDiagnosisStateMachine.State.WATCHING -> "«${target.label}» يعمل — نراقب…"
                        MyAppsDiagnosisStateMachine.State.FINISHED -> it.progressText
                    }
                )
            }
            if (machine.isFinished) break
        }

        val finish = tick?.finishReason
            ?: MyAppsDiagnosisStateMachine.FinishReason.ALIVE
        val outcome = when (finish) {
            MyAppsDiagnosisStateMachine.FinishReason.ALIVE -> DiagnosisOutcome.ALIVE
            MyAppsDiagnosisStateMachine.FinishReason.CRASHED -> DiagnosisOutcome.CRASHED
            MyAppsDiagnosisStateMachine.FinishReason.ANR -> DiagnosisOutcome.ANR
            MyAppsDiagnosisStateMachine.FinishReason.EXITED_UNEXPECTEDLY -> DiagnosisOutcome.EXITED_UNEXPECTEDLY
            MyAppsDiagnosisStateMachine.FinishReason.LAUNCH_FAILED -> DiagnosisOutcome.LAUNCH_FAILED
        }
        val preliminary = DiagnosisReport(
            target = target,
            startedAtMs = startedAtMs,
            outcome = outcome,
            aliveMs = tick?.aliveMs ?: 0L,
            watchedMs = watchMs
        )
        if (!preliminary.needsBugReport) return preliminary

        // أعد التطبيق إلى المقدمة (أفضل جهد) قبل حوار الموافقة.
        bringAppToForeground()
        val approved = askBugReportConfirmation(preliminary)
        if (!approved) {
            return preliminary.copy(
                bugReportStatus = DiagnosisBugReportStatus.DECLINED_BY_USER
            )
        }
        // v1.0.11 (ر-2): سجّل وقت الموافقة في التقرير نفسه.
        val consented = preliminary.copy(consentGrantedAtMs = System.currentTimeMillis())

        _state.update {
            it.copy(phase = DiagnosisPhase.TAKING_BUG_REPORT, progressText = "جارٍ أخذ تقرير الأخطاء…")
        }
        val driver = BugReportDriver(appContext)
        val attempt = driver.takeBugReport(boundService) { step ->
            _state.update { it.copy(progressText = step) }
        }
        if (!attempt.shareOpened) {
            return consented.copy(
                bugReportStatus = DiagnosisBugReportStatus.FAILED,
                bugReportFailureStepAr = attempt.failedStepAr
            )
        }

        _state.update {
            it.copy(
                phase = DiagnosisPhase.WAITING_FOR_SHARED_REPORT,
                progressText = "فُتحت شاشة المشاركة — اختر «فايب كودينغ» ليصلنا التقرير، أو الصق نص التقرير أدناه."
            )
        }
        val sharedText = waitForSharedReportText()
        return analyzeAndStore(consented, sharedText)
    }

    /**
     * ينتظر وصول التقرير المشارَك (عبر صندوق البريد) أو لصق المستخدم له.
     * يبقى منتظراً حتى الإلغاء الصريح — لا مهلة صامتة تُسقط التقرير.
     * عند فشل قراءة تقرير واصل يُعلم المستخدم ويواصل الانتظار.
     */
    private suspend fun waitForSharedReportText(): String {
        while (true) {
            try {
                val shared = BugReportInbox.shared.filterNotNull().first()
                BugReportInbox.consume()
                val text = when (shared) {
                    is BugReportInbox.SharedReport.Text -> shared.text
                    is BugReportInbox.SharedReport.Zip -> readSharedZip(shared.uri)
                }
                if (!text.isNullOrBlank()) return text
                _state.update {
                    it.copy(statusMessage = "وصل تقرير فارغ أو تعذّرت قراءته — أعد مشاركته أو الصق نصه أدناه.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read shared bug report", e)
                _state.update {
                    it.copy(statusMessage = "تعذّرت قراءة التقرير المشارَك — أعد مشاركته أو الصق نصه أدناه.")
                }
            }
        }
    }

    /** يلصق المستخدم نص التقرير يدوياً أثناء انتظار المشاركة — يمر عبر الصندوق نفسه. */
    fun submitPastedReport() {
        val text = _state.value.pastedReportText
        if (_state.value.phase != DiagnosisPhase.WAITING_FOR_SHARED_REPORT) return
        if (text.isBlank()) {
            _state.update { it.copy(statusMessage = "الصق نص تقرير الأخطاء أولاً.") }
            return
        }
        _state.update { it.copy(pastedReportText = "") }
        BugReportInbox.postText(text)
    }


/** يحلّل نص التقرير بـ Gemini ويحفظ العطل المشخَّص كـ CrashReport. */
    private suspend fun analyzeAndStore(
        preliminary: DiagnosisReport,
        reportText: String
    ): DiagnosisReport {
        _state.update {
            it.copy(phase = DiagnosisPhase.ANALYZING, progressText = "جارٍ تحليل التقرير بالذكاء الاصطناعي…")
        }
        val extraction = extractCrash(reportText, preliminary.target.packageName)
        val crashSection = extraction.section
        val uid = authRepository.getCurrentUserSync()?.id.orEmpty()
        val prompt = buildMyAppsDiagnosisPrompt(preliminary.target, preliminary.outcome, crashSection)
        val analysis = try {
            val (_, response) = aiModelRepository.generateWithFirebaseAiChain(
                userId = uid,
                prompt = prompt,
                systemInstruction = "أنت خبير تشخيص أعطال أندرويد. حلّل تقارير الأخطاء وحدّد سبب التوقف بدقة وبالعربية.",
                taskId = "my-apps-diagnosis-${preliminary.target.packageName}",
                taskType = AITaskType.ROOT_CAUSE_DIAGNOSIS
            ).getOrThrow()
            response
        } catch (e: CancellationException) {
            throw e
        } catch (e: GeminiDailyQuotaExceededException) {
            // v1.0.13 (232/ر-8): نفاد الحصة ليس فشلاً مبهماً — التقرير
            // نفسه محفوظ، وخطوات الإسعافات الأولى تعمل دون Gemini.
            Log.e(TAG, "Gemini daily quota exhausted", e)
            "تم استنفاد الحصة اليومية لـ Gemini — لن يُحلَّل هذا التقرير تلقائياً، لكن خطوات الإسعافات الأولى ما زالت تعمل دون Gemini."
        } catch (e: Exception) {
            Log.e(TAG, "Gemini analysis failed", e)
            ""
        }
        val final = preliminary.copy(
            bugReportStatus = DiagnosisBugReportStatus.TAKEN,
            analysisAr = analysis.ifBlank {
                "تعذّر تحليل التقرير تلقائياً — مقطع الانهيار محفوظ في سجل الأعطال."
            },
            // D10: انسخ خطوات الإسعافات المكتملة حتى لحظة التحليل إلى
            // التقرير النهائي (قد تُعلَّم أثناء انتظار الموافقة/التحليل).
            firstAidCompletedSteps = _state.value.firstAidCompletedSteps.toList()
        )
        runCatching { storeAsCrashReport(final, extraction, uid) }
            .onFailure { Log.e(TAG, "Failed to store diagnosis", it) }
        return final
    }

    private suspend fun storeAsCrashReport(
        report: DiagnosisReport,
        extraction: CrashExtraction,
        uid: String
    ) {
        val firstLine = report.analysisAr.lineSequence()
            .map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        // D3/D4: النوع من مرساة الاستخلاص نفسها؛ null (بلا مرساة هدف)
        // يعني النوع العام — لا نوع عطل تطبيق آخر.
        val exceptionType = extractExceptionType(extraction) ?: "تشخيص تقرير أخطاء"
        crashRepository.addCrash(
            CrashReport(
                id = UUID.randomUUID().toString(),
                applicationId = report.target.packageName,
                projectId = "",
                exceptionType = exceptionType,
                message = firstLine,
                stackTrace = extraction.section,
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                appVersion = report.target.versionName ?: "1.0",
                timestamp = System.currentTimeMillis(),
                isResolved = false,
                severity = Severity.HIGH,
                userId = uid,
                source = IntegrationType.ON_DEVICE_WATCHER,
                // D10: الخطوات المجرّبة تُحفظ مع العطل (أسماء مفصولة
                // بفاصلة) — عمود firstAidStepsTried، ترحيل 22←23.
                firstAidStepsTried = report.firstAidCompletedSteps.joinToString(",") { it.name }
            )
        )
    }

    /** يقرأ ملف zip المشارَك ويعيد أكبر ملف نصي فيه (تقرير الأخطاء عادةً). */
    private fun readSharedZip(uri: Uri): String? {
        val resolver = appContext.contentResolver
        val input = resolver.openInputStream(uri) ?: return null
        return input.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var best: String? = null
                var bestSize = 0
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".txt", ignoreCase = true)) {
                        // قراءة محدودة لكل ملف — ملف تقرير واحد قد يتجاوز عشرات الميغابايت.
                        val bytes = readCapped(zip, MAX_ZIP_TEXT_CHARS)
                        val text = bytes.toString(Charsets.UTF_8)
                        if (text.length > bestSize) {
                            bestSize = text.length
                            best = text
                        }
                        if (bestSize >= MAX_ZIP_TEXT_CHARS) break
                    }
                    entry = zip.nextEntry
                }
                best?.take(MAX_ZIP_TEXT_CHARS)
            }
        }
    }

    /** يقرأ من الدفق حتى maxChars حرفاً كحد أقصى (لا يبتلع ملفاً ضخماً كاملاً). */
    private fun readCapped(input: java.io.InputStream, maxChars: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var remaining = maxChars
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    /**
     * يُستدعى بعد الخروج/الانهيار: يعرض حوار التأكيد ويعلّق حتى يجيب
     * المستخدم، أو 120 ثانية (بعدها يُعتبر رفضاً — Fail-Closed).
     */
    private suspend fun askBugReportConfirmation(preliminary: DiagnosisReport): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmationDeferred = deferred
        _state.update {
            it.copy(
                phase = DiagnosisPhase.AWAITING_CONSENT,
                pendingConfirmationReport = preliminary,
                progressText = "بانتظار تأكيدك لأخذ تقرير الأخطاء…"
            )
        }
        val answer = withTimeoutOrNull(MyAppsDiagnosisConfig.CONSENT_TIMEOUT_MS) { deferred.await() } ?: false
        confirmationDeferred = null
        // D2 (جولة إصلاح ثانية v1.0.12): لا تُعِد الطور إلى RUNNING إلا
        // إن كان ما زال AWAITING_CONSENT — فإلغاء التشخيص أثناء
        // الانتظار (cancelDiagnosis يضبط IDLE) لا يُحييه تحديثٌ غير
        // مشروط، ولا يستبدل تحديث DONE المتأخر حالة الإلغاء. لا
        // تُمسح pendingConfirmationReport هنا — يبقى التقرير الأولي
        // مصدر بطاقة الإسعافات أثناء أخذ التقرير والانتظار والتحليل
        // (قبل تحليل Gemini)، حتى يحل محله التقرير النهائي في
        // latestReport. حوار الموافقة نفسه لا يظهر إلا في
        // AWAITING_CONSENT فلا يتأثر.
        _state.update { it.withConsentResolved() }
        return answer
    }

    fun answerBugReportConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
    }

    /**
     * «شخّص دون تقرير» (v1.0.11 ر-2): رفض أخذ التقرير، ويبقى التشخيص
     * الجزئي متاحاً — بطاقة الإسعافات الأولى تظهر مع التقرير الأولي.
     * هي الرفض نفسه من جهة حوار الموافقة، لكن بنية صريحة: المستخدم لم
     * يرفض التشخيص، بل رفض التقرير الكامل فقط.
     */
    fun declineReportAndDiagnoseWithoutIt() {
        answerBugReportConfirmation(false)
    }

    // ---- الإسعافات الأولى (v1.0.11 ر-4) ----

    fun markFirstAidStepDone(step: FirstAidStep) {
        _state.update {
            // v1.0.13 (D10/372): وسم الخطوة بهدفها الحالي، وتنقيتها
            // إن كان الهدف الحالي غير هدف الخطوات المسجلة — فلا تختلط
            // خطوات تطبيقين في تقرير واحد.
            val pkg = it.firstAidCurrentPackage()
            val scoped = if (pkg != null) it.withFirstAidScopedTo(pkg) else it
            scoped.copy(firstAidCompletedSteps = scoped.firstAidCompletedSteps + step)
        }
    }

    fun unmarkFirstAidStep(step: FirstAidStep) {
        _state.update {
            val pkg = it.firstAidCurrentPackage()
            val scoped = if (pkg != null) it.withFirstAidScopedTo(pkg) else it
            scoped.copy(firstAidCompletedSteps = scoped.firstAidCompletedSteps - step)
        }
    }

    /** يفتح صفحة التطبيق في إعدادات النظام (للإيقاف الإجباري ومسح الذاكرة/البيانات). */
    fun openTargetAppSettings(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }.onFailure {
            _state.update { it.copy(statusMessage = "تعذّر فتح إعدادات التطبيق.") }
        }
    }

    /** يفتح صفحة تطبيق في المتجر (تحديث التطبيق أو WebView). */
    fun openPlayStorePage(packageName: String) {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val web = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val opened = runCatching { appContext.startActivity(market) }.isSuccess ||
            runCatching { appContext.startActivity(web) }.isSuccess
        if (!opened) {
            _state.update { it.copy(statusMessage = "تعذّر فتح المتجر.") }
        }
    }

    /** يفتح إعدادات التخزين (لتحرير مساحة). */
    fun openStorageSettings() {
        val intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }.onFailure {
            _state.update { it.copy(statusMessage = "تعذّر فتح إعدادات التخزين.") }
        }
    }

    /** بعد الإسعافات: امسح التقرير وأعد التشخيص من جديد لترى هل ما زال يتعطل. */
    fun retryDiagnosisAfterFirstAid() {
        // Never start a second diagnosis while one is already running.
        val phase = _state.value.phase
        if (phase != DiagnosisPhase.IDLE && phase != DiagnosisPhase.DONE) return
        _state.update { it.copy(latestReport = null, phase = DiagnosisPhase.IDLE) }
        startDiagnosis()
    }

    // ---- إعادة فحص وصول البيانات (v1.0.11 ر-6) ----

    /**
     * يعيد فحص وصول البيانات الآن: يلتقط لقطة شاشة فورية ويقول بصراحة
     * إن كانت البيانات تصل أم لا — لا يعيد فحص التفعيل فقط.
     */
    fun recheckDataFlow() {
        refreshAccessibilityState()
        val service = MyAppsDiagnosisAccessibilityService.instance
        if (service == null) {
            _state.update {
                it.copy(statusMessage = "خدمة إمكانية الوصول غير مفعّلة — فعّلها أولاً من إعدادات النظام.")
            }
            return
        }
        val snapshot = runCatching { service.captureCurrentScreen() }.getOrNull()
        if (snapshot != null && snapshot.foregroundPackage.isNotBlank()) {
            _state.update {
                it.withoutSilence().copy(
                    statusMessage = "تصل البيانات الآن — المراقبة تعمل."
                )
            }
        } else {
            _state.update {
                it.copy(
                    statusMessage = "ما زالت لا تصل بيانات — جرّب الخطوات: أغلق فايب كودينغ تماماً وأعد فتحه، ثم أعد منح الصلاحية، ثم أعد تشغيل الهاتف."
                )
            }
        }
    }

    fun cancelDiagnosis() {
        diagnosisJob?.cancel()
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        diagnosisJob = null
        _state.update {
            it.withoutSilence().copy(
                phase = DiagnosisPhase.IDLE,
                progressText = null,
                pendingConfirmationReport = null,
                statusMessage = "تم إلغاء التشخيص."
            )
        }
    }

    fun dismissReport() {
        _state.update { it.copy(latestReport = null, phase = DiagnosisPhase.IDLE) }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    /** يعيد التطبيق إلى المقدمة (أفضل جهد — قد يمنعه نظام أندرويد من الخلفية). */
    private fun bringAppToForeground() {
        val intent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return
        runCatching { appContext.startActivity(intent) }
    }

    /** يحدد الهدف: التطبيق المختار من القائمة، أو اسم حزمة مكتوب يدوياً (مثبّت فقط). */
    private fun resolveTarget(): DiagnosisTarget? {
        val state = _state.value
        state.selectedApp?.let { app ->
            return DiagnosisTarget(
                packageName = app.packageName,
                label = app.appName,
                versionName = app.versionName
            )
        }
        val typed = state.packageInput.trim()
        if (typed.isEmpty()) {
            _state.update { it.copy(statusMessage = "اختر تطبيقاً من القائمة أو اكتب اسمه التقني أولاً.") }
            return null
        }
        val pm = appContext.packageManager
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    typed,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(typed, 0)
            }
        }.getOrNull()
        if (info == null || pm.getLaunchIntentForPackage(typed) == null) {
            _state.update { it.copy(statusMessage = "التطبيق «$typed» غير مثبّت أو لا يمكن فتحه على هذا الهاتف.") }
            return null
        }
        // applicationInfo قابل لأن يكون null — لا !! أبداً (درس الإصلاح العاجل v1.0.16).
        val label = info.applicationInfo?.let { pm.getApplicationLabel(it).toString() } ?: typed
        return DiagnosisTarget(
            packageName = typed,
            label = label,
            versionName = info.versionName
        )
    }
}

/**
 * يقتطع مقطع الانهيار من تقرير أخطاء كامل (قد يكون ميغابايتات) قبل إرساله
 * إلى Gemini. ترتيب المراسي: FATAL EXCEPTION، ثم إشارة أصلية SIGSEGV
 * («Fatal signal 11» / «signal 11» / كتلة النجوم)، ثم ANR في حزمة
 * الهدف، ثم أول ظهور لحزمة التطبيق، ثم بداية النص.
 *
 * v1.0.11 (ر-3): الاستخلاص دائم لا مشروط بالطول — النص الملصوق القصير
 * قد يحوي بيانات تطبيقات أخرى، فإن وُجد مرساة للهدف يُرسل مقطعها فقط.
 * نافذة ما قبل العطل: حتى 50 سطراً قبل سطر المرساة (سياق ما قبل العطل).
 * خالص Kotlin ليُختبر مباشرة.
 *
 * جولة إصلاح ثانية (D1/D3/D8):
 * - D1: يُقتطع المقطع عند أول مرساة عطل تالية بعد المرساة المختارة، فلا
 *   يتسرب عطل لاحق — لتطبيق آخر أو للهدف نفسه — إلى المقطع.
 * - D3: إن لم يوجد عطل يذكر حزمة الهدف، يُعاد النص بلا مرساة هدف
 *   (لا يُسند عطل تطبيق آخر إليه)؛ ونوع الاستثناء null حينها، فيُخزَّن
 *   التقرير بالنوع العام «تشخيص تقرير أخطاء» لا بنوع عطل الآخر.
 *   الاستثناء الوحيد: حزمة فارغة (لا هدف يُنسب إليه أصلاً) فيُقبل أول
 *   عطل مطلقاً مرساةً، كما كان من قبل.
 * - D8: الناتج لا يتجاوز MAX_ANALYSIS_CHARS أبداً — نافذة الـ 50 سطراً
 *   قبل المرساة تُقلَّص (دون تجاوز المرساة نفسها) إن تجاوز المجموع السقف.
 *
 * v1.0.12 (N1/N2):
 * - N1: مرساة tombstone تُبقي سطر الإشارة التالي (Fatal signal) وما
 *   بعده من كتلتها داخل المقطع — لا تُقتطع عندها.
 * - N2: مرساة في السطر نفسه بقيت حداً موثقاً بلا إصلاح — جُرّب البحث
 *   من بعد العلامة فاقتطع محتوى مشروعاً (انظر findNextCrashAnchorIndex).
 *
 * v1.0.12 (جولة إصلاح ثانية: D1/D2/N3):
 * - D1: نافذة إسناد SIGSEGV محدودة بالمرساة التالية (كما في فرعي
 *   FATAL وtombstone)، والدليل بعد الإشارة مقصور على سطور التتبع —
 *   فلا يُسند عطل tombstone لتطبيق آخر إلى الهدف عبر ذكر عابر
 *   للحزمة في سطر سجل (V3) أو في كتلة الهدف اللاحقة.
 * - N3: «ANR in » في findNextCrashAnchorIndex تُطابق في بداية السطر
 *   فقط — فلا تقطع رسالة استثناء تحوي العبارة تتبّع الهدف.
 * - D2: تحديث ما بعد الموافقة في askBugReportConfirmation لا يعيد
 *   RUNNING إلا من AWAITING_CONSENT (انظر withConsentResolved).
 *
 * v1.0.12 (جولة إصلاح ثالثة: F1/F7):
 * - F1: دليل فرع FATAL مقصور على كتلة العطل نفسها — سطر Process:
 *   وإطارات التتبع («at ...») فقط (fatalBlockMentionsPackage) —
 *   فذكر عابر للحزمة في سطر سجل بعد الكتلة لا يُسند عطل تطبيق آخر
 *   إلى الهدف، كما في فرعي SIGSEGV/tombstone من الجولة الثانية.
 *   سطور رأس الاستثناء و«Caused by:» تُبقي الكتلة متصلة لكن محتواها
 *   ليس دليلاً (فقد تذكر حزمة أخرى في نص الرسالة).
 * - F7: «ANR in » في findNextCrashAnchorIndex تُطابق في بداية السطر
 *   أو بعد بادئة logcat (indexOfAnrAnchor) — فالسطر الحقيقي
 *   «I/ActivityManager: ANR in ...» يقطع المقطع من جديد، وعبارة
 *   «ANR in» في منتصف رسالة استثناء ما زالت لا تقطع (N3 محفوظ).
 * - R2-D1: سطر الإشارة له صيغتان — logcat («Fatal signal 11
 *   (SIGSEGV)») وdebuggerd («signal 11 (SIGSEGV)») — فصارت
 *   tombstoneAttributionEnd وفرع SIGSEGV وقطع المرساة التالية
 *   (findNextCrashAnchorIndex) وقاعدة N1 تعرف الصيغتين معاً.
 *   كتلة بلا أي سطر إشارة تبقى حداً موثقاً (النافذة الكاملة).
 *
 * v1.0.13 (R2-D4): نافذة ما قبل العطل تُقصّ عند كتلة العطل السابقة
 * (previousCrashBlockEnd) — فالمقطع الكامل بلا نص عطل آخر حين يقع
 * العطلان ضمن 50 سطراً؛ وبلا مرساة سابقة تُحفظ الـ 50 سطراً كاملة.
 * ومقطع PACKAGE يُقصّ إلى سطر المرساة حين يحوي سياقه مرساة عطل أخرى.
 */
internal fun extractCrashSection(reportText: String, packageName: String): String =
    extractCrash(reportText, packageName).section

/** نوع مرساة العطل — يحدد نوع الاستثناء من المرساة المختارة نفسها (D4). */
internal enum class CrashAnchorKind { FATAL, SIGSEGV, TOMBSTONE, ANR, PACKAGE, NONE }

/**
 * نتيجة الاستخلاص: المقطع + موضع المرساة المختارة فيه + نوعها.
 * موضع -1 ونوع NONE يعنيان: لا مرساة عطل للهدف في النص (D3).
 */
internal data class CrashExtraction(
    val section: String,
    val anchorOffsetInSection: Int,
    val anchorKind: CrashAnchorKind
)

/**
 * الاستخلاص الكامل (المقطع + بيانات المرساة). [extractCrashSection] غلاف
 * فوقه للمستدعين الذين يحتاجون المقطع وحده.
 */
internal fun extractCrash(reportText: String, packageName: String): CrashExtraction {
    val max = MyAppsDiagnosisConfig.MAX_ANALYSIS_CHARS
    val anchorIndex = findCrashAnchorIndex(reportText, packageName)
    if (anchorIndex < 0) {
        // D3: بلا مرساة للهدف يُعاد النص بلا مرساة هدف (مقتطعاً إلى السقف).
        return CrashExtraction(reportText.take(max), -1, CrashAnchorKind.NONE)
    }
    val anchorKind = crashAnchorKindAt(reportText, anchorIndex)
    val start0 = startOfLineUpTo50LinesBefore(reportText, anchorIndex)
    // v1.0.13 (R2-D4): قصّ نافذة السياق عند كتلة العطل السابقة — فلا
    // يتسرب نص عطل تطبيق آخر إلى المقطع حين يقع العطلان ضمن 50 سطراً.
    // القاعدة حرفياً «ابدأ عند المرساة السابقة» تُبقي سطر إشارة الآخر
    // نفسه (وفيه عنوان الخطأ) داخل المقطع، فالمطبَّق هنا: ابدأ بعد
    // نهاية كتلة العطل السابقة (previousCrashBlockEnd) — وفي الحالة
    // الشائعة (بلا مرساة سابقة) تُحفظ الـ 50 سطراً كاملة كما كانت.
    var start = maxOf(start0, previousCrashBlockEnd(reportText, anchorIndex, anchorKind))
    // v1.0.13 (R2-D4 secondary): مرساة PACKAGE بلا عطل للهدف أصلاً —
    // فما قبلها سياق لا عطل؛ فإن حوى السياق مرساة عطل أخرى (سطر إشارة
    // مثلاً) يُقصّ إلى سطر المرساة نفسه، فيبقى المقطع نظيفاً من نص
    // العطل الآخر كلياً (C2b/V3). بلا مرساة سابقة تُحفظ الـ 50 سطراً.
    if (anchorKind == CrashAnchorKind.PACKAGE &&
        preContextContainsCrashAnchor(reportText, start0, anchorIndex)
    ) {
        start = lineStartOf(reportText, anchorIndex)
    }
    // D1: اقتطاع عند أول مرساة عطل تالية بعد المرساة المختارة.
    val nextAnchor = findNextCrashAnchorIndex(reportText, anchorIndex)
    var end = (anchorIndex + max).coerceAtMost(reportText.length)
    if (nextAnchor >= 0) end = minOf(end, nextAnchor)
    // N1 (v1.0.12): إن كانت المرساة المختارة tombstone وكانت المرساة
    // التالية هي سطر الإشارة نفسه (بصيغتيه: «Fatal signal» في logcat
    // و«signal 11 (SIGSEGV)» في tombstone debuggerd — انظر
    // isSignalLineAt) فهو جزء من كتلة tombstone نفسها لا عطلاً
    // لاحقاً — أبقِه وما بعده (سطور pc وعنوان الخطأ) داخل المقطع،
    // واقتطع عند المرساة التي تلي سطر الإشارة.
    if (anchorKind == CrashAnchorKind.TOMBSTONE && nextAnchor >= 0 &&
        isSignalLineAt(reportText, nextAnchor)
    ) {
        val afterSignal = findNextCrashAnchorIndex(reportText, nextAnchor)
        end = if (afterSignal >= 0) {
            minOf((anchorIndex + max).coerceAtMost(reportText.length), afterSignal)
        } else {
            (anchorIndex + max).coerceAtMost(reportText.length)
        }
    }
    // D8: نافذة الـ 50 سطراً قبل المرساة تُضاف فوق السقف — قلّصها (دون
    // تجاوز المرساة نفسها، فهي دائماً ضمن السقف من النهاية) حتى لا
    // يتجاوز الناتج MAX_ANALYSIS_CHARS أبداً. (start هنا بعد قصّ
    // R2-D4 أعلاه، فالتقليص يبدأ منه لا من start0.)
    if (end - start > max) start = (end - max).coerceAtMost(anchorIndex)
    return CrashExtraction(
        section = reportText.substring(start, end),
        anchorOffsetInSection = anchorIndex - start,
        anchorKind = anchorKind
    )
}

/**
 * أول مرساة عطل بعد سطر المرساة المختارة (D1): يُقتطع المقطع عندها فلا
 * يتسرب عطل لاحق — لتطبيق آخر أو للهدف نفسه — إلى المقطع المرسَل إلى
 * Gemini. البحث من بداية السطر التالي حتى لا تطابق المرساة سطرها نفسه
 * (سطر النجوم في tombstone يحوي «*** *** ***» مكرراً في السطر الواحد).
 * تعيد -1 إن لم توجد مرساة تالية.
 *
 * N2 (v1.0.12 — حدّ موثّق، بلا إصلاح): جُرّب البحث من بعد علامة
 * المرساة نفسها (ليُقتطع عند مرساة في السطر نفسه، حالة الفاحص G6:
 * «FATAL EXCEPTION: main ANR in <other>» في سطر واحد) فثبت بالتنفيذ
 * أنه يقتطع اقتطاعاً خاطئاً للمحتوى المشروع — في G6 يصير المقطع
 * «FATAL EXCEPTION: main » وحده وتُفقد أسطر استثناء الهدف التالية،
 * وفي حالة إشارة يليها FATAL في السطر نفسه تُفقد سطور pc المشروعة.
 * تقارير الأخطاء الحقيقية تضع كل مرساة في سطر مستقل، فالحالة مصنّعة
 * لا واقعية؛ أُعيد البحث إلى السطر التالي وبقيت N2 حداً موثقاً.
 */
internal fun findNextCrashAnchorIndex(reportText: String, anchorIndex: Int): Int {
    if (anchorIndex < 0) return -1
    val lineEnd = reportText.indexOf('\n', anchorIndex)
    if (lineEnd < 0) return -1
    val from = lineEnd + 1
    if (from >= reportText.length) return -1
    val anchors = listOf("FATAL EXCEPTION", "*** *** ***")
    val plain = anchors.mapNotNull { anchor ->
        reportText.indexOf(anchor, from).takeIf { it >= 0 }
    }.minOrNull()
    // R2-D1 (جولة إصلاح ثالثة): سطر الإشارة مرساة قطع بصيغتيه —
    // «Fatal signal 11 ...» في logcat و«signal 11 ...» في tombstone
    // debuggerd (indexOfSignalLine) — لا بصيغة logcat وحدها.
    val signal = indexOfSignalLine(reportText, from, reportText.length)
        .takeIf { it >= 0 }
    // N3 (جولة إصلاح ثانية v1.0.12) + F7 (جولة إصلاح ثالثة):
    // «ANR in » تُطابق في بداية السطر أو بعد بادئة logcat
    // (indexOfAnrAnchor) — أما العبارة في منتصف سطر رسالة استثناء
    // («Caused by: ...: ANR in <other> ...») فلا تقطع تتبّع الهدف.
    // أما «FATAL EXCEPTION» وسطر الإشارة فتُتركان بلا تقييد بداية
    // السطر عمداً: سطور logcat الحقيقية تحملهما بعد بادئة
    // («E/AndroidRuntime: FATAL EXCEPTION: main»،
    // «A/libc: Fatal signal 11 ...») فتقييدهما كان سيمنع قطع عطل
    // لاحق حقيقي — ولا اختبار يثبت سلامة تقييدهما.
    // (تنبيه: -1 من indexOfAnrAnchor تعني «لا يوجد» فيُحوَّل إلى
    // null قبل الدمج — وإلا غلب -1 على أي مرساة صحيحة في minOrNull.)
    val anr = indexOfAnrAnchor(reportText, from).takeIf { it >= 0 }
    return listOfNotNull(plain, anr, signal).minOrNull() ?: -1
}

/**
 * بادئتا سطر logcat الحقيقيتان (F1/F7 — جولة إصلاح ثالثة v1.0.12).
 * القاعدة الدقيقة: البادئة إما
 * - مختصرة (brief): حرف مستوى واحد ثم «/» ثم وسم ثم «: »
 *   (مثال: «E/AndroidRuntime: »، «I/ActivityManager: »)؛ والوسم
 *   حروف وأرقام و«_ . $ -» بلا مسافات ولا «:» ولا «/»؛
 * - أو بصيغة threadtime (سجل bugreport): «MM-DD HH:MM:SS.mmm» ثم
 *   PID ثم TID ثم حرف المستوى ثم الوسم ثم «: »
 *   (مثال: «01-01 00:00:00.000  1234  1234 I ActivityManager: »).
 * حرف المستوى واحد من V/D/I/W/E/F/S. لا صيغة أخرى تُقبل — فأي نص
 * قبل «ANR in » غير هاتين البادئتين (مثل «Caused by: ...: ») يعني
 * أن العبارة في منتصف رسالة لا في بداية سطر logcat.
 */
private val LOGCAT_BRIEF_PREFIX =
    Regex("[VDIWEFAS]/[A-Za-z0-9_.\$-]+: ")
private val LOGCAT_THREADTIME_PREFIX =
    Regex("\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}\\s+\\d+\\s+\\d+\\s+[VDIWEFAS] [A-Za-z0-9_.\$-]+: ")

/** يزيل بادئة logcat من سطر واحد إن حملها، وإلا يعيد السطر كما هو. */
private fun stripLogcatPrefix(line: String): String {
    LOGCAT_THREADTIME_PREFIX.matchAt(line, 0)?.let { return line.substring(it.range.last + 1) }
    LOGCAT_BRIEF_PREFIX.matchAt(line, 0)?.let { return line.substring(it.range.last + 1) }
    return line
}

/**
 * أول ظهور لـ «ANR in » يكون مرساة قطع صالحة بدءاً من [from]:
 * في بداية سطر (الموضع 0 أو بعد '\n') أو بعد بادئة logcat مباشرةً
 * (انظر [LOGCAT_BRIEF_PREFIX] و[LOGCAT_THREADTIME_PREFIX])؛ -1 إن
 * لم يوجد. (N3 — جولة إصلاح ثانية؛ F7 — جولة إصلاح ثالثة v1.0.12:
 * إصلاح N3 ضيّق المطابقة إلى بداية السطر فقط فتوقف سطر ANR الحقيقي
 * بصيغة logcat «I/ActivityManager: ANR in ...» عن القطع. القيد
 * هنا «البادئة كلها هي ما قبل العبارة» (مطابقة كاملة) لا «السطر
 * يحوي بادئة ما» — فسطر رسالة مثل
 * «E/AndroidRuntime: Caused by: ...: ANR in ...» لا يقطع لأن بين
 * البادئة والعبارة نص رسالة.)
 */
internal fun indexOfAnrAnchor(text: String, from: Int): Int {
    var hit = text.indexOf("ANR in ", from)
    while (hit >= 0) {
        if (hit == 0 || text[hit - 1] == '\n') return hit
        val lineStart = text.lastIndexOf('\n', hit - 1) + 1
        val before = text.substring(lineStart, hit)
        if (LOGCAT_BRIEF_PREFIX.matchEntire(before) != null ||
            LOGCAT_THREADTIME_PREFIX.matchEntire(before) != null
        ) return hit
        hit = text.indexOf("ANR in ", hit + 1)
    }
    return -1
}

/**
 * سطر إشارة tombstone بصيغتيه الحقيقيتين (R2-D1 — جولة إصلاح ثالثة
 * v1.0.12): صيغة logcat «Fatal signal 11 (SIGSEGV)» (من `A/libc`)
 * وصيغة debuggerd «signal 11 (SIGSEGV)» (سطر الإشارة في ملف
 * tombstone نفسه — بلا كلمة «Fatal»). المطابقة عامة في رقم الإشارة
 * واسمها («signal 6 (SIGABRT)» مثلاً) كما كان بحث «Fatal signal»
 * الحرفي عاماً. التطابق يبدأ عند بداية السطر نفسه («Fatal» أو
 * «signal») فيبقى موضع المرساة عند بداية السطر.
 */
private val SIGNAL_LINE = Regex("(?:Fatal )?signal \\d+ \\([A-Z]+\\)")

/** سطر إشارة SIGSEGV وحده، بصيغتيه (لفرع SIGSEGV في [findCrashAnchorIndex]). */
private val SIGSEGV_SIGNAL_LINE = Regex("(?:Fatal )?signal 11 \\(SIGSEGV\\)")

/**
 * هل يبدأ سطر إشارة صالح عند [matchStart]؟ (v1.0.13 F3-D1 — نفس قاعدة
 * indexOfAnrAnchor): بداية السطر، أو بعد بادئة logcat كاملة (مختصرة أو
 * threadtime). سطر سجل عادي يذكر العبارة («user reported signal 11
 * (SIGSEGV) seen in ...») ليس سطر إشارة — فقبل هذا التقييد كان يُعامل
 * مرساة SIGSEGV زائفة حين تقع العبارة والحزمة في سطر واحد (C-c2).
 * سطور الإشارة الحقيقية تقع في بداية السطر (tombstone debuggerd) أو
 * بعد بادئة logcat («A/libc: Fatal signal …») فلا يمسّها التضييق.
 */
internal fun isSignalLineStart(text: String, matchStart: Int): Boolean {
    if (matchStart == 0 || text[matchStart - 1] == '\n') return true
    val lineStart = text.lastIndexOf('\n', matchStart - 1) + 1
    val before = text.substring(lineStart, matchStart)
    return LOGCAT_BRIEF_PREFIX.matchEntire(before) != null ||
        LOGCAT_THREADTIME_PREFIX.matchEntire(before) != null
}

/**
 * أول سطر إشارة صالح يبدأ في [from, endLimit)؛ -1 إن لم يوجد. (R2-D1؛
 * v1.0.13 F3-D1: بلا تقييد بداية سطر كان أي ذكر للعبارة في سطر سجل
 * مرساةً — الآن بداية السطر أو بعد بادئة logcat كاملة فقط، كما في
 * indexOfAnrAnchor.)
 */
internal fun indexOfSignalLine(text: String, from: Int, endLimit: Int): Int {
    var match = SIGNAL_LINE.find(text, from)
    while (match != null) {
        val start = match.range.first
        if (start >= endLimit) return -1
        if (isSignalLineStart(text, start)) return start
        match = match.next()
    }
    return -1
}

/** هل يبدأ سطر إشارة (بأي صيغة) عند [index]؟ (R2-D1؛ لقاعدة N1.) */
internal fun isSignalLineAt(text: String, index: Int): Boolean {
    if (index < 0 || index >= text.length) return false
    return text.startsWith("Fatal signal", index) ||
        SIGNAL_LINE.matchAt(text, index) != null
}

/**
 * نهاية نافذة إسناد كتلة tombstone (D1 — جولة إصلاح ثانية v1.0.12؛
 * R2-D1 — جولة إصلاح ثالثة):
 * نهاية آخر سطر تتبع («#NN pc») يلي أول سطر إشارة داخل
 * [blockStart, blockEnd)، أو نهاية سطر الإشارة نفسه إن لم يكن بعده
 * تتبع. سطر الإشارة بصيغتيه: «Fatal signal» في logcat و«signal 11
 * (SIGSEGV)» في tombstone debuggerd (انظر [indexOfSignalLine]).
 * إن لم يوجد سطر إشارة في الكتلة أصلاً فالنافذة الكتلة كلها
 * (يحافظ على السلوك الحالي لكتلة tombstone بلا إشارة — وهي في
 * التقارير الحقيقية لا توجد: الإشارة جزء إلزامي من tombstone،
 * بصيغة debuggerd «signal 11 (SIGSEGV)»).
 * v1.0.13 (C1): هذا الاحتياطي يخص نهاية النافذة فقط (لقصّ R2-D4) —
 * أما الإسناد نفسه لكتلة بلا إشارة فصار سطر الاسم + سطور pc فقط
 * (tombstoneBlockMentionsPackageWithoutSignal)، لا النافذة الكاملة.
 *
 * لماذا: سطر سجل عابر بعد التتبع — مثل
 * «I/ActivityManager: Start proc <target>» — كان يكفي وحده ليُسند
 * عطل تطبيق آخر إلى الهدف (V3)، لأن النافذة القديمة (4000 حرف
 * مفتوحة) كانت تبتلعه. الدليل المعرِّف الحقيقي هو سطر الاسم قبل
 * الإشارة ومسارات .so في سطور التتبع بعدها فقط.
 */
internal fun tombstoneAttributionEnd(reportText: String, blockStart: Int, blockEnd: Int): Int {
    val signal = indexOfSignalLine(reportText, blockStart, blockEnd)
        .takeIf { it >= 0 } ?: return blockEnd
    val signalLineEnd = reportText.indexOf('\n', signal)
        .takeIf { it >= 0 && it < blockEnd } ?: blockEnd
    var end = signalLineEnd
    var lineStart = signalLineEnd + 1
    while (lineStart < blockEnd) {
        val nl = reportText.indexOf('\n', lineStart)
        val lineEnd = if (nl < 0 || nl >= blockEnd) blockEnd else nl
        if (isBacktraceLine(reportText.substring(lineStart, lineEnd))) end = lineEnd
        if (lineEnd >= blockEnd) break
        lineStart = lineEnd + 1
    }
    return end
}

/** سطر تتبع أصلي في tombstone: «#NN pc ...» (مسار .so فيه دليل إسناد). */
private fun isBacktraceLine(line: String): Boolean {
    val trimmed = line.trimStart()
    if (!trimmed.startsWith("#")) return false
    val afterHash = trimmed.drop(1).trimStart()
    val digits = afterHash.takeWhile { it.isDigit() }
    if (digits.isEmpty()) return false
    return afterHash.drop(digits.length).trimStart().startsWith("pc")
}

/**
 * هل تذكر كتلة tombstone بلا سطر إشارة [packageName] في دليلها وحده
 * (C1 — v1.0.13)؟ الدليل سطر الاسم («pid: …, name: <الحزمة>») وسطور
 * التتبع («#NN pc …») فقط — أي سطر آخر في الكتلة (سطر سجل عابر يذكر
 * الحزمة، خريطة ذاكرة) ليس دليلاً، فلا يُسند عطل الآخر إلى الهدف.
 */
internal fun tombstoneBlockMentionsPackageWithoutSignal(
    reportText: String,
    blockStart: Int,
    blockEnd: Int,
    packageName: String
): Boolean {
    var lineStart = blockStart
    while (lineStart < blockEnd) {
        val nl = reportText.indexOf('\n', lineStart)
        val lineEnd = if (nl < 0 || nl >= blockEnd) blockEnd else nl
        val line = reportText.substring(lineStart, lineEnd)
        val isEvidence = line.contains("name:") || isBacktraceLine(line)
        if (isEvidence && line.contains(packageName)) return true
        if (lineEnd >= blockEnd) break
        lineStart = lineEnd + 1
    }
    return false
}

/** رأس استثناء: اسم منقّط ينتهي بـ Exception/Error مع رسالة اختيارية. */
private val EXCEPTION_HEADER_LINE =
    Regex("[A-Za-z_\$][A-Za-z0-9_.\$]*?(?:Exception|Error)(?::.*)?")

/**
 * هل السطر جزء من كتلة FATAL (يُبقي مسح الكتلة متصلاً)؟ بعد إزالة
 * بادئة logcat الاختيارية: سطر «Process:» أو رأس استثناء أو
 * «Caused by:»/«Suppressed:» أو إطار تتبع («at ...») أو «... N more».
 * أي سطر آخر — سطر سجل عادي («Start proc ...») أو سطر عطل لاحق —
 * ينهي الكتلة.
 */
private fun isFatalBlockLine(line: String): Boolean {
    val body = stripLogcatPrefix(line).trimStart()
    if (body.startsWith("Process:")) return true
    if (body.startsWith("Caused by:") || body.startsWith("Suppressed:")) return true
    if (body.startsWith("at ")) return true
    if (body.startsWith("...")) return true
    return EXCEPTION_HEADER_LINE.matches(body)
}

/**
 * هل كتلة FATAL التي تبدأ عند [fatal] تُسند إلى [packageName]؟
 * (F1 — جولة إصلاح ثالثة v1.0.12.)
 *
 * الدليل سطر «Process:» وإطارات التتبع («at ...») فقط، داخل سطور
 * الكتلة المتصلة (انظر [isFatalBlockLine]) حتى أول سطر ليس منها أو
 * [blockEnd]. سطور رأس الاستثناء و«Caused by:» تُبقي الكتلة متصلة
 * لكن نص رسالتها ليس دليلاً: رسالة عطل تطبيق آخر قد تذكر حزمة الهدف
 * («... failed to launch <target>/...») دون أن يكون العطل عطله.
 * ونافذة +2000 القديمة كانت تبتلع أي ذكر عابر بعد الكتلة (سطر سجل
 * «Start proc <target>») فتُسند عطل الآخر إلى الهدف — هنا لم تعد
 * النافذة دليلاً أصلاً، بل حد أعلى للمسح فقط.
 */
internal fun fatalBlockMentionsPackage(
    reportText: String,
    fatal: Int,
    blockEnd: Int,
    packageName: String
): Boolean {
    var lineStart = fatal
    while (lineStart < blockEnd) {
        val nl = reportText.indexOf('\n', lineStart)
        val lineEnd = if (nl < 0 || nl >= blockEnd) blockEnd else nl
        val line = reportText.substring(lineStart, lineEnd)
        val isFirst = lineStart == fatal
        if (!isFirst && !isFatalBlockLine(line)) break
        if (!isFirst) {
            val body = stripLogcatPrefix(line).trimStart()
            val isEvidence = body.startsWith("Process:") || body.startsWith("at ")
            if (isEvidence && body.contains(packageName)) return true
        }
        if (lineEnd >= blockEnd) break
        lineStart = lineEnd + 1
    }
    return false
}

/** يحدد نوع المرساة عند الموضع المعطى من النص (NONE إن لم يكن مرساة). */
internal fun crashAnchorKindAt(text: String, anchorIndex: Int): CrashAnchorKind {
    if (anchorIndex < 0 || anchorIndex >= text.length) return CrashAnchorKind.NONE
    return when {
        text.startsWith("FATAL EXCEPTION", anchorIndex) -> CrashAnchorKind.FATAL
        // R2-D1: مرساة SIGSEGV بصيغتيها — «Fatal signal» في logcat
        // و«signal 11 (SIGSEGV)» في tombstone debuggerd.
        text.startsWith("Fatal signal", anchorIndex) ||
            text.startsWith("signal 11 (SIGSEGV)", anchorIndex) -> CrashAnchorKind.SIGSEGV
        text.startsWith("*** *** ***", anchorIndex) -> CrashAnchorKind.TOMBSTONE
        text.startsWith("ANR in ", anchorIndex) -> CrashAnchorKind.ANR
        else -> CrashAnchorKind.PACKAGE
    }
}

/** يجد أول مرساة عطل تخص الهدف، بالترتيب المذكور في [extractCrashSection]. */
private fun findCrashAnchorIndex(reportText: String, packageName: String): Int {
    // FATAL EXCEPTION: قد يحوي التقرير عطلين لتطبيقين مختلفين — نفضّل
    // الكتلة التي تذكر حزمة الهدف (سطر Process:)، لا أول ظهور مطلقاً.
    var fatal = reportText.indexOf("FATAL EXCEPTION")
    var firstFatal = -1
    while (fatal >= 0) {
        if (firstFatal < 0) firstFatal = fatal
        val blockEnd = reportText.indexOf("FATAL EXCEPTION", fatal + 1)
            .takeIf { it >= 0 } ?: (fatal + 2000).coerceAtMost(reportText.length)
        // F1 (جولة إصلاح ثالثة v1.0.12): الدليل مقصور على كتلة العطل
        // نفسها — سطر Process: وإطارات التتبع (fatalBlockMentionsPackage)
        // — كما في فرعي SIGSEGV/tombstone من الجولة الثانية. نافذة
        // +2000 هنا حد أعلى للمسح فقط، لا دليلاً: ذكر عابر للحزمة
        // بعد الكتلة لا يُسند FATAL الآخر إلى الهدف.
        if (packageName.isNotBlank() &&
            fatalBlockMentionsPackage(reportText, fatal, blockEnd, packageName)
        ) return fatal
        fatal = reportText.indexOf("FATAL EXCEPTION", fatal + 1)
    }
    // D3 (جولة ثانية): الرجوع إلى أول عطل مطلقاً مسموح فقط حين تكون حزمة
    // الهدف فارغة (لا هدف يُنسب إليه أصلاً). أما مع حزمة معروفة فعطل
    // تطبيق آخر ليس مرساة للهدف — يُترك للمراسي التالية، وإلا -1.
    if (firstFatal >= 0 && packageName.isBlank()) return firstFatal
    // SIGSEGV: فضّل الكتلة التي تذكر حزمة الهدف (مسار .so أو سطر الاسم).
    // D1 (جولة إصلاح ثانية v1.0.12): النافذة محدودة بالمرساة التالية
    // (نجوم / FATAL / ANR في بداية سطر / إشارة تالية) لا بـ 4000 حرف
    // مفتوحة — فذكرٌ عابر للحزمة في عطل لاحق أو سطر سجل كان يُسند
    // إشارة الآخر إلى الهدف. والدليل بعد الإشارة مقصور على سطور
    // التتبع («#NN pc») عبر tombstoneAttributionEnd — لا على أي سطر
    // سجل يليها (V3). سطر الاسم قبل الإشارة يبقى من اختصاص فرع
    // tombstone (فهو ما يميّز النوع TOMBSTONE في N1) فلا يُفحص هنا.
    // R2-D1 (جولة إصلاح ثالثة): سطر إشارة SIGSEGV بصيغتيه — logcat
    // («Fatal signal 11 (SIGSEGV)») وdebuggerd («signal 11
    // (SIGSEGV)»). البحث بتعبير SIGSEGV_SIGNAL_LINE فيبدأ التطابق
    // عند بداية السطر نفسه («Fatal» أو «signal»)؛ والتقدم من نهاية
    // التطابق لا من بدايته +1 حتى لا يُعاد العثور على السطر نفسه
    // من موضع «signal» داخل «Fatal signal».
    var searchFrom = 0
    var firstSigsegv = -1
    while (true) {
        val match = SIGSEGV_SIGNAL_LINE.find(reportText, searchFrom) ?: break
        val sigsegv = match.range.first
        searchFrom = match.range.last + 1
        // F3-D1 (v1.0.13): العبارة في منتصف سطر سجل عادي («user
        // reported signal 11 (SIGSEGV) seen in ...») ليست سطر إشارة —
        // تُتخطى هنا كما في indexOfSignalLine، فلا تُحتسب مرساةً ولا
        // «أول إشارة» للرجوع مع حزمة فارغة.
        if (!isSignalLineStart(reportText, sigsegv)) continue
        if (firstSigsegv < 0) firstSigsegv = sigsegv
        val blockEnd = findNextCrashAnchorIndex(reportText, sigsegv)
            .takeIf { it >= 0 } ?: (sigsegv + 4000).coerceAtMost(reportText.length)
        val evidenceEnd = tombstoneAttributionEnd(reportText, sigsegv, blockEnd)
        if (packageName.isNotBlank() &&
            reportText.substring(sigsegv, evidenceEnd).contains(packageName)
        ) return sigsegv
    }
    if (firstSigsegv >= 0 && packageName.isBlank()) return firstSigsegv
    // v1.0.13: رأس tombstone يُبحث في بداية سطر فقط
    // (nextTombstoneHeaderIndex) — فالبحث الحرفي كان يطابق داخل سطر
    // النجوم نفسه كل 4 أحرف، فيرسو المرساة في منتصف السطر (52 لا 0)
    // ويحسب نهاية كتلة من هناك؛ والقاعدة نفسها لنهاية الكتلة
    // والتقدم إلى الرأس التالي.
    var tombstone = nextTombstoneHeaderIndex(reportText, 0)
    var firstTombstone = -1
    while (tombstone >= 0) {
        if (firstTombstone < 0) firstTombstone = tombstone
        val blockEnd = nextTombstoneHeaderIndex(reportText, tombstone + 1)
            .takeIf { it >= 0 } ?: (tombstone + 4000).coerceAtMost(reportText.length)
        // D1 (جولة إصلاح ثانية): الدليل مقصور على سطور الكتلة
        // المعرِّفة (رأس + سطر الاسم + سطر الإشارة + سطور التتبع) —
        // سطر سجل عابر بعد التتبع لا يُسند الكتلة إلى الهدف (V3).
        // C1 (v1.0.13): كتلة بلا سطر إشارة بأي صيغة — الدليل سطر
        // الاسم + سطور pc فقط (tombstoneBlockMentionsPackageWithoutSignal)،
        // لا النافذة الكاملة: وإلا أسند ذكر عابر للهدف داخل الكتلة
        // عطلَ الآخر إليه. tombstone حقيقي يحمل إشارة إلزاماً، فلا
        // مدخل حقيقي يتأثر بهذا التقييد.
        val hasSignal = indexOfSignalLine(reportText, tombstone, blockEnd) >= 0
        val attributed = if (hasSignal) {
            val evidenceEnd = tombstoneAttributionEnd(reportText, tombstone, blockEnd)
            reportText.substring(tombstone, evidenceEnd).contains(packageName)
        } else {
            tombstoneBlockMentionsPackageWithoutSignal(reportText, tombstone, blockEnd, packageName)
        }
        if (packageName.isNotBlank() && attributed) return tombstone
        tombstone = nextTombstoneHeaderIndex(reportText, tombstone + 1)
    }
    if (firstTombstone >= 0 && packageName.isBlank()) return firstTombstone
    if (packageName.isNotBlank()) {
        val anr = reportText.indexOf("ANR in $packageName")
        if (anr >= 0) return anr
    }
    // D3: «ANR in» لتطبيق آخر ليس ANR للهدف — يُقبل فقط مع حزمة فارغة.
    val anrAny = reportText.indexOf("ANR in ")
    if (anrAny >= 0 && packageName.isBlank()) return anrAny
    if (packageName.isNotBlank()) {
        val pkg = reportText.indexOf(packageName)
        if (pkg >= 0) return pkg
    }
    return -1
}

/** بداية السطر الذي يحوي الموضع [index] (أول حرف بعد '\n' السابق، أو 0). */
internal fun lineStartOf(text: String, index: Int): Int {
    if (index <= 0) return 0
    return text.lastIndexOf('\n', index - 1) + 1
}

/**
 * آخر مرساة عطل تبدأ قبل [limit] (v1.0.13 R2-D4): أي من «FATAL EXCEPTION»
 * و«*** *** ***» وسطر إشارة صالح (F3-D1) و«ANR in » صالح (N3/F7)؛
 * -1 إن لم يوجد. مرساة PACKAGE (ذكر الحزمة وحده) ليست مرساة عطل
 * فلا تُحسب.
 */
internal fun findPreviousCrashAnchorIndex(text: String, limit: Int): Int {
    if (limit <= 0) return -1
    var prev = -1
    val fatal = text.lastIndexOf("FATAL EXCEPTION", limit - 1).takeIf { it >= 0 }
    if (fatal != null) prev = maxOf(prev, fatal)
    // v1.0.13: النجوم تُبحث برأس سطر فقط (nextTombstoneHeaderIndex) —
    // فالبحث الحرفي كان يعيد تكراراً داخل سطر النجوم نفسه (كل 4 أحرف)
    // لا بداية السطر، فيحسب نهاية كتلة سابقة خاطئة ويقصّ المقطع من
    // منتصف سطر النجوم (F4: المرساة 52 لا 0).
    var stars = nextTombstoneHeaderIndex(text, 0)
    while (stars >= 0 && stars < limit) {
        prev = maxOf(prev, stars)
        stars = nextTombstoneHeaderIndex(text, stars + 1)
    }
    var match = SIGNAL_LINE.find(text, 0)
    while (match != null && match.range.first < limit) {
        if (isSignalLineStart(text, match.range.first)) prev = maxOf(prev, match.range.first)
        match = match.next()
    }
    var anr = indexOfAnrAnchor(text, 0)
    while (anr >= 0 && anr < limit) {
        prev = maxOf(prev, anr)
        anr = indexOfAnrAnchor(text, anr + 1)
    }
    return prev
}

/**
 * أول رأس tombstone («*** *** ***») يبدأ في بداية سطر عند/بعد [from]؛
 * -1 إن لم يوجد. (v1.0.13: البحث الحرفي عن السلسلة كان يطابق داخل
 * سطر النجوم نفسه كل 4 أحرف — فيرسو المرساة في منتصف السطر (52 لا 0)
 * ويحسب نهاية الكتلة من هناك؛ فقبل القصّ كان المقطع كاملاً فلم
 * يظهر الخلل، وبعد قصّ R2-D4 صار المقطع يبدأ من منتصف السطر.
 * رأس tombstone حقيقي يبدأ سطراً دائماً.)
 */
internal fun nextTombstoneHeaderIndex(text: String, from: Int): Int {
    var idx = text.indexOf("*** *** ***", from)
    while (idx >= 0) {
        if (idx == 0 || text[idx - 1] == '\n') return idx
        idx = text.indexOf("*** *** ***", idx + 1)
    }
    return -1
}

/** هل يحوي [text] مرساة عطل في [from, to)؟ (لقصّ PACKAGE الثانوي.) */
internal fun preContextContainsCrashAnchor(text: String, from: Int, to: Int): Boolean {
    if (from >= to) return false
    return findPreviousCrashAnchorIndex(text, to) >= from
}

/**
 * نهاية كتلة العطل التي تبدأ عند [blockAnchor] (v1.0.13 R2-D4) — حيث
 * تنتهي الكتلة لا حيث تبدأ: سطر الإشارة + سطور التتبع لكتلة tombstone،
 * وآخر سطر كتلة متصلة لـ FATAL، ونهاية سطر ANR نفسه. تُقصّ عند [cap]
 * (موضع مرساة الهدف) فلا تتجاوزها أبداً.
 */
internal fun crashBlockEnd(text: String, blockAnchor: Int, cap: Int): Int {
    if (blockAnchor < 0 || blockAnchor >= cap) return cap
    return when {
        text.startsWith("FATAL EXCEPTION", blockAnchor) -> {
            var lineStart = blockAnchor
            while (lineStart < cap) {
                val nl = text.indexOf('\n', lineStart)
                val lineEnd = if (nl < 0 || nl >= cap) cap else nl
                val line = text.substring(lineStart, lineEnd)
                if (lineStart != blockAnchor && !isFatalBlockLine(line)) return lineStart
                if (lineEnd >= cap) return cap
                lineStart = lineEnd + 1
            }
            cap
        }
        text.startsWith("*** *** ***", blockAnchor) || isSignalLineAt(text, blockAnchor) -> {
            // tombstoneAttributionEnd: نهاية آخر سطر تتبع يلي الإشارة، أو
            // نهاية الكتلة حين لا إشارة فيها (C1) — وفي الحالتين ≤ cap.
            tombstoneAttributionEnd(text, blockAnchor, cap)
        }
        text.startsWith("ANR in ", blockAnchor) -> {
            val nl = text.indexOf('\n', blockAnchor)
            if (nl < 0 || nl >= cap) cap else nl + 1
        }
        else -> cap
    }
}

/**
 * نهاية آخر كتلة عطل تنتهي قبل مرساة الهدف [anchorIndex] (v1.0.13
 * R2-D4)، أو 0 إن لم توجد كتلة سابقة — فيُحفظ السياق كاملاً.
 * تُتخطى مرساة «***» التي تفتح tombstone مرساة SIGSEGV نفسها
 * (إشارتها هي المرساة، ولا سطر تتبع بينهما): فقصّ السياق عندها كان
 * سيحذف رأس كتلة الهدف وسطر اسمها من المقطع (شكل B2/F6). والتمييز
 * عن كتلة أخرى بلا إشارة: سطر تتبع («#NN pc») بين «***» والمرساة
 * يثبت أنها كتلة أخرى مكتملة، فلا تُتخطى.
 */
internal fun previousCrashBlockEnd(
    text: String,
    anchorIndex: Int,
    anchorKind: CrashAnchorKind
): Int {
    var searchLimit = anchorIndex
    while (true) {
        val prev = findPreviousCrashAnchorIndex(text, searchLimit)
        if (prev < 0) return 0
        if (anchorKind == CrashAnchorKind.SIGSEGV &&
            text.startsWith("*** *** ***", prev) &&
            indexOfSignalLine(text, prev, anchorIndex) < 0 &&
            isSignalLineAt(text, anchorIndex) &&
            !hasBacktraceLineBetween(text, prev, anchorIndex)
        ) {
            searchLimit = prev
            continue
        }
        return crashBlockEnd(text, prev, anchorIndex)
    }
}

/** هل يوجد سطر تتبع («#NN pc») في [from, to)؟ */
private fun hasBacktraceLineBetween(text: String, from: Int, to: Int): Boolean {
    var lineStart = from
    while (lineStart < to) {
        val nl = text.indexOf('\n', lineStart)
        val lineEnd = if (nl < 0 || nl >= to) to else nl
        if (isBacktraceLine(text.substring(lineStart, lineEnd))) return true
        if (lineEnd >= to) break
        lineStart = lineEnd + 1
    }
    return false
}

/** بداية السطر الذي يبعد حتى 50 سطراً قبل موضع المرساة (0 إن كان النص أقصر). */
internal fun startOfLineUpTo50LinesBefore(text: String, anchorIndex: Int): Int {
    var index = anchorIndex
    var linesBack = 0
    while (linesBack < 50) {
        // نبحث من index - 2 لا index - 1: الحرف عند index - 1 هو محدد نهاية
        // السطر السابق نفسه، فالبحث منه يعيده كل مرة ولا يتحرك المؤشر أبداً
        // (خلل كان يجعل النافذة صفر سطر — كشفه اختبار «fifty lines…» بالتنفيذ).
        val lineBreak = text.lastIndexOf('\n', index - 2)
        if (lineBreak < 0) return 0
        index = lineBreak + 1
        linesBack++
    }
    return index
}

/**
 * يستخرج نوع الاستثناء من المرساة المختارة نفسها (أو السطور بعدها) —
 * لا من المقطع كله (D4: سطر «ANR in» في سياق ما قبل العطل كان يجعل
 * انهيار Java يُخزَّن نوعه ANR خطأً).
 *
 * v1.0.12: أُزيل الحمل القديم extractExceptionType(String) — لم يكن
 * له أي مستدعٍ إنتاجي، وكان يستنتج النوع من آخر مرساة في المقطع
 * فيعيد نوع عطل تطبيق آخر على مقطع بلا مرساة هدف (حالة D3، مثال:
 * INFO E13 type=ANR). مسار الإنتاج يستدعي هذه النسخة وحدها.
 */
internal fun extractExceptionType(extraction: CrashExtraction): String? {
    if (extraction.anchorOffsetInSection < 0) return null
    return extractExceptionTypeFromAnchor(
        extraction.section,
        extraction.anchorOffsetInSection,
        extraction.anchorKind
    )
}

private fun extractExceptionTypeFromAnchor(
    section: String,
    anchorOffset: Int,
    kind: CrashAnchorKind
): String? {
    return when (kind) {
        CrashAnchorKind.SIGSEGV, CrashAnchorKind.TOMBSTONE -> "SIGSEGV"
        CrashAnchorKind.ANR -> "ANR"
        CrashAnchorKind.FATAL -> {
            val after = section.substring(anchorOffset)
            // v1.0.13: سطر الاستثناء قد يحمل بادئة logcat (مختصرة أو
            // threadtime) — تُتخطى قبل اسم النوع، وإلا عاد null
            // للحالات المختصرة (قيد سابق موثّق في مراجعة v1.0.12 §1.2).
            val prefix = "(?:${LOGCAT_BRIEF_PREFIX.pattern}|${LOGCAT_THREADTIME_PREFIX.pattern})?"
            val match = Regex("""(?m)^(?:FATAL EXCEPTION.*\n)?$prefix\s*([A-Za-z0-9_.$]+(?:Exception|Error))\b""")
                .find(after)
            match?.groupValues?.getOrNull(1)
        }
        CrashAnchorKind.PACKAGE, CrashAnchorKind.NONE -> null
    }
}

/**
 * يبني مطالبة تحليل Gemini من هدف التشخيص ونتيجته ومقطع الانهيار
 * (371 — v1.0.13). خالصة لتُختبر على JVM مباشرة. المقطع يُنقَّى من
 * الأسرار داخل الباني نفسه (scrubSecretsFromCrashSection) — فأي
 * مستدعٍ للباني يرسل نصاً منقّى حتماً، لا بذاكرة المستدعي.
 * المقطع المخزَّن محلياً (CrashReport.stackTrace) يبقى خاماً كما كان —
 * التنقية هنا لبوابة الخروج إلى Gemini فقط.
 */
internal fun buildMyAppsDiagnosisPrompt(
target: DiagnosisTarget,
outcome: DiagnosisOutcome,
crashSection: String
): String = buildString {
appendLine("حلّل تقرير الأخطاء التالي لتطبيق أندرويد وحدّد سبب توقفه.")
appendLine("التطبيق: ${target.label} (${target.packageName})")
appendLine("إصدار التطبيق: ${target.versionName ?: "غير معروف"}")
// v1.0.11 (ر-5): مرّر نوع التوقف المنضبط لا نصاً حراً فقط،
// حتى لا يُحلَّل التجمّد كانهيار كودي.
appendLine("نوع التوقف: ${outcome.name} — ${outcome.labelAr}")
if (outcome == DiagnosisOutcome.ANR) {
    appendLine("تنبيه: هذا تجمّد (ANR) لا انهيار Java — لا تبحث عن FATAL EXCEPTION؛ السبب المرجح عمل طويل على الخيط الرئيسي أو انتظار مورد، والاقتراح يجب أن يناسب التجمّد (تحديث، تحرير مساحة، إغلاق تطبيقات ثقيلة).")
}
appendLine("النتيجة أثناء المراقبة: ${outcome.labelAr}")
appendLine()
appendLine("مقطع الانهيار من التقرير:")
appendLine(scrubSecretsFromCrashSection(crashSection))
appendLine()
appendLine("أعد بالعربية: نوع الاستثناء، الرسالة، السبب المرجح بجملة أو جملتين، واقتراح إصلاح واحد عملي للمطور.")
}

/**
 * تنقية أسرار من مقطع عطل قبل إرساله إلى Gemini (371 — v1.0.13، ج10).
 * مجموعة الأنماط منسوخة من TeamGovernanceEngineImpl.maskSecrets
 * (المنقّي المستخدم في مسارات فرق الوكلاء) + نمط إضافي واحد لرموز
 * الاستعلام في الروابط («?token=…» القصيرة التي لا يمسكها نمط
 * «token:=» العام — عتبته 25 حرفاً). القرار: منقّ خفيف مستقل هنا بدل
 * حقن TeamGovernanceEngine — فالحاكم يحتاج AIModelTeamRepository
 * (Room) وسياق فرق كامل لا علاقة له بتشخيص «تطبيقاتي»، ولأن الدالة
 * خالصة تُختبر على JVM مباشرة بلا Android/Room. الثمن: مجموعتا أنماط
 * (هنا وفي الحاكم) يجب مزامنتهما يدوياً عند أي إضافة.
 *
 * التغطية: Bearer، و«api_key»/«secret»/«token» مع «:» أو «=» —
 * بما فيها الصيغة JSON المقتبسة («"api_key": "…"») والصيغة المكتوبة
 * بمسافات («apiKey = …») بعد جولة الإصلاح (حاجب QA ‏D-D2 / مراجعة F2:
 * الأنماط تقبل الآن علامة اقتباس اختيارية ومسافات قبل الفاصل) —
 * بعتبة 20+ حرفاً لـ api_key/secret و25+ لـ token، ومفاتيح Google
 * (AIzaSy…) وOpenRouter (sk-or-v1-…)، ورموز الاستعلام في الروابط
 * (8+ أحرف). ما لا يغطيه (حدود موثّقة، لا ادعاء تغطية كاملة):
 * كلمات مرور («password=…» وBasic auth في الروابط)، ورموز قصيرة
 * (أقل من 20 حرفاً لـ api_key/secret، وأقل من 25 لـ token خارج
 * الروابط، وأقل من 8 في الروابط)، وصيغ مفاتيح مزودين أخرى (ghp_…،
 * xoxb-…، AKIA…)، وJWT عارٍ بلا تسمية «token»، وbase64 عارٍ بلا اسم
 * مفتاح، واسم مفتاح منقسم عبر سطر («api_\nkey=…» — D-D4b)، وقيم
 * تحوي أحرفاً خارج مجموعة الالتقاط (نقطة «.» في قيمة api_key/secret
 * أو «+»/«/» في قيمة base64-الشكل: يُنقَّى الجزء الأول المطابق فقط
 * وقد يتسرب ذيل قصير — مثبَت بمسبار FR-5). أي صيغة جديدة تُكتشف
 * أنها تتسرب تُضاف هنا.
 */
internal fun scrubSecretsFromCrashSection(section: String): String {
var scrubbed = section
for (pattern in CRASH_SECTION_SECRET_PATTERNS) {
    scrubbed = pattern.replace(scrubbed) { match ->
        val fullMatch = match.value
        val secretPart = if (match.groupValues.size > 1) match.groupValues[1] else fullMatch
        val masked = if (secretPart.length > 8) {
            secretPart.take(4) + "••••••••" + secretPart.takeLast(4)
        } else {
            "••••••••"
        }
        fullMatch.replace(secretPart, masked)
    }
}
return scrubbed
}

private val CRASH_SECTION_SECRET_PATTERNS = listOf(
// رموز الاستعلام في الروابط أولاً (الأخصّ): «?token=…» و«&api_key=…»
// (8+ أحرف — أقصر من عتبة 25 لنمط token:= العام).
Regex("(?i)[?&](?:access[_-]?token|token|api[_-]?key|auth)[=]([^&\\s'\"]{8,})"),
Regex("(?i)api[_-]?key[\"']?\\s*[:=]\\s*[\"']?([a-zA-Z0-9_-]{20,})[\"']?"),
Regex("(?i)secret[\"']?\\s*[:=]\\s*[\"']?([a-zA-Z0-9_-]{20,})[\"']?"),
Regex("(?i)bearer\\s+([a-zA-Z0-9._-]{25,})"),
Regex("(?i)token[\"']?\\s*[:=]\\s*[\"']?([a-zA-Z0-9._-]{25,})[\"']?"),
Regex("AIzaSy[0-9A-Za-z_-]{33}"),
Regex("sk-or-v1-[0-9a-fA-F]{64}")
)
