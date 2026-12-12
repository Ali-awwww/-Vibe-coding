package com.example.alerts

import com.example.domain.model.CrashReport
import com.example.domain.model.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CrashAlertLogicTest {

    private val now = 1_800_000_000_000L

    private fun crash(
        id: String,
        timestamp: Long,
        severity: Severity = Severity.HIGH,
        resolved: Boolean = false,
        simulated: Boolean = false
    ) = CrashReport(
        id = id,
        exceptionType = "java.lang.NullPointerException",
        message = "boom",
        timestamp = timestamp,
        severity = severity,
        isResolved = resolved,
        isSimulatedQaReport = simulated
    )

    @Test
    fun firstSightSetsBaselineWithoutAlertingAboutOldCrashes() {
        val old = listOf(crash("a", now - 1000), crash("b", now - 500))
        val decision = CrashAlertLogic.decide(old, CrashAlertLogic.State(), now)
        assertTrue(decision is CrashAlertLogic.Decision.Baseline)
        val state = (decision as CrashAlertLogic.Decision.Baseline).newState
        assertTrue(state.initialized)
        assertEquals(now - 500, state.baselineTimestamp)
    }

    @Test
    fun newImportantCrashAlertsOnceAndOnlyOnce() {
        val baseline = CrashAlertLogic.decide(
            listOf(crash("old", now - 1000)),
            CrashAlertLogic.State(),
            now
        ) as CrashAlertLogic.Decision.Baseline

        val fresh = crash("new", now + 1000)
        val alert = CrashAlertLogic.decide(listOf(fresh), baseline.newState, now + 2000)
        assertTrue(alert is CrashAlertLogic.Decision.Alert)
        val alertState = (alert as CrashAlertLogic.Decision.Alert).newState
        assertEquals(listOf("new"), alert.crashes.map { it.id })

        val again = CrashAlertLogic.decide(
            listOf(fresh),
            alertState,
            now + CrashAlertLogic.COOLDOWN_MS + 5000
        )
        assertTrue(again is CrashAlertLogic.Decision.None)
    }

    @Test
    fun severalNewCrashesAreGroupedIntoOneAlert() {
        val baseline = CrashAlertLogic.State(initialized = true, baselineTimestamp = now)
        val crashes = listOf(
            crash("1", now + 1000),
            crash("2", now + 2000, Severity.CRITICAL),
            crash("3", now + 3000)
        )
        val decision = CrashAlertLogic.decide(crashes, baseline, now + 4000)
        assertTrue(decision is CrashAlertLogic.Decision.Alert)
        val alert = decision as CrashAlertLogic.Decision.Alert
        assertEquals(3, alert.crashes.size)
        assertEquals("3", alert.crashes.first().id) // الأحدث أولاً: يفتحه الضغط
    }

    @Test
    fun cooldownDefersWithoutForgetting() {
        val state = CrashAlertLogic.State(
            initialized = true,
            baselineTimestamp = now,
            lastAlertAt = now
        )
        val fresh = crash("new", now + 1000)
        val deferred = CrashAlertLogic.decide(listOf(fresh), state, now + 60_000)
        assertTrue(deferred is CrashAlertLogic.Decision.Deferred)
        assertEquals(1, (deferred as CrashAlertLogic.Decision.Deferred).pendingCount)

        val later = CrashAlertLogic.decide(
            listOf(fresh),
            deferred.newState,
            now + CrashAlertLogic.COOLDOWN_MS + 1000
        )
        assertTrue(later is CrashAlertLogic.Decision.Alert)
    }

    @Test
    fun unimportantResolvedAndSimulatedCrashesNeverAlert() {
        val state = CrashAlertLogic.State(initialized = true, baselineTimestamp = now)
        val crashes = listOf(
            crash("low", now + 1000, Severity.LOW),
            crash("medium", now + 2000, Severity.MEDIUM),
            crash("fixed", now + 3000, Severity.CRITICAL, resolved = true),
            crash("qa", now + 4000, Severity.CRITICAL, simulated = true)
        )
        val decision = CrashAlertLogic.decide(crashes, state, now + 5000)
        assertTrue(decision is CrashAlertLogic.Decision.None)
    }

    @Test
    fun morningSummaryIsNullWithoutRealData() {
        assertNull(CrashAlertLogic.morningSummary(emptyList(), now))
        assertNull(
            CrashAlertLogic.morningSummary(
                listOf(crash("qa", now, simulated = true)),
                now
            )
        )
    }

    @Test
    fun morningSummaryCountsRealNumbersAndVerdict() {
        val crashes = listOf(
            crash("new-open", now - 1000, Severity.HIGH),
            crash("new-fixed", now - 2000, Severity.HIGH, resolved = true),
            crash("old-open", now - CrashAlertLogic.DAY_MS - 1000, Severity.CRITICAL)
        )
        val summary = CrashAlertLogic.morningSummary(crashes, now)!!
        assertEquals(2, summary.newLastDay)
        assertEquals(1, summary.fixedOfNew)
        assertEquals(2, summary.openImportant)
        assertEquals(CrashAlertLogic.Verdict.URGENT, summary.verdict)
    }

    @Test
    fun morningSummaryStableWhenNothingImportantOpen() {
        val crashes = listOf(
            crash("fixed", now - 1000, Severity.CRITICAL, resolved = true),
            crash("low", now - 2000, Severity.LOW)
        )
        val summary = CrashAlertLogic.morningSummary(crashes, now)!!
        assertEquals(0, summary.openImportant)
        assertEquals(CrashAlertLogic.Verdict.STABLE, summary.verdict)
    }

    @Test
    fun delayUntilMorningLandsOnNextEightAm() {
        val morning = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 7)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(
            60 * 60 * 1000L,
            CrashAlertLogic.delayUntilMorning(morning.timeInMillis)
        )
        val evening = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(
            12 * 60 * 60 * 1000L,
            CrashAlertLogic.delayUntilMorning(evening.timeInMillis)
        )
    }
}
