package com.example.util.bugreport

/**
 * عبارات حوار انهيار أندرويد — تُطابَق (بعد تطبيع العربية) على نصوص الشاشة
 * الملتقَطة لحظة خروج التطبيق، لتمييز الانهيار عن الخروج العادي.
 * المصدر: نصوص نظام أندرويد 14 («<App> keeps stopping» / «توقف التطبيق»).
 *
 * خالص Kotlin بلا اعتماد على صنف أندرويد، فيُختبر على JVM مباشرة.
 */
object CrashDialogPhrases {
    val PHRASES: List<String> = listOf(
        "توقف التطبيق",
        "التطبيق توقف",
        "توقف عن العمل",
        "keeps stopping",
        "has stopped",
        "isn't responding",
        "لا يستجيب",
        "app isn't responding"
    )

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

    /** هل تحتوي أي من نصوص الشاشة على عبارة انهيار؟ */
    fun containsCrashPhrase(visibleTexts: List<String>): Boolean {
        if (visibleTexts.isEmpty()) return false
        val normalized = visibleTexts.joinToString(" | ") { text ->
            normalizeForMatch(text)
        }
        return PHRASES.any { phrase ->
            val normalizedPhrase = normalizeForMatch(phrase)
            normalizedPhrase.isNotBlank() && normalized.contains(normalizedPhrase)
        }
    }
}
