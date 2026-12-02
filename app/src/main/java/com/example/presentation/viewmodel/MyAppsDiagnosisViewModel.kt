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
    val pastedReportText: String = ""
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
                statusMessage = null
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
                            latestReport = report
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
            tick = machine.onTick(
                foregroundPackage = snapshot.foregroundPackage,
                crashDialogVisible = snapshot.crashDialogVisible,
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

        _state.update {
            it.copy(phase = DiagnosisPhase.TAKING_BUG_REPORT, progressText = "جارٍ أخذ تقرير الأخطاء…")
        }
        val driver = BugReportDriver(appContext)
        val attempt = driver.takeBugReport(boundService) { step ->
            _state.update { it.copy(progressText = step) }
        }
        if (!attempt.shareOpened) {
            return preliminary.copy(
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
        return analyzeAndStore(preliminary, sharedText)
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
        val crashSection = extractCrashSection(reportText, preliminary.target.packageName)
        val uid = authRepository.getCurrentUserSync()?.id.orEmpty()
        val prompt = buildString {
            appendLine("حلّل تقرير الأخطاء التالي لتطبيق أندرويد وحدّد سبب توقفه.")
            appendLine("التطبيق: ${preliminary.target.label} (${preliminary.target.packageName})")
            appendLine("إصدار التطبيق: ${preliminary.target.versionName ?: "غير معروف"}")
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
        runCatching { storeAsCrashReport(final, crashSection, uid) }
            .onFailure { Log.e(TAG, "Failed to store diagnosis", it) }
        return final
    }

    private suspend fun storeAsCrashReport(
        report: DiagnosisReport,
        crashSection: String,
        uid: String
    ) {
        val firstLine = report.analysisAr.lineSequence()
            .map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val exceptionType = extractExceptionType(crashSection) ?: "تشخيص تقرير أخطاء"
        crashRepository.addCrash(
            CrashReport(
                id = UUID.randomUUID().toString(),
                applicationId = report.target.packageName,
                projectId = "",
                exceptionType = exceptionType,
                message = firstLine,
                stackTrace = crashSection,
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
                pendingConfirmationReport = null,
                progressText = "جارٍ أخذ تقرير الأخطاء…"
            )
        }
        return answer
    }

    fun answerBugReportConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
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
 * إلى Gemini: يفضّل نافذة حول «FATAL EXCEPTION»، ثم نافذة حول أول ظهور
 * لحزمة التطبيق، ثم بداية النص. خالص Kotlin ليُختبر مباشرة.
 */
internal fun extractCrashSection(reportText: String, packageName: String): String {
    val max = MyAppsDiagnosisConfig.MAX_ANALYSIS_CHARS
    if (reportText.length <= max) return reportText
    val fatalIndex = reportText.indexOf("FATAL EXCEPTION")
    if (fatalIndex >= 0) {
        val start = (fatalIndex - 2000).coerceAtLeast(0)
        val end = (fatalIndex + max).coerceAtMost(reportText.length)
        return reportText.substring(start, end)
    }
    val pkgIndex = reportText.indexOf(packageName)
    if (pkgIndex >= 0) {
        val start = (pkgIndex - 2000).coerceAtLeast(0)
        val end = (pkgIndex + max).coerceAtMost(reportText.length)
        return reportText.substring(start, end)
    }
    return reportText.substring(0, max)
}

/** يستخرج نوع الاستثناء من مقطع الانهيار (السطر الذي يلي FATAL EXCEPTION). */
internal fun extractExceptionType(crashSection: String): String? {
    val fatalIndex = crashSection.indexOf("FATAL EXCEPTION")
    if (fatalIndex < 0) return null
    val after = crashSection.substring(fatalIndex)
    val match = Regex("""(?m)^(?:FATAL EXCEPTION.*\n)?\s*([A-Za-z0-9_.$]+(?:Exception|Error))\b""")
        .find(after)
    return match?.groupValues?.getOrNull(1)
}
