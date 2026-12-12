package com.example.presentation.viewmodel

/**
 * تشخيص تطبيقات المستخدم نفسه (v1.0.10 — البند 120 من قائمة التحسينات):
 *
 * يختار المستخدم تطبيقاً مثبّتاً، يشغّله ويراقبه عبر خدمة إمكانية الوصول،
 * وإن توقّف قاد واجهة النظام نفسها (الإعدادات ← خيارات المطوّر ← أخذ تقرير
 * أخطاء) بموافقة صريحة، ثم يحلّل التقرير بـ Gemini عبر Firebase AI Logic.
 *
 * قيود صادقة (تظهر في الواجهة أيضاً): المراقبة عبر إمكانية الوصول تكشف
 * *أنّ* التطبيق توقّف، لا *لماذا* توقّف — السبب لا يأتي إلا من تقرير الأخطاء.
 * بلا Shizuku، بلا روت، بلا قراءة مباشرة لـ logcat.
 *
 * آلة الحالات خالصة Kotlin تماماً (بلا أي اعتماد على أندرويد) لتُختبر على
 * JVM مباشرة. الساعة تُمرَّر من الخارج (nowMs) فيكون السلوك حتمياً.
 */

/** ثوابت زمنية واحدة لكل التشخيص — تُضبط هنا فقط. */
object MyAppsDiagnosisConfig {
    /** مهلة ظهور التطبيق في المقدمة بعد الإطلاق (إقلاع بارد بطيء على Infinix). */
    const val GRACE_WINDOW_MS: Long = 10_000L

    /** الفاصل بين قراءتي حالة المقدمة أثناء المراقبة. */
    const val POLL_INTERVAL_MS: Long = 500L

    /** عدد القراءات المتتالية التي يكون فيها التطبيق خارج المقدمة قبل اعتبارها خروجاً. */
    const val CONFIRM_EXIT_POLLS: Int = 2

    /** مدة المراقبة الافتراضية (3 دقائق). */
    const val DEFAULT_WATCH_MS: Long = 180_000L

    /** مدة المراقبة القصيرة والطويلة المعروضة في الواجهة. */
    val WATCH_OPTIONS_MS: List<Long> = listOf(60_000L, 180_000L, 300_000L)

    /** أقصى انتظار لاكتمال توليد تقرير الأخطاء بعد الضغط على «تقرير». */
    const val BUG_REPORT_WAIT_MS: Long = 180_000L

    /** الفاصل بين فحوصات إشعار «تم التقاط التقرير» أثناء الانتظار. */
    const val BUG_REPORT_POLL_MS: Long = 5_000L

    /** أقصى عدد مرات التمرير للأسفل أثناء البحث عن عنصر في شاشة الإعدادات. */
    const val SETTINGS_MAX_SCROLLS: Int = 5

    /** مهلة إجابة المستخدم في حوار الموافقة على أخذ تقرير الأخطاء (بعدها رفض). */
    const val CONSENT_TIMEOUT_MS: Long = 120_000L

    /**
     * مدة الصمت قبل بطاقة «المراقبة مفعّلة ولا تصل بيانات» (v1.0.11 ر-6):
     * 60 ثانية متتالية من قراءات بلا حزمة أمامية مقروءة أثناء المراقبة.
     * قراءة واحدة عابرة بلا حزمة طبيعية (نافذة انتقالية)؛ 60 ثانية ليست كذلك.
     */
    const val SILENCE_WARNING_AFTER_MS: Long = 60_000L

    /** أقصى حجم لنص التقرير المُرسَل إلى Gemini (يُقتطع حول مقطع الانهيار). */
    const val MAX_ANALYSIS_CHARS: Int = 30_000
}

/** التطبيق المستهدف بالتشخيص. */
data class DiagnosisTarget(
    val packageName: String,
    val label: String,
    val versionName: String? = null
)

/** نتيجة التشخيص — ما حدث للتطبيق أثناء المراقبة. */
enum class DiagnosisOutcome(val labelAr: String) {
    /** بقي التطبيق في المقدمة طوال مدة المراقبة. */
    ALIVE("عمل طوال مدة المراقبة دون توقف"),

    /** ظهر حوار «توقّف التطبيق» — انهيار مؤكد. */
    CRASHED("توقف — ظهرت رسالة توقف التطبيق"),

    /**
     * ظهر حوار «التطبيق لا يستجيب» — تجمّد (ANR)، لا انهيار كودي.
     * قبل v1.0.11 صُنّف هذا انهياراً خطأً (ر-5).
     */
    ANR("تجمّد — ظهرت رسالة «التطبيق لا يستجيب»"),

    /** غادر المقدمة فجأة دون حوار انهيار (قد يكون انهياراً صامتاً أو خروجاً غير متوقع). */
    EXITED_UNEXPECTEDLY("خرج فجأة دون رسالة توقف"),

    /** لم يظهر في المقدمة أبداً خلال مهلة الإطلاق. */
    LAUNCH_FAILED("تعذّر فتحه"),

    /** ألغى المستخدم التشخيص قبل اكتماله. */
    CANCELLED("أُلغي التشخيص")
}

/**
 * خطوات «الإسعافات الأولى» (v1.0.11 ر-4) — مرتبة من الأرخص للأغلى،
 * وتُعرض بعد اكتشاف التوقف وقبل/بدل انتظار تحليل Gemini، وعند رفض
 * تقرير الأخطاء. كل خطوة تفتح شاشة نظام يفعلها المستخدم بنفسه؛ لا
 * إيقاف إجباري ولا مسح بيانات تلقائياً أبداً. مسح البيانات آخر خطوة
 * ومعه تحذير صريح لأنه يحذف حسابات التطبيق وبياناته.
 *
 * خالص Kotlin ليُختبر على JVM مباشرة.
 */
enum class FirstAidStep(
    val labelAr: String,
    val detailAr: String,
    /** آخر ملجأ: يحذف بيانات التطبيق — يُعرض بتحذير صريح. */
    val isLastResort: Boolean = false
) {
    FORCE_STOP(
        "إيقاف إجباري للتطبيق",
        "أغلق التطبيق تماماً من صفحة معلومات التطبيق في الإعدادات، ثم افتحه من جديد."
    ),
    CLEAR_CACHE(
        "مسح الذاكرة المؤقتة",
        "من صفحة التطبيق في الإعدادات ← التخزين ← مسح ذاكرة التخزين المؤقت. لا يحذف حسابك ولا بياناتك."
    ),
    UPDATE_APP(
        "تحديث التطبيق",
        "افتح صفحة التطبيق في المتجر وثبّت آخر تحديث — كثير من الأعطال يصلحها تحديث."
    ),
    UPDATE_WEBVIEW(
        "تحديث مكوّن عرض صفحات الويب",
        "إن كان التطبيق يعرض صفحات ويب أو يتوقف عند فتح روابط، حدّث «Android System WebView» وChrome من المتجر."
    ),
    FREE_SPACE(
        "تحرير مساحة تخزين",
        "نفاد المساحة يجمّد التطبيقات ويمنع تحديثها — احذف ملفات غير ضرورية أو أفرغ سلة المهملات."
    ),
    CLEAR_DATA(
        "مسح بيانات التطبيق (آخر حل)",
        "تحذير: يحذف هذا حسابك داخل التطبيق وكل بياناته وإعداداته — جرّبه فقط إن فشلت كل الخطوات السابقة، وتأكد أنك تعرف بيانات دخولك.",
        isLastResort = true
    );

    companion object {
        /** الترتيب المعروض: من الأرخص للأغلى. */
        val ORDERED: List<FirstAidStep> = listOf(
            FORCE_STOP, CLEAR_CACHE, UPDATE_APP, UPDATE_WEBVIEW, FREE_SPACE, CLEAR_DATA
        )
    }
}

/** حالة تقرير الأخطاء (الملف الذي يولّده النظام). */
enum class DiagnosisBugReportStatus(val labelAr: String) {
    /** لم يُطلب تقرير أخطاء أصلاً (التطبيق لم يخرج، أو فشل الإطلاق، أو أُلغي التشخيص). */
    NOT_NEEDED("غير مطلوب — التطبيق لم يخرج"),

    /** أخذه التطبيق من واجهة النظام ووصل نصّه عبر المشاركة؛ بانتظار التحليل. */
    TAKEN("أُخذ التقرير ووصل إلى التطبيق"),

    /** رفض المستخدم أخذ التقرير في حوار التأكيد. */
    DECLINED_BY_USER("رفض المستخدم أخذ تقرير الأخطاء"),

    /** حاول التطبيق أخذه وفشل — انظر خطوة الفشل في التقرير. */
    FAILED("تعذّر أخذ التقرير")
}

/**
 * تقرير التشخيص الواحد الواضح: التطبيق، الإصدار، مدة البقاء حياً،
 * انهار؟ نعم/لا، وحالة تقرير الأخطاء، ونتيجة تحليل Gemini.
 */
data class DiagnosisReport(
    val target: DiagnosisTarget,
    val startedAtMs: Long,
    val outcome: DiagnosisOutcome,
    /** مدة بقاء التطبيق حياً في المقدمة بالمللي ثانية (من أول ظهور حتى الخروج). */
    val aliveMs: Long,
    /** مدة المراقبة التي طُلبت (قد تكون أطول من aliveMs إن خرج مبكراً). */
    val watchedMs: Long,
    val bugReportStatus: DiagnosisBugReportStatus = DiagnosisBugReportStatus.NOT_NEEDED,
    /** خطوة الفشل إن تعذّر أخذ تقرير الأخطاء (أو فارغ). */
    val bugReportFailureStepAr: String = "",
    /** تحليل Gemini لسبب الانهيار (أو فارغ إن لم يُحلَّل بعد). */
    val analysisAr: String = "",
    /** ملاحظة تشخيصية قصيرة (مثال: «خدمة إمكانية الوصول غير مفعّلة»). */
    val noteAr: String = "",
    /**
     * وقت موافقة المستخدم على أخذ تقرير الأخطاء (epoch ms، v1.0.11 ر-2).
     * null إن لم يوافق (رفض، أو لم يلزم تقرير).
     */
    val consentGrantedAtMs: Long? = null,
    /**
     * خطوات الإسعافات الأولى التي أكّد المستخدم إتمامها قبل هذا التقرير
     * (v1.0.12 D10): تُنسخ من حالة الواجهة عند اكتمال التشخيص، فتبقى على
     * التقرير حتى إن أُعيد التشخيص بعدها — لا تُمسح بصمت.
     */
    val firstAidCompletedSteps: List<FirstAidStep> = emptyList()
) {
    /** هل انهار التطبيق أو تجمّد أو خرج فجأة؟ أي هل كان يلزم تقرير أخطاء؟ */
    val needsBugReport: Boolean
        get() = outcome == DiagnosisOutcome.CRASHED ||
            outcome == DiagnosisOutcome.ANR ||
            outcome == DiagnosisOutcome.EXITED_UNEXPECTEDLY

    /** مدة البقاء حياً بالثواني (للعرض). */
    val aliveSeconds: Long get() = aliveMs / 1000L

    /** نص موجز بالعربية للعرض في الواجهة. */
    fun toSummaryAr(): String {
        val version = target.versionName?.takeIf { it.isNotBlank() } ?: "غير معروف"
        val minutes = aliveSeconds / 60
        val seconds = aliveSeconds % 60
        val aliveText = if (minutes > 0) "$minutes د $seconds ث" else "$seconds ث"
        return buildString {
            appendLine("التطبيق: ${target.label} (${target.packageName})")
            appendLine("إصدار التطبيق: $version")
            appendLine("النتيجة: ${outcome.labelAr}")
            appendLine("كم عمل قبل أن يتوقف: $aliveText")
            appendLine("تقرير الأخطاء: ${bugReportStatus.labelAr}")
            if (bugReportFailureStepAr.isNotBlank()) {
                appendLine("خطوة الفشل: $bugReportFailureStepAr")
            }
            if (noteAr.isNotBlank()) {
                appendLine("ملاحظة: $noteAr")
            }
            consentGrantedAtMs?.let {
                val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                    .format(java.util.Date(it))
                appendLine("وقت الموافقة على التقرير: $time")
            }
            if (firstAidCompletedSteps.isNotEmpty()) {
                // D10: الخطوات المجرّبة جزء من التقرير — تُطبع بأسمائها
                // العربية حتى يراها المطوّر في الملخص.
                appendLine(
                    "خطوات الإسعافات المجرّبة: " +
                        firstAidCompletedSteps.joinToString("، ") { it.labelAr }
                )
            }
        }.trimEnd()
    }
}

/**
 * آلة حالات المراقبة — قلب التشخيص.
 *
 * الحالات:
 * - LAUNCHING: بعد الإطلاق، بانتظار ظهور التطبيق في المقدمة (مهلة GRACE_WINDOW_MS).
 * - WATCHING: التطبيق حيّ في المقدمة؛ نراقب حتى تنتهي مدة المراقبة أو يخرج.
 * - FINISHED: انتهى التشخيص بسبب واحد من: ALIVE / CRASHED / ANR /
 *   EXITED_UNEXPECTEDLY / LAUNCH_FAILED.
 *
 * تعريف الخروج بدقة (مهم على Infinix/XOS حيث تتبدّل النوافذ بسرعة):
 * - يُحسب الخروج فقط إن غاب التطبيق عن المقدمة لقراءتين متتاليتين
 *   (CONFIRM_EXIT_POLLS × POLL_INTERVAL_MS = ثانية واحدة) — قراءة واحدة
 *   عابرة (تبديل نافذة لحظي، حوار نظام عابر) لا تُنهي التشخيص.
 * - قراءة بحزمة فارغة (نافذة انتقالية بلا حزمة) تُتجاهل ولا تُحسب غياباً.
 * - إن ظهر حوار انهيار في أي قراءة → CRASHED فوراً (انهيار مؤكد)، سواء
 *   كان التطبيق ما زال في المقدمة أم غادرها.
 * - إن ظهر حوار «لا يستجيب» في أي قراءة → ANR فوراً (تجمّد، لا انهيار).
 * - إن انتهت مدة المراقبة والتطبيق في المقدمة → ALIVE (ناجح).
 * - مدة البقاء حياً = آخر لحظة رُئي فيها التطبيق في المقدمة ناقص أول ظهور —
 *   لا لحظة اكتشاف الخروج (لأن الخروج يُكتشف بعد ثانية تأكيد).
 */
class MyAppsDiagnosisStateMachine(
    private val targetPackage: String,
    private val watchDurationMs: Long,
    private val graceMs: Long = MyAppsDiagnosisConfig.GRACE_WINDOW_MS,
    private val confirmExitPolls: Int = MyAppsDiagnosisConfig.CONFIRM_EXIT_POLLS,
    private val launchedAtMs: Long = 0L
) {
    enum class State { LAUNCHING, WATCHING, FINISHED }

    enum class FinishReason { ALIVE, CRASHED, ANR, EXITED_UNEXPECTEDLY, LAUNCH_FAILED }

    data class TickResult(
        val state: State,
        val finishReason: FinishReason?,
        /** مدة بقاء التطبيق حياً بالمللي ثانية حتى لحظة هذه القراءة. */
        val aliveMs: Long
    )

    private var state: State = State.LAUNCHING
    private var finishReason: FinishReason? = null
    private var firstSeenAtMs: Long? = null
    private var lastSeenForegroundAtMs: Long? = null
    private var awayPolls: Int = 0

    val currentState: State get() = state
    val isFinished: Boolean get() = state == State.FINISHED

    /**
     * قراءة واحدة من المراقبة.
     * @param foregroundPackage حزمة النافذة الأمامية الآن ("" إن تعذّرت قراءتها).
     * @param crashDialogVisible هل ظهر حوار انهيار على الشاشة الآن؟
     * @param anrDialogVisible هل ظهر حوار «لا يستجيب» (تجمّد) على الشاشة الآن؟
     *   حوار التجمّد ليس انهياراً — يُنهي بـ ANR لا CRASHED (v1.0.11 ر-5).
     * @param nowMs الساعة الحالية بالمللي ثانية (يمرّرها المنسّق).
     */
    fun onTick(
        foregroundPackage: String,
        crashDialogVisible: Boolean,
        anrDialogVisible: Boolean = false,
        nowMs: Long
    ): TickResult {
        if (state == State.FINISHED) {
            return TickResult(state, finishReason, currentAliveMs(nowMs))
        }

        // التطبيق مرئي في المقدمة في هذه القراءة — يُسجَّل أولاً قبل أي قرار
        // إنهاء، حتى تشمل مدة البقاء حياً هذه القراءة نفسها (مثال: حوار انهيار
        // يظهر والتطبيق في المقدمة — مدة البقاء حتى لحظة الانهيار، لا حتى
        // القراءة السابقة).
        if (foregroundPackage == targetPackage) {
            if (firstSeenAtMs == null) firstSeenAtMs = nowMs
            lastSeenForegroundAtMs = nowMs
            if (state == State.LAUNCHING) state = State.WATCHING
        }

        if (crashDialogVisible) {
            finish(FinishReason.CRASHED)
            return TickResult(state, finishReason, currentAliveMs(nowMs))
        }

        if (anrDialogVisible) {
            finish(FinishReason.ANR)
            return TickResult(state, finishReason, currentAliveMs(nowMs))
        }

        when (state) {
            State.LAUNCHING -> {
                if (nowMs - launchedAtMs > graceMs) {
                    // مهلة الإطلاق انتهت دون أن يظهر التطبيق — سواء كانت القراءات
                    // لحزم أخرى أو فارغة (نافذة انتقالية). لا ننتظر إلى الأبد.
                    finish(FinishReason.LAUNCH_FAILED)
                }
                // داخل المهلة: قراءة فارغة أو حزمة أخرى تعني «لم يظهر بعد» — ننتظر.
            }
            State.WATCHING -> {
                if (foregroundPackage == targetPackage) {
                    awayPolls = 0
                    val firstSeen = firstSeenAtMs ?: nowMs
                    if (nowMs - firstSeen >= watchDurationMs) {
                        finish(FinishReason.ALIVE)
                    }
                } else if (foregroundPackage.isBlank()) {
                    // نافذة انتقالية — تُتجاهل ولا تُحسب غياباً.
                } else {
                    awayPolls++
                    if (awayPolls >= confirmExitPolls) {
                        finish(FinishReason.EXITED_UNEXPECTEDLY)
                    }
                }
            }
            State.FINISHED -> {
                // لا يُوصل إليها — الإرجاع المبكر أعلاه يغطي الحالة المنتهية.
            }
        }
        return TickResult(state, finishReason, currentAliveMs(nowMs))
    }

    private fun currentAliveMs(nowMs: Long): Long {
        val firstSeen = firstSeenAtMs ?: return 0L
        val lastSeen = lastSeenForegroundAtMs ?: return 0L
        return if (state == State.FINISHED && finishReason == FinishReason.ALIVE) {
            watchDurationMs
        } else {
            (lastSeen - firstSeen).coerceAtLeast(0L)
        }
    }

    private fun finish(reason: FinishReason) {
        finishReason = reason
        state = State.FINISHED
    }
}
