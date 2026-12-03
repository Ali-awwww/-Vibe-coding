package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.util.bugreport.CrashDialogPhrases

/**
 * خدمة إمكانية الوصول لتشخيص تطبيقات المستخدم (v1.0.10 — البند 120).
 *
 * سطح صغير مقصود — مكيفة (وليست منسوخة) من نمط وكيل الهاتف v1.0.16:
 * التقاط الشاشة الحالية (الحزمة الأمامية + النصوص الظاهرة)، النقر حسب النص
 * بأولوية المطابقة الدقيقة، التمرير، الرجوع، فتح ستارة الإشعارات.
 *
 * لا تُنفَّذ أي مهمة ثقيلة عند وصول الأحداث — المنسّق (ViewModel) يستطلع
 * [captureCurrentScreen] كل 500ms أثناء المراقبة. لا تُقرأ كلمات مرور
 * ولا حقول حساسة أبداً: إن ظهر حقل كلمة مرور على الشاشة يُرفض النقر.
 */
class MyAppsDiagnosisAccessibilityService : AccessibilityService() {

    data class ScreenSnapshot(
        val foregroundPackage: String,
        val visibleTexts: List<String>
    ) {
        /** هل ظهر حوار انهيار على الشاشة الآن؟ (حوار التجمّد لا يُحسب هنا.) */
        val crashDialogVisible: Boolean
            get() = CrashDialogPhrases.containsCrashPhrase(visibleTexts)

        /** هل ظهر حوار «لا يستجيب» (تجمّد ANR) على الشاشة الآن؟ (v1.0.11 ر-5) */
        val anrDialogVisible: Boolean
            get() = CrashDialogPhrases.containsAnrPhrase(visibleTexts)
    }

    companion object {
        /** النسخة المربوطة حالياً (null إن لم تكن الخدمة مفعّلة). */
        var instance: MyAppsDiagnosisAccessibilityService? = null
            private set

        internal fun normalizeForMatch(input: String): String =
            CrashDialogPhrases.normalizeForMatch(input)

        /**
         * أولوية المطابقة: دقيقة (3) ثم بادئة (2) ثم جزئية (1) — لمنع النقر
         * الخاطئ على أول سلسلة جزئية.
         */
        internal fun matchPriorityScore(
            normalizedQuery: String,
            text: String,
            contentDesc: String
        ): Int {
            if (normalizedQuery.isEmpty()) return 0
            val t = normalizeForMatch(text)
            val d = normalizeForMatch(contentDesc)
            return when {
                t == normalizedQuery || d == normalizedQuery -> 3
                t.startsWith(normalizedQuery) || d.startsWith(normalizedQuery) -> 2
                t.contains(normalizedQuery) || d.contains(normalizedQuery) -> 1
                else -> 0
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo = serviceInfo?.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 0L
        } ?: AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 0L
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // لا عمل هنا عمداً — المنسّق يستطلع الشاشة عند الحاجة.
    }

    override fun onInterrupt() {
        // لا عمل.
    }

    /** الحزمة الأمامية الآن ("" إن تعذّرت قراءتها). */
    fun currentForegroundPackage(): String {
        val root = rootInActiveWindow ?: windows?.firstOrNull { it.isActive }?.root
            ?: return ""
        return try {
            root.packageName?.toString().orEmpty()
        } finally {
            safeRecycle(root)
        }
    }

    /** لقطة الشاشة الحالية: الحزمة الأمامية + كل النصوص الظاهرة. */
    fun captureCurrentScreen(): ScreenSnapshot? {
        val root = rootInActiveWindow ?: windows?.firstOrNull { it.isActive }?.root
            ?: return null
        val acquired = mutableListOf<AccessibilityNodeInfo>()
        return try {
            val texts = mutableListOf<String>()
            collectNodes(root, acquired) { node ->
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                if (text.isNotBlank()) texts.add(text)
                if (desc.isNotBlank()) texts.add(desc)
                // الجمع دائماً — المرشَّح هنا للتجميع لا للترشيح.
                true
            }
            ScreenSnapshot(
                foregroundPackage = root.packageName?.toString().orEmpty(),
                visibleTexts = texts
            )
        } finally {
            acquired.distinct().forEach { safeRecycle(it) }
            safeRecycle(root)
        }
    }

    /**
     * ينقر أفضل عنصر مطابق للنص (دقيق ثم بادئة ثم جزئي). يرفض النقر إن ظهر
     * حقل كلمة مرور على الشاشة — لا يُنقر أبداً قرب بيانات حساسة.
     */
    fun findAndClickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: windows?.firstOrNull { it.isActive }?.root
            ?: return false
        val acquiredNodes = mutableListOf<AccessibilityNodeInfo>()
        try {
            val normalizedQuery = normalizeForMatch(query)
            if (normalizedQuery.isEmpty()) return false
            if (hasPasswordField(root, acquiredNodes)) return false

            val candidates = collectNodes(root, acquiredNodes) { node ->
                node.isVisibleToUser && node.isEnabled && matchPriorityScore(
                    normalizedQuery = normalizedQuery,
                    text = node.text?.toString().orEmpty(),
                    contentDesc = node.contentDescription?.toString().orEmpty()
                ) > 0
            }
            val matches = candidates.sortedByDescending { node ->
                matchPriorityScore(
                    normalizedQuery = normalizedQuery,
                    text = node.text?.toString().orEmpty(),
                    contentDesc = node.contentDescription?.toString().orEmpty()
                )
            }
            for (match in matches) {
                var target: AccessibilityNodeInfo? = match
                while (target != null && !target.isClickable) {
                    val parent = target.parent
                    if (parent != null && parent !== root) {
                        acquiredNodes.add(parent)
                    }
                    target = parent
                }
                if (target != null && target.isVisibleToUser && target.isClickable && target.isEnabled) {
                    if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                }
            }
            return false
        } finally {
            acquiredNodes.distinct().forEach { safeRecycle(it) }
            safeRecycle(root)
        }
    }

    /** يمرّر أول عنصر قابل للتمرير إلى الأسفل. */
    fun scrollForward(): Boolean {
        val root = rootInActiveWindow ?: return false
        val acquiredNodes = mutableListOf<AccessibilityNodeInfo>()
        try {
            val scrollables = collectNodes(root, acquiredNodes) {
                it.isVisibleToUser && it.isEnabled && it.isScrollable
            }
            for (node in scrollables) {
                if (node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    return true
                }
            }
            return false
        } finally {
            acquiredNodes.distinct().forEach { safeRecycle(it) }
            safeRecycle(root)
        }
    }

    /** زر الرجوع العام. */
    fun navigateBack(): Boolean =
        performGlobalAction(GLOBAL_ACTION_BACK)

    /** يفتح ستارة الإشعارات. */
    fun openNotifications(): Boolean =
        performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    /** هل يوجد حقل كلمة مرور ظاهر على الشاشة؟ (يُجمَع في acquiredNodes لإعادة تدويره.) */
    private fun hasPasswordField(
        root: AccessibilityNodeInfo,
        acquiredNodes: MutableList<AccessibilityNodeInfo>
    ): Boolean {
        val passwordNodes = collectNodes(root, acquiredNodes) {
            it.isVisibleToUser && it.isPassword
        }
        return passwordNodes.isNotEmpty()
    }

    /**
     * يجمع كل العقد السليلة التي يحقق مرشّحها الشرط (الجذر نفسه لا يُضاف).
     * العقد المُجمَّعة تُعاد إلى المتصل لإعادة تدويرها — لا تُعاد تدويرها هنا.
     */
    private fun collectNodes(
        root: AccessibilityNodeInfo,
        acquired: MutableList<AccessibilityNodeInfo>,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        for (i in 0 until root.childCount) {
            root.getChild(i)?.let { stack.addLast(it) }
        }
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            acquired.add(node)
            if (predicate(node)) out.add(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return out
    }

    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        runCatching { node?.recycle() }
    }
}
