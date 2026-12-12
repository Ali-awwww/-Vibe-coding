package com.example.domain.model.quality

import kotlinx.serialization.Serializable

/**
 * Screen Completion Statuses according to Project Master Rules:
 * - Not Started
 * - UI In Progress
 * - UI Complete
 * - Backend In Progress
 * - Integration In Progress
 * - Testing In Progress
 * - Failed
 * - Blocked
 * - Verified
 * - Production Ready
 */
@Serializable
enum class ScreenCompletionStatus(val label: String, val labelAr: String) {
    NOT_STARTED("Not Started", "لم تبدأ"),
    UI_IN_PROGRESS("UI In Progress", "الشكل قيد العمل"),
    UI_COMPLETE("UI Complete", "الشكل جاهز"),
    BACKEND_IN_PROGRESS("Backend In Progress", "الحفظ قيد العمل"),
    INTEGRATION_IN_PROGRESS("Integration In Progress", "الربط قيد العمل"),
    TESTING_IN_PROGRESS("Testing In Progress", "قيد الاختبار"),
    FAILED("Failed", "لم تنجح"),
    BLOCKED("Blocked", "موقوفة"),
    VERIFIED("Verified", "تم فحصها"),
    PRODUCTION_READY("Production Ready", "جاهزة للنشر")
}

/**
 * Functional Modules within Crash Intelligence AI platform
 */
@Serializable
enum class ScreenModule(val titleEn: String, val titleAr: String) {
    CRASH_INTELLIGENCE("Crash Intelligence", "الأعطال"),
    VIBE_STUDIO("AI Vibe Studio", "بناء التطبيقات"),
    MODEL_TEAMS("AI Model Teams", "فرق الذكاء"),
    PLATFORM_CORE("Platform Core", "أساس التطبيق")
}

/**
 * 13 Strict Completion Criteria for screen acceptance
 */
@Serializable
enum class CompletionCriterion(
    val code: String,
    val titleEn: String,
    val titleAr: String,
    val description: String
) {
    HAS_REAL_DESIGN(
        "CRIT_01",
        "Real Design Exists",
        "شكل حقيقي للشاشة",
        "للشاشة شكل واضح ومكتمل يراه المستخدم"
    ),
    HAS_VALID_ROUTE(
        "CRIT_02",
        "Valid Type-Safe Route",
        "طريق صحيح للوصول إليها",
        "الشاشة مسجلة ويمكن فتحها من داخل التطبيق"
    ),
    HAS_VALID_NAVIGATION(
        "CRIT_03",
        "Valid Navigation & Back Stack",
        "تنقل ورجوع صحيحان",
        "يمكن الدخول إلى الشاشة والرجوع منها دون أن يضيع المستخدم"
    ),
    HAS_IDENTIFIED_DATA_SOURCE(
        "CRIT_04",
        "Identified Data Source",
        "بياناتها معروفة المصدر",
        "تعرف الشاشة من أين تأتي بياناتها"
    ),
    HAS_BACKEND_IF_NEEDED(
        "CRIT_05",
        "Backend Connected (If Needed)",
        "حفظ البيانات عند الحاجة",
        "ما يحتاج أن يبقى محفوظاً يُحفظ فعلاً ولا يضيع"
    ),
    HAS_CONNECTED_API_IF_NEEDED(
        "CRIT_06",
        "Connected API (If Needed)",
        "اتصال بالخدمات عند الحاجة",
        "الخدمات الخارجية التي تحتاجها الشاشة متصلة وتعمل"
    ),
    HAS_REAL_OPERATIONS(
        "CRIT_07",
        "Real Non-Cosmetic Operations",
        "أزرار تعمل فعلاً",
        "كل زر يفعل شيئاً حقيقياً لا شكلياً"
    ),
    HAS_LOADING_EMPTY_ERROR_STATES(
        "CRIT_08",
        "Loading, Empty & Error States",
        "حالات الانتظار والفراغ والخطأ",
        "الشاشة تخبر المستخدم عند الانتظار وعند الفراغ وعند الخطأ"
    ),
    HAS_APPROPRIATE_PERMISSIONS(
        "CRIT_09",
        "Appropriate Permissions & Security",
        "حماية وصلاحيات صحيحة",
        "لا يرى أحد بيانات غيره ولا تظهر المفاتيح السرية"
    ),
    HAS_TESTS(
        "CRIT_10",
        "Dedicated Tests Exist",
        "لها اختبارات",
        "توجد اختبارات تتأكد أن الشاشة تعمل"
    ),
    PASSES_REQUIRED_TESTS(
        "CRIT_11",
        "Passes Required Tests",
        "تنجح في اختباراتها",
        "كل اختبارات الشاشة تنجح دون كسر غيرها"
    ),
    PASSES_DESIGN_REVIEW(
        "CRIT_12",
        "Passes Design & Accessibility Review",
        "شكل مريح وواضح",
        "النص مقروء والأزرار كبيرة بما يكفي للمس"
    ),
    NO_UNCONNECTED_CORE_INTERACTIONS(
        "CRIT_13",
        "No Unconnected Core Interactions",
        "لا أزرار ميتة",
        "لا يوجد زر مهم لا يفعل شيئاً"
    )
}

/**
 * Evaluation of an individual criterion for a specific screen
 */
@Serializable
data class CriterionEvaluation(
    val criterion: CompletionCriterion,
    val isSatisfied: Boolean,
    val isApplicable: Boolean = true,
    val exemptionReason: String? = null,
    val evidence: String
)

/**
 * Complete Audit Record for a screen
 */
@Serializable
data class ScreenAuditRecord(
    val screenId: String,
    val screenName: String,
    val screenNameAr: String,
    val module: ScreenModule,
    val routeClass: String,
    val sourceFilePath: String,
    val testFilePath: String? = null,
    val status: ScreenCompletionStatus,
    val evaluations: Map<CompletionCriterion, CriterionEvaluation>,
    val unconnectedInteractions: List<String> = emptyList(),
    val activeBlockers: List<String> = emptyList(),
    val lastAuditTimestamp: Long = System.currentTimeMillis()
) {
    val totalApplicableCriteria: Int
        get() = evaluations.values.count { it.isApplicable }

    val satisfiedApplicableCriteria: Int
        get() = evaluations.values.count { it.isApplicable && it.isSatisfied }

    val completionRate: Float
        get() = if (totalApplicableCriteria > 0) {
            (satisfiedApplicableCriteria.toFloat() / totalApplicableCriteria.toFloat()) * 100f
        } else 0f

    val isFullyCompliant: Boolean
        get() = totalApplicableCriteria > 0 && satisfiedApplicableCriteria == totalApplicableCriteria && activeBlockers.isEmpty()
}

/**
 * Release Blocker Categories
 */
@Serializable
enum class BlockerCategory(val titleEn: String, val titleAr: String) {
    MISSING_CORE_PAGE("Missing Core Page", "صفحة أساسية مفقودة"),
    BROKEN_NAVIGATION("Broken Navigation", "مسار أساسي مكسور"),
    MOCK_OR_COSMETIC_OP("Cosmetic/Mock Operation", "عملية أساسية شكلية"),
    CRITICAL_SECURITY("Critical Security Vulnerability", "ثغرة أمنية حرجة"),
    FAILED_TEST("Failed Core Test", "اختبار أساسي فاشل"),
    DATA_LEAK("Data Leak", "تسريب بيانات حساسة"),
    FAKE_SUCCESS_CLAIM("Fake Success Claim", "ادعاء نجاح دون تنفيذ"),
    DISCONNECTED_CORE_INTEGRATION("Disconnected Core Integration", "تكامل أساسي لا يعمل")
}

@Serializable
enum class BlockerSeverity {
    CRITICAL_RELEASE_BLOCKER,
    MAJOR_WARNING,
    MINOR_DEBT
}

/**
 * Specific Release Blocker Item
 */
@Serializable
data class ReleaseBlocker(
    val id: String,
    val title: String,
    val titleAr: String,
    val category: BlockerCategory,
    val severity: BlockerSeverity,
    val description: String,
    val affectedScreenId: String? = null,
    val remediationHint: String,
    val isResolved: Boolean
)

/**
 * High-level Release Gate Verdict
 */
@Serializable
enum class GateVerdictStatus(val label: String, val labelAr: String) {
    BLOCKED("RELEASE BLOCKED", "لا تنشر بعد"),
    CONDITIONALLY_APPROVED("CONDITIONALLY APPROVED", "يصلح للنشر بشروط"),
    PRODUCTION_READY("PRODUCTION READY", "جاهز للنشر")
}

/**
 * Full Quality Gate Assessment Result
 */
@Serializable
data class QualityGateAssessment(
    val timestamp: Long,
    val verdict: GateVerdictStatus,
    val totalScreens: Int,
    val productionReadyScreens: Int,
    val verifiedScreens: Int,
    val inProgressScreens: Int,
    val failedOrBlockedScreens: Int,
    val overallCompletionPercentage: Float,
    val criticalBlockersCount: Int,
    val majorWarningsCount: Int,
    val routesTestedCount: Int,
    val functionsVerifiedCount: Int,
    val e2eTestsPassedCount: Int,
    val e2eTestsTotalCount: Int,
    val securityAuditPassed: Boolean,
    val designAuditPassed: Boolean,
    val blockers: List<ReleaseBlocker>,
    val screenAudits: List<ScreenAuditRecord>,
    val auditSummaryMarkdown: String
)
