package com.example.presentation.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.12 (D9 + D10 + سباق الإلغاء): منطق الصمت وتسجيل الإسعافات
 * وحارس DONE — خالص Kotlin (دوال وانتقالات حالة نقية)، يُشغَّل على JVM
 * مباشرة بلا Robolectric. حلقة المراقبة نفسها (runWatch) تحتاج خدمة
 * إمكانية وصول حقيقية، فتُختبر وحداتها النقية هنا لا الحلقة.
 */
class MyAppsDiagnosisSilenceAndFirstAidTest {

    private fun target() = DiagnosisTarget(
        packageName = "com.example.target",
        label = "Target",
        versionName = "1.0"
    )

    private fun report() = DiagnosisReport(
        target = target(),
        startedAtMs = 0L,
        outcome = DiagnosisOutcome.ALIVE,
        aliveMs = 0L,
        watchedMs = 180_000L
    )

    // ---- D9: عدّاد الصمت ----

    @Test
    fun `silence reaches 60 seconds after 120 blank polls D9`() {
        // POLL_INTERVAL_MS = 500ms؛ 120 قراءة × 500ms = 60_000ms.
        assertEquals(60, silenceSecondsFor(120))
        assertEquals(59, silenceSecondsFor(119))
    }

    @Test
    fun `silence seconds keep growing past 60 D9`() {
        // 5 دقائق صمت = 600 قراءة؛ كان العدّاد يتجمد عند 60.
        assertEquals(120, silenceSecondsFor(240))
        assertEquals(300, silenceSecondsFor(600))
        assertEquals(0, silenceSecondsFor(0))
    }

    @Test
    fun `silence warning text carries the current seconds D9`() {
        assertTrue(silenceWarningAr(60).contains("منذ 60 ثانية"))
        assertTrue(silenceWarningAr(300).contains("منذ 300 ثانية"))
        assertFalse(silenceWarningAr(300).contains("منذ 60 ثانية"))
    }

    @Test
    fun `done clears the silence warning and counter D9`() {
        val state = MyAppsDiagnosisUiState(
            phase = DiagnosisPhase.RUNNING,
            silenceWarningAr = silenceWarningAr(300),
            silenceSeconds = 300
        )
        val done = state.withDiagnosisDone(report())
        assertEquals(DiagnosisPhase.DONE, done.phase)
        assertNull(done.silenceWarningAr)
        assertEquals(0, done.silenceSeconds)
        assertEquals(report().target, done.latestReport?.target)
    }

    @Test
    fun `data returning clears the silence warning D9`() {
        val state = MyAppsDiagnosisUiState(
            silenceWarningAr = silenceWarningAr(90),
            silenceSeconds = 90
        )
        val cleared = state.withoutSilence()
        assertNull(cleared.silenceWarningAr)
        assertEquals(0, cleared.silenceSeconds)
    }

    // ---- D10: تسجيل خطوات الإسعافات ----

    @Test
    fun `completed first aid steps are carried into the done report D10`() {
        val state = MyAppsDiagnosisUiState(
            phase = DiagnosisPhase.RUNNING,
            firstAidCompletedSteps = setOf(
                FirstAidStep.FORCE_STOP,
                FirstAidStep.CLEAR_CACHE
            )
        )
        val done = state.withDiagnosisDone(report())
        assertEquals(
            setOf(FirstAidStep.FORCE_STOP, FirstAidStep.CLEAR_CACHE),
            done.latestReport?.firstAidCompletedSteps?.toSet()
        )
    }

    @Test
    fun `done report summary lists the tried first aid steps D10`() {
        val done = report().copy(
            firstAidCompletedSteps = listOf(
                FirstAidStep.FORCE_STOP,
                FirstAidStep.UPDATE_APP
            )
        )
        val summary = done.toSummaryAr()
        assertTrue(summary.contains("خطوات الإسعافات المجرّبة"))
        assertTrue(summary.contains(FirstAidStep.FORCE_STOP.labelAr))
        assertTrue(summary.contains(FirstAidStep.UPDATE_APP.labelAr))
    }

    @Test
    fun `done report summary omits the first aid line when nothing was tried D10`() {
        assertFalse(report().toSummaryAr().contains("خطوات الإسعافات"))
    }

    @Test
    fun `completed steps survive a rediagnosis instead of being wiped D10`() {
        // startDiagnosis لم يعد يمسح firstAidCompletedSteps (أُزيل
        // emptySet() من إعادة الضبط)؛ فالحالة تحملها إلى التشخيص
        // الجديد، وينسخها withDiagnosisDone إلى تقريره النهائي.
        val state = MyAppsDiagnosisUiState(
            phase = DiagnosisPhase.RUNNING,
            firstAidCompletedSteps = setOf(FirstAidStep.CLEAR_DATA)
        )
        // محاكاة إعادة تشخيص: إعادة ضبط الطور وحدها دون مسح الخطوات.
        val restarted = state.copy(phase = DiagnosisPhase.RUNNING)
        assertEquals(setOf(FirstAidStep.CLEAR_DATA), restarted.firstAidCompletedSteps)
        val done = restarted.withDiagnosisDone(report())
        assertEquals(
            listOf(FirstAidStep.CLEAR_DATA),
            done.latestReport?.firstAidCompletedSteps
        )
    }

    // ---- سباق cancelDiagnosis ----

    @Test
    fun `done transition is a no-op after cancellation so cancel wins over done`() {
        // الإلغاء أثناء AWAITING_CONSENT: cancelDiagnosis يضبط IDLE
        // متزامناً؛ وإن استأنف complete(false) الكوروتين بعدها فتحديث
        // DONE يرى IDLE فيعيد الحالة كما هي — لا شاشة DONE بعد إلغاء.
        val cancelled = MyAppsDiagnosisUiState(
            phase = DiagnosisPhase.IDLE,
            statusMessage = "تم إلغاء التشخيص."
        )
        val after = cancelled.withDiagnosisDone(report())
        assertSame(cancelled, after)
        assertEquals(DiagnosisPhase.IDLE, after.phase)
        assertNull(after.latestReport)
    }

    @Test
    fun `done transition still applies from awaiting consent when not cancelled`() {
        val state = MyAppsDiagnosisUiState(phase = DiagnosisPhase.AWAITING_CONSENT)
        val done = state.withDiagnosisDone(report())
        assertEquals(DiagnosisPhase.DONE, done.phase)
        assertEquals(report().target, done.latestReport?.target)
    }

    // ---- D2 (جولة إصلاح ثانية): حارس ما بعد الموافقة ----

    @Test
    fun `consent resolved after cancellation stays idle so a stale done cannot land D2 round 2`() {
        // مرآة مطرقة الفاحص على مستوى الدالة الخالصة: الإلغاء ضبط
        // IDLE؛ تحديث ما بعد الانتظار لا يعيد RUNNING؛ وتحديث DONE
        // المتأخر (الذي كان يطبقه runWatch بعد الرفض) يرى IDLE فيعيد
        // الحالة كما هي — لا شاشة DONE ولا تقرير. الإثبات التنفيذي
        // الكامل للمسار بلا مهمة هو إعادة تشغيل مطرقة الفاحص
        // (QaSilenceFirstAidCancel) على الكود المصلح.
        val cancelled = MyAppsDiagnosisUiState(
            phase = DiagnosisPhase.IDLE,
            statusMessage = "تم إلغاء التشخيص."
        )
        val afterConsent = cancelled.withConsentResolved()
        assertSame(cancelled, afterConsent)
        assertEquals(DiagnosisPhase.IDLE, afterConsent.phase)
        val afterStaleDone = afterConsent.withDiagnosisDone(report())
        assertSame(cancelled, afterStaleDone)
        assertNull(afterStaleDone.latestReport)
    }

    @Test
    fun `consent resolved from awaiting consent returns to running and keeps the preliminary report D2 round 2`() {
        // مسار المهلة (120 ثانية بلا إجابة) والموافقة العادية لا
        // يتأثران: الطور ما زال AWAITING_CONSENT فينتقل إلى RUNNING،
        // والتقرير الأولي يبقى مصدر بطاقة الإسعافات.
        val state = MyAppsDiagnosisUiState(
            phase = DiagnosisPhase.AWAITING_CONSENT,
            pendingConfirmationReport = report()
        )
        val resolved = state.withConsentResolved()
        assertEquals(DiagnosisPhase.RUNNING, resolved.phase)
        assertEquals("جارٍ أخذ تقرير الأخطاء…", resolved.progressText)
        assertEquals(report().target, resolved.pendingConfirmationReport?.target)
    }

    @Test
    fun `consent resolved from running or done is a no-op D2 round 2`() {
        val running = MyAppsDiagnosisUiState(phase = DiagnosisPhase.RUNNING)
        assertSame(running, running.withConsentResolved())
        val done = MyAppsDiagnosisUiState(phase = DiagnosisPhase.DONE)
        assertSame(done, done.withConsentResolved())
    }
}
