package com.example

import com.example.presentation.viewmodel.MyAppsDiagnosisConfig
import com.example.presentation.viewmodel.MyAppsDiagnosisStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات آلة حالات مراقبة التشخيص — خالصة Kotlin على JVM مباشرة
 * (بلا أندرويد وبلا Robolectric)، بنفس شكل اختبارات وكيل الهاتف v1.0.16.
 */
class MyAppsDiagnosisStateMachineTest {

    private val target = "com.example.target"
    private val other = "com.other.app"
    private val watchMs = 180_000L
    private val graceMs = 10_000L

    private fun machine(launchedAtMs: Long = 0L) =
        MyAppsDiagnosisStateMachine(
            targetPackage = target,
            watchDurationMs = watchMs,
            graceMs = graceMs,
            launchedAtMs = launchedAtMs
        )

    @Test
    fun `target in foreground moves LAUNCHING to WATCHING`() {
        val m = machine()
        val r = m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.WATCHING, r.state)
        assertNull(r.finishReason)
    }

    @Test
    fun `grace expiry without target means LAUNCH_FAILED`() {
        val m = machine()
        val r = m.onTick(other, crashDialogVisible = false, nowMs = graceMs + 1L)
        assertEquals(MyAppsDiagnosisStateMachine.State.FINISHED, r.state)
        assertEquals(
            MyAppsDiagnosisStateMachine.FinishReason.LAUNCH_FAILED,
            r.finishReason
        )
    }

    @Test
    fun `blank reads inside grace do not fail the launch`() {
        val m = machine()
        val r = m.onTick("", crashDialogVisible = false, nowMs = 5_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.LAUNCHING, r.state)
        assertNull(r.finishReason)
    }

    @Test
    fun `blank reads after grace still mean LAUNCH_FAILED`() {
        val m = machine()
        val r = m.onTick("", crashDialogVisible = false, nowMs = graceMs + 1L)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.LAUNCH_FAILED, r.finishReason)
    }

    @Test
    fun `crash dialog finishes CRASHED immediately even in LAUNCHING`() {
        val m = machine()
        val r = m.onTick(other, crashDialogVisible = true, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.FINISHED, r.state)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.CRASHED, r.finishReason)
    }

    @Test
    fun `crash dialog while target in foreground finishes CRASHED with alive time`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        val r = m.onTick(target, crashDialogVisible = true, nowMs = 4_000L)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.CRASHED, r.finishReason)
        assertEquals(3_000L, r.aliveMs)
    }

    @Test
    fun `one away poll does not finish the watch`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        val r = m.onTick(other, crashDialogVisible = false, nowMs = 1_500L)
        assertEquals(MyAppsDiagnosisStateMachine.State.WATCHING, r.state)
        assertNull(r.finishReason)
    }

    @Test
    fun `two consecutive away polls finish EXITED_UNEXPECTEDLY`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick(other, crashDialogVisible = false, nowMs = 1_500L)
        val r = m.onTick(other, crashDialogVisible = false, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.FINISHED, r.state)
        assertEquals(
            MyAppsDiagnosisStateMachine.FinishReason.EXITED_UNEXPECTEDLY,
            r.finishReason
        )
    }

    @Test
    fun `away poll resets when target returns to foreground`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick(other, crashDialogVisible = false, nowMs = 1_500L)
        val r = m.onTick(target, crashDialogVisible = false, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.WATCHING, r.state)
        val r2 = m.onTick(other, crashDialogVisible = false, nowMs = 2_500L)
        assertEquals(MyAppsDiagnosisStateMachine.State.WATCHING, r2.state)
    }

    @Test
    fun `blank reads while watching are ignored not counted as away`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick("", crashDialogVisible = false, nowMs = 1_500L)
        m.onTick("", crashDialogVisible = false, nowMs = 2_000L)
        val r = m.onTick(other, crashDialogVisible = false, nowMs = 2_500L)
        // قراءة غياب واحدة فقط بعد فراغات — لا تنهي بعد.
        assertEquals(MyAppsDiagnosisStateMachine.State.WATCHING, r.state)
    }

    @Test
    fun `watch duration elapsed with target foreground finishes ALIVE`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        val r = m.onTick(target, crashDialogVisible = false, nowMs = 1_000L + watchMs)
        assertEquals(MyAppsDiagnosisStateMachine.State.FINISHED, r.state)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.ALIVE, r.finishReason)
        assertEquals(watchMs, r.aliveMs)
    }

    @Test
    fun `just before watch duration ends stays WATCHING`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        val r = m.onTick(target, crashDialogVisible = false, nowMs = 1_000L + watchMs - 1L)
        assertEquals(MyAppsDiagnosisStateMachine.State.WATCHING, r.state)
    }

    @Test
    fun `finished state is sticky and keeps the first reason`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L + watchMs)
        val r = m.onTick(other, crashDialogVisible = true, nowMs = 1_000L + watchMs + 5_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.FINISHED, r.state)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.ALIVE, r.finishReason)
    }

    @Test
    fun `alive time is last seen minus first seen not detection time`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick(target, crashDialogVisible = false, nowMs = 5_000L)
        m.onTick(other, crashDialogVisible = false, nowMs = 5_500L)
        val r = m.onTick(other, crashDialogVisible = false, nowMs = 6_000L)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.EXITED_UNEXPECTEDLY, r.finishReason)
        // آخر ظهور 5000 - أول ظهور 1000 = 4000 (لا تشمل ثانية التأكيد).
        assertEquals(4_000L, r.aliveMs)
    }

    @Test
    fun `crash dialog after exit still reports CRASHED`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick(other, crashDialogVisible = false, nowMs = 1_500L)
        val r = m.onTick(other, crashDialogVisible = true, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.CRASHED, r.finishReason)
    }

    @Test
    fun `anr dialog finishes as ANR not CRASHED (v1_0_11 r-5)`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        val r = m.onTick(target, crashDialogVisible = false, anrDialogVisible = true, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.State.FINISHED, r.state)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.ANR, r.finishReason)
    }

    @Test
    fun `crash dialog still finishes as CRASHED when no ANR flag`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        val r = m.onTick(target, crashDialogVisible = true, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.CRASHED, r.finishReason)
    }

    @Test
    fun `anr dialog after exit still reports ANR`() {
        val m = machine()
        m.onTick(target, crashDialogVisible = false, nowMs = 1_000L)
        m.onTick(other, crashDialogVisible = false, nowMs = 1_500L)
        val r = m.onTick(other, crashDialogVisible = false, anrDialogVisible = true, nowMs = 2_000L)
        assertEquals(MyAppsDiagnosisStateMachine.FinishReason.ANR, r.finishReason)
    }

    @Test
    fun `config constants match the proven phone-agent pattern`() {
        assertEquals(10_000L, MyAppsDiagnosisConfig.GRACE_WINDOW_MS)
        assertEquals(500L, MyAppsDiagnosisConfig.POLL_INTERVAL_MS)
        assertEquals(2, MyAppsDiagnosisConfig.CONFIRM_EXIT_POLLS)
        assertEquals(180_000L, MyAppsDiagnosisConfig.DEFAULT_WATCH_MS)
        assertEquals(listOf(60_000L, 180_000L, 300_000L), MyAppsDiagnosisConfig.WATCH_OPTIONS_MS)
        assertEquals(180_000L, MyAppsDiagnosisConfig.BUG_REPORT_WAIT_MS)
        assertEquals(5_000L, MyAppsDiagnosisConfig.BUG_REPORT_POLL_MS)
        assertEquals(5, MyAppsDiagnosisConfig.SETTINGS_MAX_SCROLLS)
        assertEquals(120_000L, MyAppsDiagnosisConfig.CONSENT_TIMEOUT_MS)
        assertEquals(30_000, MyAppsDiagnosisConfig.MAX_ANALYSIS_CHARS)
        assertEquals(60_000L, MyAppsDiagnosisConfig.SILENCE_WARNING_AFTER_MS)
        assertTrue(MyAppsDiagnosisConfig.WATCH_OPTIONS_MS.contains(MyAppsDiagnosisConfig.DEFAULT_WATCH_MS))
    }
}
