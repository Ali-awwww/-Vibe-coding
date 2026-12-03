package com.example.presentation.ui.components

import com.example.util.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.12 (البند 243): ترجمة نتيجة الفحص إلى حالة قسم التحديث —
 * الفشل يصير CheckFailed أبداً لا UpToDate.
 *
 * ملاحظة تحقق: هذا الملف يستورد UpdateSection.kt (شاشة Compose) فلا
 * يُترجم في حزمة kotlinc المحلية (بلا Compose)؛ يُشغَّل في CI ضمن
 * مجموعة الاختبارات الكاملة فقط. منطق التمييز نفسه (تحليل الرد إلى
 * Failed مقابل UpToDate) مثبت بالتنفيذ في UpdateCheckerTest تحت
 * Robolectric؛ وهنا تُثبت الترجمة وحدها.
 */
class UpdateSectionStateTest {

    @Test
    fun `failed fetch maps to CheckFailed not UpToDate`() {
        val state = mapFetchResultToSectionState(UpdateChecker.FetchResult.Failed)
        assertEquals(UpdateSectionState.CheckFailed, state)
        assertTrue(state !is UpdateSectionState.UpToDate)
    }

    @Test
    fun `up to date fetch maps to UpToDate`() {
        assertEquals(
            UpdateSectionState.UpToDate,
            mapFetchResultToSectionState(UpdateChecker.FetchResult.UpToDate)
        )
    }

    @Test
    fun `available fetch maps to Available with the update`() {
        val update = UpdateChecker.UpdateInfo(
            version = "99.0.0",
            tag = "v99.0.0",
            apkUrl = "https://example.test/app.apk",
            body = "notes"
        )
        val state = mapFetchResultToSectionState(UpdateChecker.FetchResult.Available(update))
        assertTrue(state is UpdateSectionState.Available)
        assertEquals(update, (state as UpdateSectionState.Available).update)
    }
}
