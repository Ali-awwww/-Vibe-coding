package com.example.util

import com.example.util.logcat.LogcatCrashParser

/**
 * تحليل فوري محلي لنص عطل يلصقه المطور قبل إنشاء حساب.
 *
 * لا شبكة ولا ذكاء اصطناعي هنا: تعرّف نمطي على اسم الاستثناء وموضعه
 * في التتبع، ليحصل المطور على شرح عربي بسيط خلال ثانية. الشرح تقديري
 * بطبيعته، والواجهة تقول ذلك صراحة.
 */
enum class PastedCrashKind {
    NULL_POINTER,
    INDEX_OUT_OF_BOUNDS,
    CLASS_CAST,
    ILLEGAL_STATE,
    ILLEGAL_ARGUMENT,
    NUMBER_FORMAT,
    ACTIVITY_NOT_FOUND,
    SECURITY,
    NETWORK,
    OUT_OF_MEMORY,
    STACK_OVERFLOW,
    VERSION_MISMATCH,
    INFLATE,
    DATABASE,
    CONCURRENT_MODIFICATION,
    TIMEOUT_ANR,
    NATIVE,
    UNKNOWN
}

data class PastedCrashExplanation(
    val kind: PastedCrashKind,
    /** الاسم التقني كما ظهر في النص، مثل java.lang.NullPointerException */
    val exceptionType: String,
    /** رسالة الاستثناء كما ظهرت، قد تكون فارغة */
    val message: String,
    /** أول موضع من كود المطور نفسه: Class.method (File.kt:123)، أو null */
    val location: String?,
    /** نوع السبب الجذري من سطر Caused by الأخير، أو null */
    val rootCauseType: String?
)

object PastedCrashAnalyzer {

    /** مثال جاهز لمن لا يملك نص عطل الآن. */
    const val SAMPLE_CRASH: String =
        "FATAL EXCEPTION: main\n" +
            "Process: com.example.shop, PID: 4211\n" +
            "java.lang.NullPointerException: Attempt to invoke virtual method " +
            "'java.lang.String com.example.shop.Order.getCustomerName()' on a null object reference\n" +
            "    at com.example.shop.OrdersScreen.showOrder(OrdersScreen.kt:87)\n" +
            "    at com.example.shop.MainActivity.onCreate(MainActivity.kt:42)\n" +
            "    at android.app.Activity.performCreate(Activity.java:8051)"

    private val EXCEPTION_LINE = Regex(
        """([\w.$]+(?:Exception|Error|Throwable))\s*(?::\s*(.*))?$"""
    )
    private val FRAME_LINE = Regex(
        """^\s*at\s+([\w.$]+)\.([\w$<>]+)\(([^)]*)\)"""
    )
    private val PROCESS_LINE = Regex("""Process:\s*([\w.]+)""")
    private val FRAMEWORK_PREFIXES = listOf(
        "android.", "androidx.", "java.", "javax.", "kotlin.", "kotlinx.",
        "com.android.", "dalvik.", "sun.", "jdk."
    )

    /**
     * يعيد شرحاً إن تعرّف على عطل في النص، وnull إن لم يجد عطلاً واضحاً
     * (الواجهة عندها تقول بصدق إنها لم تتعرف وتطلب النص الكامل).
     */
    fun analyze(text: String): PastedCrashExplanation? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val lines = trimmed.lines()

        // نص سجل كامل فيه FATAL EXCEPTION: نعيد استعمال المحلل الموجود.
        if (trimmed.contains("FATAL EXCEPTION", ignoreCase = true)) {
            val pkg = PROCESS_LINE.find(trimmed)?.groupValues?.get(1)
            if (pkg != null) {
                val parsed = LogcatCrashParser.parseLines(lines, setOf(pkg)).firstOrNull()
                if (parsed != null) {
                    return PastedCrashExplanation(
                        kind = kindOf(parsed.exceptionType, parsed.message),
                        exceptionType = parsed.exceptionType,
                        message = parsed.message,
                        location = firstOwnFrame(parsed.stackTrace.lines()),
                        rootCauseType = parsed.causedByChain.lastOrNull()
                            ?.let { EXCEPTION_LINE.find(it.trim())?.groupValues?.get(1) }
                    )
                }
            }
        }

        // عطل أصلي أو تجمّد.
        if (trimmed.contains("Fatal signal", ignoreCase = true)) {
            val signal = Regex("""Fatal signal\s+\d+\s*\((\w+)\)""")
                .find(trimmed)?.groupValues?.get(1) ?: "SIGSEGV"
            return PastedCrashExplanation(
                kind = PastedCrashKind.NATIVE,
                exceptionType = "Fatal signal ($signal)",
                message = "",
                location = firstOwnFrame(lines),
                rootCauseType = null
            )
        }
        if (trimmed.contains("ANR in ", ignoreCase = true)) {
            val reason = lines.firstOrNull { it.trim().startsWith("Reason:", true) }
                ?.substringAfter(":")?.trim().orEmpty()
            return PastedCrashExplanation(
                kind = PastedCrashKind.TIMEOUT_ANR,
                exceptionType = "ANR",
                message = reason,
                location = firstOwnFrame(lines),
                rootCauseType = null
            )
        }

        // نص تتبع ملصوق كما ينسخه المطور من Crashlytics أو Sentry أو السجل:
        // أول سطر استثناء ليس «Caused by»، وأول إطار من كوده هو الموضع.
        var exceptionType: String? = null
        var message = ""
        var rootCauseType: String? = null
        for (raw in lines) {
            val line = LogcatCrashParser.extractLogPayload(raw)
            val causedBy = line.startsWith("Caused by:", ignoreCase = true)
            val candidate = if (causedBy) line.substringAfter(":").trim() else line
            val match = EXCEPTION_LINE.find(candidate) ?: continue
            val type = match.groupValues[1]
            // سطر فيه كلمة Exception داخل جملة عادية ليس إعلان عطل.
            if (!type.contains('.') && !candidate.startsWith(type)) continue
            if (causedBy) {
                rootCauseType = type
            } else if (exceptionType == null) {
                exceptionType = type
                message = match.groupValues[2].trim()
            }
        }
        val type = exceptionType ?: return null
        val effectiveType = rootCauseType ?: type
        return PastedCrashExplanation(
            kind = kindOf(effectiveType, message),
            exceptionType = type,
            message = message,
            location = firstOwnFrame(lines),
            rootCauseType = rootCauseType
        )
    }

    private fun firstOwnFrame(lines: List<String>): String? {
        var firstFrame: String? = null
        for (raw in lines) {
            val line = LogcatCrashParser.extractLogPayload(raw)
            val match = FRAME_LINE.find(line) ?: continue
            val className = match.groupValues[1]
            val method = match.groupValues[2]
            val source = match.groupValues[3]
            val frame = "$className.$method" +
                if (source.isNotBlank() && source != "Unknown Source") " ($source)" else ""
            if (firstFrame == null) firstFrame = frame
            if (FRAMEWORK_PREFIXES.none { className.startsWith(it) }) return frame
        }
        return firstFrame
    }

    private fun kindOf(exceptionType: String, message: String): PastedCrashKind {
        val simple = exceptionType.substringAfterLast('.')
        val haystack = "$exceptionType $message"
        return when {
            simple.contains("NullPointer") -> PastedCrashKind.NULL_POINTER
            simple.contains("IndexOutOfBounds") || simple.contains("ArrayIndex") ->
                PastedCrashKind.INDEX_OUT_OF_BOUNDS
            simple.contains("ClassCast") -> PastedCrashKind.CLASS_CAST
            simple.contains("NumberFormat") -> PastedCrashKind.NUMBER_FORMAT
            simple.contains("IllegalArgument") -> PastedCrashKind.ILLEGAL_ARGUMENT
            simple.contains("IllegalState") -> PastedCrashKind.ILLEGAL_STATE
            simple.contains("ActivityNotFound") -> PastedCrashKind.ACTIVITY_NOT_FOUND
            simple.contains("Security") || haystack.contains("Permission Denial", true) ->
                PastedCrashKind.SECURITY
            simple.contains("OutOfMemory") -> PastedCrashKind.OUT_OF_MEMORY
            simple.contains("StackOverflow") -> PastedCrashKind.STACK_OVERFLOW
            simple.contains("NoSuchMethod") || simple.contains("NoSuchField") ||
                simple.contains("NoClassDefFound") || simple.contains("ClassNotFound") ->
                PastedCrashKind.VERSION_MISMATCH
            simple.contains("Inflate") -> PastedCrashKind.INFLATE
            simple.contains("SQLite") || simple.contains("Database") ->
                PastedCrashKind.DATABASE
            simple.contains("ConcurrentModification") ->
                PastedCrashKind.CONCURRENT_MODIFICATION
            simple.contains("UnknownHost") || simple.contains("ConnectException") ||
                simple.contains("SocketTimeout") || simple.contains("SocketException") ||
                simple.contains("SSL") || haystack.contains("Unable to resolve host", true) ->
                PastedCrashKind.NETWORK
            simple.contains("Timeout") -> PastedCrashKind.TIMEOUT_ANR
            else -> PastedCrashKind.UNKNOWN
        }
    }
}
