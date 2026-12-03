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
                silenceSeconds = 0,
                firstAidCompletedSteps = emptySet()
            )
        }
        diagnosisJob = viewModelScope.launch {
            try {
                val watchMs = _state.value.watchDurationMs
                val startedAtMs = System.currentTimeMillis()
                val report = runWatch(target, watchMs, startedAtMs)
                if (report != null) {
                    _state.update {
                        it.copy(
                            phase = DiagnosisPhase.DONE,
                            progressText = null,
                            elapsedSeconds = 0,
                            latestReport = report,
                            // D2 (جولة ثانية): التقرير النهائي حلّ محل التقرير
                            // الأولي — امسح الأولي هنا فقط.
                            pendingConfirmationReport = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                _state.update {
                    it.copy(
                        phase = DiagnosisPhase.IDLE,
                        progressText = null,
                        statusMessage = "تم إلغاء التشخيص."
                    )
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Diagnosis failed", e)
                _state.update {
                    it.copy(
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
                if (!silenceWarned && silenceMs >= MyAppsDiagnosisConfig.SILENCE_WARNING_AFTER_MS) {
                    silenceWarned = true
                    _state.update {
                        it.copy(
                            silenceSeconds = (silenceMs / 1000L).toInt(),
                            silenceWarningAr = "المراقبة مفعّلة لكن لا تصل بيانات منذ ${(silenceMs / 1000L).toInt()} ثانية — اللقطات تصل بلا حزمة أمامية مقروءة."
                        )
                    }
                }
            } else {
                blankStreak = 0
                if (silenceWarned) {
                    // عادت البيانات — أخفِ البطاقة.
                    silenceWarned = false
                    _state.update { it.copy(silenceWarningAr = null, silenceSeconds = 0) }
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
            }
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
                source = IntegrationType.ON_DEVICE_WATCHER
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
        _state.update {
            it.copy(
                phase = DiagnosisPhase.RUNNING,
                // D2 (جولة ثانية): لا تُمسح pendingConfirmationReport هنا —
                // يبقى التقرير الأولي مصدر بطاقة الإسعافات أثناء أخذ
                // التقرير والانتظار والتحليل (قبل تحليل Gemini)، حتى يحل
                // محله التقرير النهائي في latestReport. حوار الموافقة
                // نفسه لا يظهر إلا في AWAITING_CONSENT فلا يتأثر.
                progressText = "جارٍ أخذ تقرير الأخطاء…"
            )
        }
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
                it.copy(
                    silenceWarningAr = null,
                    silenceSeconds = 0,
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
            it.copy(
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
 * (Fatal signal 11 / كتلة النجوم)، ثم ANR في حزمة الهدف، ثم أول ظهور
 * لحزمة التطبيق، ثم بداية النص.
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
    var end = (anchorIndex + max).coerceAtMost(reportText.length)
    if (nextAnchor >= 0) end = minOf(end, nextAnchor)
    // D8: نافذة الـ 50 سطراً قبل المرساة تُضاف فوق السقف — قلّصها (دون
    // تجاوز المرساة نفسها، فهي دائماً ضمن السقف من النهاية) حتى لا
    // يتجاوز الناتج MAX_ANALYSIS_CHARS أبداً.
    var start = start0
    if (end - start > max) start = (end - max).coerceAtMost(anchorIndex)
    return CrashExtraction(
        section = reportText.substring(start, end),
        anchorOffsetInSection = anchorIndex - start,
        anchorKind = crashAnchorKindAt(reportText, anchorIndex)
    )
}

/**
 * أول مرساة عطل بعد سطر المرساة المختارة (D1): يُقتطع المقطع عندها فلا
 * يتسرب عطل لاحق — لتطبيق آخر أو للهدف نفسه — إلى المقطع المرسَل إلى
 * Gemini. البحث من بداية السطر التالي حتى لا تطابق المرساة سطرها نفسه
 * (سطر النجوم في tombstone يحوي «*** *** ***» مكرراً في السطر الواحد).
 * تعيد -1 إن لم توجد مرساة تالية.
 */
internal fun findNextCrashAnchorIndex(reportText: String, anchorIndex: Int): Int {
    if (anchorIndex < 0) return -1
    val lineEnd = reportText.indexOf('\n', anchorIndex)
    if (lineEnd < 0) return -1
    val from = lineEnd + 1
    if (from >= reportText.length) return -1
    val anchors = listOf("FATAL EXCEPTION", "Fatal signal", "ANR in ", "*** *** ***")
    return anchors.mapNotNull { anchor ->
        reportText.indexOf(anchor, from).takeIf { it >= 0 }
    }.minOrNull() ?: -1
}

/** يحدد نوع المرساة عند الموضع المعطى من النص (NONE إن لم يكن مرساة). */
internal fun crashAnchorKindAt(text: String, anchorIndex: Int): CrashAnchorKind {
    if (anchorIndex < 0 || anchorIndex >= text.length) return CrashAnchorKind.NONE
    return when {
        text.startsWith("FATAL EXCEPTION", anchorIndex) -> CrashAnchorKind.FATAL
        text.startsWith("Fatal signal", anchorIndex) -> CrashAnchorKind.SIGSEGV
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
        if (packageName.isNotBlank() &&
            reportText.substring(fatal, blockEnd).contains(packageName)
        ) return fatal
        fatal = reportText.indexOf("FATAL EXCEPTION", fatal + 1)
    }
    // D3 (جولة ثانية): الرجوع إلى أول عطل مطلقاً مسموح فقط حين تكون حزمة
    // الهدف فارغة (لا هدف يُنسب إليه أصلاً). أما مع حزمة معروفة فعطل
    // تطبيق آخر ليس مرساة للهدف — يُترك للمراسي التالية، وإلا -1.
    if (firstFatal >= 0 && packageName.isBlank()) return firstFatal
    // SIGSEGV: فضّل الكتلة التي تذكر حزمة الهدف (مسار .so أو سطر الاسم).
    var sigsegv = reportText.indexOf("Fatal signal 11 (SIGSEGV)")
    var firstSigsegv = -1
    while (sigsegv >= 0) {
        if (firstSigsegv < 0) firstSigsegv = sigsegv
        val blockEnd = (sigsegv + 4000).coerceAtMost(reportText.length)
        if (packageName.isNotBlank() &&
            reportText.substring(sigsegv, blockEnd).contains(packageName)
        ) return sigsegv
        sigsegv = reportText.indexOf("Fatal signal 11 (SIGSEGV)", sigsegv + 1)
    }
    if (firstSigsegv >= 0 && packageName.isBlank()) return firstSigsegv
    var tombstone = reportText.indexOf("*** *** ***")
    var firstTombstone = -1
    while (tombstone >= 0) {
        if (firstTombstone < 0) firstTombstone = tombstone
        val blockEnd = reportText.indexOf("*** *** ***", tombstone + 1)
            .takeIf { it >= 0 } ?: (tombstone + 4000).coerceAtMost(reportText.length)
        if (packageName.isNotBlank() &&
            reportText.substring(tombstone, blockEnd).contains(packageName)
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
 * النسخة ذات المقطع وحده (للبطارية والاختبارات القديمة — توقيع JVM
 * نفسه): النوع من آخر مرساة عطل في المقطع. والمرساة المختارة هي
 * دائماً الأخيرة، لأن الاستخلاص يقتطع عند المرساة التالية (D1).
 * تعيد null إن لم يحتوِ المقطع أي مرساة عطل.
 */
internal fun extractExceptionType(crashSection: String): String? {
    val (offset, kind) = lastCrashAnchorIn(crashSection) ?: return null
    return extractExceptionTypeFromAnchor(crashSection, offset, kind)
}

/**
 * النسخة الإنتاجية (D3/D4): النوع من مرساة الاستخلاص نفسها؛ null بلا
 * مرساة هدف (لا يُسند نوع عطل تطبيق آخر إلى الهدف) أو حين تكون المرساة
 * مجرد ذكر للحزمة بلا عطل.
 */
internal fun extractExceptionType(extraction: CrashExtraction): String? {
    if (extraction.anchorOffsetInSection < 0) return null
    return extractExceptionTypeFromAnchor(
        extraction.section,
        extraction.anchorOffsetInSection,
        extraction.anchorKind
    )
}

/** آخر مرساة عطل في النص مع موضعها ونوعها، أو null إن لم توجد. */
internal fun lastCrashAnchorIn(text: String): Pair<Int, CrashAnchorKind>? {
    val candidates = listOf(
        "FATAL EXCEPTION" to CrashAnchorKind.FATAL,
        "Fatal signal" to CrashAnchorKind.SIGSEGV,
        "*** *** ***" to CrashAnchorKind.TOMBSTONE,
        "ANR in " to CrashAnchorKind.ANR
    ).mapNotNull { (marker, kind) ->
        val idx = text.lastIndexOf(marker)
        if (idx >= 0) idx to kind else null
    }
    return candidates.maxByOrNull { it.first }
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
