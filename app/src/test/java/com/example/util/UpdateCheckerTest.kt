package com.example.util

import com.example.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات منطق مقارنة الإصدارات في UpdateChecker (مقارنة رقمية جزءاً بجزء).
 */
class UpdateCheckerTest {

    @Test
    fun `current version always equals the built version name`() {
            // درس v1.0.9: بقي الثابت "1.0.8" يدويًا فأظهرت النسخة 1.0.9 بطاقة
        // تحديث كاذبة دائمة. هذا الاختبار يمنع تكرار ذلك في CI.
        assertEquals(BuildConfig.VERSION_NAME, UpdateChecker.CURRENT_VERSION)
    }
    
    @Test
    fun `1_0_10 is newer than 1_0_9`() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.10", "1.0.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.9", "1.0.10"))
    }

    @Test
    fun `leading v is ignored`() {
        assertTrue(UpdateChecker.isNewerVersion("v1.0.8", "1.0.7"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.8", "v1.0.7"))
        assertFalse(UpdateChecker.isNewerVersion("v1.0.7", "1.0.7"))
    }

    @Test
    fun `equal versions are not newer`() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.7", "1.0.7"))
        assertFalse(UpdateChecker.isNewerVersion("1.0", "1.0.0"))
    }

    @Test
    fun `missing parts count as zero`() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.1", "1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0", "1.0.1"))
    }

    @Test
    fun `firstNewsLine returns the first non-empty line`() {
        assertEquals(
            "إضافة فحص التحديث داخل التطبيق.",
            UpdateChecker.firstNewsLine("\nإضافة فحص التحديث داخل التطبيق.\n- تفصيل آخر\n")
        )
        assertEquals("", UpdateChecker.firstNewsLine("   \n  "))
    }

    // ---- v1.0.12 (البند 243): الفحص المميِّز — الفشل ليس «محدَّثاً» ----

    private fun latestJson(tag: String, apkUrl: String = "https://example.test/app.apk"): String =
        """{"apps":[{"repo":"-Vibe-coding","tag":"$tag","apkUrl":"$apkUrl","body":"notes"}]}"""

    @Test
    fun `parse newer version is Available`() {
        val result = UpdateChecker.parseLatestUpdateResult(latestJson("v99.0.0"))
        assertTrue(result is UpdateChecker.FetchResult.Available)
        assertEquals("99.0.0", (result as UpdateChecker.FetchResult.Available).update.version)
    }

    @Test
    fun `parse current version is UpToDate not Failed`() {
        // الرد الصالح بلا إصدار أحدث = محدَّث فعلاً (وليس فشلاً).
        val result = UpdateChecker.parseLatestUpdateResult(latestJson("v${UpdateChecker.CURRENT_VERSION}"))
        assertEquals(UpdateChecker.FetchResult.UpToDate, result)
    }

    @Test
    fun `parse older version is UpToDate not Failed`() {
        assertEquals(
            UpdateChecker.FetchResult.UpToDate,
            UpdateChecker.parseLatestUpdateResult(latestJson("v0.0.1"))
        )
    }

    @Test
    fun `parse malformed json is Failed not UpToDate`() {
        assertEquals(UpdateChecker.FetchResult.Failed, UpdateChecker.parseLatestUpdateResult("not json at all"))
        assertEquals(UpdateChecker.FetchResult.Failed, UpdateChecker.parseLatestUpdateResult("{}"))
        assertEquals(UpdateChecker.FetchResult.Failed, UpdateChecker.parseLatestUpdateResult("""{"apps":[]}"""))
    }

    @Test
    fun `parse malformed app fields fails without throwing`() {
        assertEquals(
            UpdateChecker.FetchResult.Failed,
            UpdateChecker.parseLatestUpdateResult("""{"apps":[{"repo":{},"tag":"v99.0.0","apkUrl":"https://example.test/app.apk"}]}""")
        )
        assertEquals(
            UpdateChecker.FetchResult.Failed,
            UpdateChecker.parseLatestUpdateResult("""{"apps":[{"repo":"-Vibe-coding","tag":{},"apkUrl":"https://example.test/app.apk"}]}""")
        )
        assertEquals(
            UpdateChecker.FetchResult.Failed,
            UpdateChecker.parseLatestUpdateResult("""{"apps":{}}""")
        )
    }

    @Test
    fun `parse response without our repo is Failed not UpToDate`() {
        val json = """{"apps":[{"repo":"other-app","tag":"v99.0.0","apkUrl":"https://example.test/app.apk","body":""}]}"""
        assertEquals(UpdateChecker.FetchResult.Failed, UpdateChecker.parseLatestUpdateResult(json))
    }

    @Test
    fun `parse blank tag or apk url is Failed not UpToDate`() {
        assertEquals(
            UpdateChecker.FetchResult.Failed,
            UpdateChecker.parseLatestUpdateResult(latestJson("v99.0.0", apkUrl = ""))
        )
        assertEquals(
            UpdateChecker.FetchResult.Failed,
            UpdateChecker.parseLatestUpdateResult(latestJson("", apkUrl = "https://example.test/app.apk"))
        )
    }
}
