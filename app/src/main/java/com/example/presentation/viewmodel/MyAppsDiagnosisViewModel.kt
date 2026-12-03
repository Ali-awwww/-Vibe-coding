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
import com.example.domain.model.CrashReport
import com.example.domain.model.IntegrationType
import com.example.domain.model.Severity
import com.example.domain.repository.AIModelRepository
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CrashRepository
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
    /**
     * تحذير الصمت (v1.0.11 ر-6): نص البطاقة إن مضت 60 ثانية بلا قراءة
     * صالحة أثناء المراقبة رغم تفعيل الخدمة؛ null إن كانت البيانات تصل.
     */
    val silenceWarningAr: String? = null,
    /** ثواني الصمت الحالية (بلا قراءة صالحة) أثناء المراقبة. */
    val silenceSeconds: Int = 0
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
    "المراقبة مفعّلة لكن لا تصل بيانات منذ $seconds ثانية — اللقطات تصل بلا حزمة أمامية مقروءة."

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

    init {
        refreshAccessibilityState()
        loadInstalledApps()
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
        _state.update {
            it.copy(
                phase = DiagnosisPhase.RUNNING,
                progressText = "جارٍ فتح «${target.label}»…",
                elapsedSeconds = 0,
                latestReport = null,
                pendingConfirmationReport = null,
                statusMessage = null,
                silenceWarningAr = null,
                silenceSeconds = 0
                // D10: لا تُمسح firstAidCompletedSteps هنا — خطوات
                // الإسعافات المجرّبة تُحمل إلى التشخيص الجديد (زر
                // «جرّبتها — أعد التشخيص» يعيد التشخيص بعدها تحديداً)،
                // وتُنسخ إلى التقرير النهائي عند اكتماله.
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
                progressText = "فُتحت شاشة المشاركة — اختر «Vibe Coding» ليصل التقرير إلى التطبيق، أو الصق نص التقرير أدناه."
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
            it.copy(phase = DiagnosisPhase.ANALYZING, progressText = "جارٍ تحليل التقرير مع Gemini…")
        }
        val extraction = extractCrash(reportText, preliminary.target.packageName)
        val crashSection = extraction.section
        val uid = authRepository.getCurrentUserSync()?.id.orEmpty()
        val prompt = buildString {
            appendLine("حلّل تقرير الأخطاء التالي لتطبيق أندرويد وحدّد سبب توقفه.")
            appendLine("التطبيق: ${preliminary.target.label} (${preliminary.target.packageName})")
            appendLine("إصدار التطبيق: ${preliminary.target.versionName ?: "غير معروف"}")
            // v1.0.11 (ر-5): مرّر نوع التوقف المنضبط لا نصاً حراً فقط،
            // حتى لا يُحلَّل التجمّد كانهيار كودي.
            appendLine("نوع التوقف: ${preliminary.outcome.name} — ${preliminary.outcome.labelAr}")
            if (preliminary.outcome == DiagnosisOutcome.ANR) {
                appendLine("تنبيه: هذا تجمّد (ANR) لا انهيار Java — لا تبحث عن FATAL EXCEPTION؛ السبب المرجح عمل طويل على الخيط الرئيسي أو انتظار مورد، والاقتراح يجب أن يناسب التجمّد (تحديث، تحرير مساحة، إغلاق تطبيقات ثقيلة).")
            }
            appendLine("النتيجة أثناء المراقبة: ${preliminary.outcome.labelAr}")
            appendLine()
            appendLine("مقطع الانهيار من التقرير:")
            appendLine(crashSection)
            appendLine()
            appendLine("أعد بالعربية: نوع الاستثناء، الرسالة، السبب المرجح بجملة أو جملتين، واقتراح إصلاح واحد عملي للمطور.")
        }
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
        _state.update { it.copy(firstAidCompletedSteps = it.firstAidCompletedSteps + step) }
    }

    fun unmarkFirstAidStep(step: FirstAidStep) {
        _state.update { it.copy(firstAidCompletedSteps = it.firstAidCompletedSteps - step) }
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
                    statusMessage = "تصل البيانات الآن — الحزمة الأمامية مقروءة (${snapshot.foregroundPackage})."
                )
            }
        } else {
            _state.update {
                it.copy(
                    statusMessage = "ما زالت لا تصل بيانات — جرّب الخطوات: أغلق Vibe Coding تماماً وأعد فتحه، ثم أعد منح الصلاحية، ثم أعد تشغيل الهاتف."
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
            _state.update { it.copy(statusMessage = "اختر تطبيقاً من القائمة أو اكتب اسم حزمة أولاً.") }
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
    val start0 = startOfLineUpTo50LinesBefore(reportText, anchorIndex)
    // D1: اقتطاع عند أول مرساة عطل تالية بعد المرساة المختارة.
    val nextAnchor = findNextCrashAnchorIndex(reportText, anchorIndex)
    val anchorKind = crashAnchorKindAt(reportText, anchorIndex)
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
    // يتجاوز الناتج MAX_ANALYSIS_CHARS أبداً.
    var start = start0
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
 * أول سطر إشارة يبدأ في [from, endLimit)؛ -1 إن لم يوجد. (R2-D1.)
 * بلا تقييد بداية سطر — كما كان بحث «Fatal signal» الحرفي — فسطر
 * logcat يحمل السطر بعد بادئة («A/libc: Fatal signal ...»).
 */
internal fun indexOfSignalLine(text: String, from: Int, endLimit: Int): Int {
    val match = SIGNAL_LINE.find(text, from) ?: return -1
    return match.range.first.takeIf { it < endLimit } ?: -1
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
        if (firstSigsegv < 0) firstSigsegv = sigsegv
        val blockEnd = findNextCrashAnchorIndex(reportText, sigsegv)
            .takeIf { it >= 0 } ?: (sigsegv + 4000).coerceAtMost(reportText.length)
        val evidenceEnd = tombstoneAttributionEnd(reportText, sigsegv, blockEnd)
        if (packageName.isNotBlank() &&
            reportText.substring(sigsegv, evidenceEnd).contains(packageName)
        ) return sigsegv
        searchFrom = match.range.last + 1
    }
    if (firstSigsegv >= 0 && packageName.isBlank()) return firstSigsegv
    var tombstone = reportText.indexOf("*** *** ***")
    var firstTombstone = -1
    while (tombstone >= 0) {
        if (firstTombstone < 0) firstTombstone = tombstone
        val blockEnd = reportText.indexOf("*** *** ***", tombstone + 1)
            .takeIf { it >= 0 } ?: (tombstone + 4000).coerceAtMost(reportText.length)
        // D1 (جولة إصلاح ثانية): الدليل مقصور على سطور الكتلة
        // المعرِّفة (رأس + سطر الاسم + سطر الإشارة + سطور التتبع) —
        // سطر سجل عابر بعد التتبع لا يُسند الكتلة إلى الهدف (V3).
        val evidenceEnd = tombstoneAttributionEnd(reportText, tombstone, blockEnd)
        if (packageName.isNotBlank() &&
            reportText.substring(tombstone, evidenceEnd).contains(packageName)
        ) return tombstone
        tombstone = reportText.indexOf("*** *** ***", tombstone + 1)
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
            val match = Regex("""(?m)^(?:FATAL EXCEPTION.*\n)?\s*([A-Za-z0-9_.$]+(?:Exception|Error))\b""")
                .find(after)
            match?.groupValues?.getOrNull(1)
        }
        CrashAnchorKind.PACKAGE, CrashAnchorKind.NONE -> null
    }
}
