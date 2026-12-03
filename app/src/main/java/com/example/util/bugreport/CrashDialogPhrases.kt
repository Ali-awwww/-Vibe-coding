package com.example.util.bugreport

/**
 * عبارات حوار انهيار أندرويد — تُطابَق (بعد تطبيع العربية) على نصوص الشاشة
 * الملتقَطة لحظة خروج التطبيق، لتمييز الانهيار عن الخروج العادي.
 * المصدر: نصوص نظام أندرويد 14 («<App> keeps stopping» / «توقف التطبيق»).
 *
 * خالص Kotlin بلا اعتماد على صنف أندرويد، فيُختبر على JVM مباشرة.
 */
object CrashDialogPhrases {
    /** عبارات حوار الانهيار فقط — لا عبارات تجمّد هنا أبداً (v1.0.11 ر-5). */
    val PHRASES: List<String> = listOf(
        "توقف التطبيق",
        "التطبيق توقف",
        "توقف عن العمل",
        "keeps stopping",
        "has stopped"
    )

    /**
     * عبارات حوار التجمّد (ANR) — قائمة مستقلة. قبل v1.0.11 كانت مدموجة
     * مع عبارات الانهيار فصُنّف حوار «التطبيق لا يستجيب» انهياراً كودياً
     * خطأً، وحُلّل كـ FATAL EXCEPTION غير موجود أصلاً.
     */
    val ANR_PHRASES: List<String> = listOf(
        "isn't responding",
        // D7 (جولة ثانية): «not responding» بلا n't — صيغ OEM وترجمات
        // أخرى تقول «App is not responding» فكانت تُصنَّف NONE.
        "not responding",
        "لا يستجيب",
        "app isn't responding"
    )

    /** نوع الحوار الظاهر على الشاشة — يُميَّز قبل أي تصنيف للنتيجة. */
    enum class DialogKind { CRASH, ANR, NONE }

    /** يحدد نوع الحوار من نصوص الشاشة: الانهيار أولاً، ثم التجمّد. */
    fun detectDialogKind(visibleTexts: List<String>): DialogKind {
        if (visibleTexts.isEmpty()) return DialogKind.NONE
        val normalized = visibleTexts.joinToString(" | ") { text ->
            normalizeForMatch(text)
        }
        if (PHRASES.any { phrase ->
                val p = normalizeForMatch(phrase)
                p.isNotBlank() && normalized.contains(p)
            }) return DialogKind.CRASH
        if (ANR_PHRASES.any { phrase ->
                val p = normalizeForMatch(phrase)
                p.isNotBlank() && normalized.contains(p)
            }) return DialogKind.ANR
        return DialogKind.NONE
    }

    /**
     * تطبيع نصوص للمطابقة — إزالة التشكيل، توحيد الألف والياء، تصغير الإنجليزية.
     */
    fun normalizeForMatch(input: String): String {
        return input
            .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ى', 'ي')
            .trim()
            .lowercase()
    }

    /** هل تحتوي أي من نصوص الشاشة على عبارة انهيار؟ (التجمّد لا يُحسب انهياراً.) */
    fun containsCrashPhrase(visibleTexts: List<String>): Boolean =
        detectDialogKind(visibleTexts) == DialogKind.CRASH

    /** هل تحتوي أي من نصوص الشاشة على عبارة تجمّد (ANR)؟ */
    fun containsAnrPhrase(visibleTexts: List<String>): Boolean =
        detectDialogKind(visibleTexts) == DialogKind.ANR
}
