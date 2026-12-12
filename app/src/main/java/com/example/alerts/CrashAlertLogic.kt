package com.example.alerts

import com.example.domain.model.CrashReport
import com.example.domain.model.Severity
import com.example.domain.model.isSimulatedQa
import java.util.Calendar

/**
 * منطق التنبيه والملخص الصباحي، نقي بلا أندرويد حتى يُختبر بالكامل.
 *
 * قواعد بسيطة وصادقة:
 * - أول مرة نرى فيها الأعطال لا ننبّه عن القديم؛ نضع خط أساس فقط.
 * - التنبيه للعطل المهم فقط: غير مُصلح، خطورته عالية أو حرجة، وليس تجريبياً.
 * - الأعطال الجديدة تُجمَّع في تنبيه واحد، وبين كل تنبيهين نصف ساعة على الأقل
 *   حتى لا يزعج التطبيق صاحبه؛ ما يصل أثناء الانتظار ينتظر ولا يضيع.
 * - الملخص الصباحي من البيانات الحقيقية فقط؛ بلا بيانات لا ملخص.
 */
object CrashAlertLogic {

    const val COOLDOWN_MS: Long = 30 * 60 * 1000L
    const val DAY_MS: Long = 24 * 60 * 60 * 1000L
    const val MORNING_HOUR: Int = 8
    private const val MAX_REMEMBERED_IDS = 200

    data class State(
        val initialized: Boolean = false,
        val baselineTimestamp: Long = 0L,
        val alertedIds: Set<String> = emptySet(),
        val lastAlertAt: Long = 0L
    )

    sealed interface Decision {
        /** أول رؤية: خط أساس فقط، لا تنبيه عن أعطال قديمة. */
        data class Baseline(val newState: State) : Decision

        /** لا جديد مهم. */
        data class None(val newState: State) : Decision

        /** جديد مهم لكننا داخل فترة الهدوء؛ ينتظر الفحص التالي ولا يُنسى. */
        data class Deferred(val pendingCount: Int, val newState: State) : Decision

        /** نبّه الآن، مجمّعاً في تنبيه واحد يفتح أحدث عطل. */
        data class Alert(val crashes: List<CrashReport>, val newState: State) : Decision
    }

    fun isImportant(crash: CrashReport): Boolean =
        !crash.isResolved &&
            !crash.isSimulatedQa() &&
            (crash.severity == Severity.HIGH || crash.severity == Severity.CRITICAL)

    fun decide(crashes: List<CrashReport>, state: State, now: Long): Decision {
        val real = crashes.filterNot { it.isSimulatedQa() }
        if (!state.initialized) {
            val baseline = real.maxOfOrNull { it.timestamp } ?: now
            return Decision.Baseline(
                state.copy(
                    initialized = true,
                    baselineTimestamp = baseline,
                    alertedIds = real.filter { isImportant(it) }.map { it.id }.toSet()
                )
            )
        }

        val fresh = real
            .filter { isImportant(it) }
            .filter { it.timestamp > state.baselineTimestamp && it.id !in state.alertedIds }
            .sortedByDescending { it.timestamp }

        if (fresh.isEmpty()) return Decision.None(state)

        if (state.lastAlertAt > 0L && now - state.lastAlertAt < COOLDOWN_MS) {
            return Decision.Deferred(fresh.size, state)
        }

        val remembered = (state.alertedIds + fresh.map { it.id })
            .toList()
            .takeLast(MAX_REMEMBERED_IDS)
            .toSet()
        return Decision.Alert(
            crashes = fresh,
            newState = state.copy(alertedIds = remembered, lastAlertAt = now)
        )
    }

    enum class Verdict { STABLE, ATTENTION, URGENT }

    data class MorningSummary(
        val newLastDay: Int,
        val fixedOfNew: Int,
        val openImportant: Int,
        val verdict: Verdict
    )

    /** null عندما لا توجد بيانات حقيقية أصلاً: لا ملخص مختلق. */
    fun morningSummary(crashes: List<CrashReport>, now: Long): MorningSummary? {
        val real = crashes.filterNot { it.isSimulatedQa() }
        if (real.isEmpty()) return null
        val since = now - DAY_MS
        val newLastDay = real.filter { it.timestamp >= since }
        val openImportant = real.count { isImportant(it) }
        val openCritical = real.any { isImportant(it) && it.severity == Severity.CRITICAL }
        return MorningSummary(
            newLastDay = newLastDay.size,
            fixedOfNew = newLastDay.count { it.isResolved },
            openImportant = openImportant,
            verdict = when {
                openCritical -> Verdict.URGENT
                openImportant > 0 -> Verdict.ATTENTION
                else -> Verdict.STABLE
            }
        )
    }

    /** كم ننتظر من الآن حتى الثامنة صباحاً التالية بالتوقيت المحلي. */
    fun delayUntilMorning(now: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        val target = (calendar.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, MORNING_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.timeInMillis <= now) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        return target.timeInMillis - now
    }
}
