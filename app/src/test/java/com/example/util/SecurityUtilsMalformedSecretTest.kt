package com.example.util

import com.example.util.SecurityUtils
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.0.11 (F1): decryptSecret is TOTAL — it must never throw, whatever
 * malformed value is stored. A corrupt ENC2: value used to crash
 * IntegrationsScreen during composition. Every case below must return ""
 * (never throw), while a genuine round-trip still decrypts.
 */
@RunWith(RobolectricTestRunner::class)
@Config
class SecurityUtilsMalformedSecretTest {

    @Test
    fun `malformed ENC2 bad Base64 returns empty instead of throwing`() {
        assertEquals("", SecurityUtils.decryptSecret("ENC2:!!!not-base64!!!"))
        assertEquals("", SecurityUtils.maskSecret("ENC2:!!!not-base64!!!"))
    }

    @Test
    fun `malformed ENC2 too short payload returns empty instead of throwing`() {
        // 3 bytes only — require(combined.size >= 28) used to throw here.
        val shortPayload = "ENC2:" + java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        assertEquals("", SecurityUtils.decryptSecret(shortPayload))
        assertEquals("", SecurityUtils.maskSecret(shortPayload))
    }

    @Test
    fun `malformed ENC2 empty payload returns empty instead of throwing`() {
        assertEquals("", SecurityUtils.decryptSecret("ENC2:"))
        assertEquals("", SecurityUtils.maskSecret("ENC2:"))
    }

    @Test
    fun `malformed ENC2 bad GCM tag returns empty instead of throwing`() {
        val encrypted = SecurityUtils.encryptSecret("real-secret-value")
        // Flip one byte inside the decoded payload so the GCM tag no longer
        // verifies — cipher.doFinal used to throw here.
        val raw = java.util.Base64.getDecoder().decode(encrypted.removePrefix("ENC2:"))
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 0x01).toByte()
        val tampered = "ENC2:" + java.util.Base64.getEncoder().encodeToString(raw)
        assertEquals("", SecurityUtils.decryptSecret(tampered))
        assertEquals("", SecurityUtils.maskSecret(tampered))
    }

    @Test
    fun `genuine round trip still decrypts after the hardening`() {
        val plain = "sk-or-v1-test-key-12345"
        val encrypted = SecurityUtils.encryptSecret(plain)
        assertEquals(plain, SecurityUtils.decryptSecret(encrypted))
    }

    @Test
    fun `null cipher text from a Java caller returns empty instead of throwing NPE D6`() {
        // A Java caller can pass null: the Kotlin Intrinsics null-check
        // used to run before the try/catch, so decryptSecret(null) threw
        // NullPointerException instead of returning "" like every other
        // malformed value. The parameter is now nullable (String?).
        assertEquals("", SecurityUtils.decryptSecret(null))
    }

    /**
     * v1.0.12 (تسوية ادعاء «32 قيمة مشوّهة»): بطارية الفاحص في
     * v1.0.11 (QaDecryptBatteryTest) صارت اختباراً مشحوناً هنا — قائمة
     * بيانات واحدة، كل قيمة فيها يجب أن تعيد "" دون أن ترمي، لـ
     * decryptSecret وmaskSecret معاً.
     *
     * العدّ بدقة من ملف البطارية: القائمة فيها 33 مدخلاً مسمّى، لكن
     * مدخلين يحملان القيمة نفسها حرفياً — "twenty-eight-zero-bytes"
     * (ByteArray(28) أصفار) و"prefix-plus-null-bytes-b64" (28 بايتاً
     * صفرية مكتوبة صراحةً) يشفّران إلى سلسلة Base64 واحدة — فعدد
     * القيم المميزة 32 لا 33، وادعاء «32 قيمة مشوّهة» صحيح على القيم
     * المميزة. الاختبار يثبت العدّ نفسه (distinct == 32) حتى لا يعود
     * الادعاء بلا دليل في المستودع.
     */
    @Test
    fun `battery of 32 distinct malformed values never throws and always returns empty`() {
        val valid = SecurityUtils.encryptSecret("battery-control-secret-123")
        val validRaw = java.util.Base64.getDecoder().decode(valid.removePrefix("ENC2:"))
        val tamperedTag = validRaw.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0x01).toByte() }
        val tamperedIv = validRaw.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val zeroIv = validRaw.copyOf().also { for (i in 0 until 12) it[i] = 0 }

        fun b64(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)

        val cases: List<Pair<String, String>> = listOf(
            "bad-base64" to "ENC2:!!!not-base64!!!",
            "empty-payload" to "ENC2:",
            "spaces-payload" to "ENC2:   ",
            "three-bytes" to ("ENC2:" + b64(byteArrayOf(1, 2, 3))),
            "twelve-bytes-iv-only" to ("ENC2:" + b64(ByteArray(12) { 7 })),
            "twenty-seven-bytes" to ("ENC2:" + b64(ByteArray(27) { 1 })),
            "twenty-eight-zero-bytes" to ("ENC2:" + b64(ByteArray(28))),
            "twenty-eight-random" to ("ENC2:" + b64(ByteArray(28) { (it * 37).toByte() })),
            "tampered-gcm-tag" to ("ENC2:" + b64(tamperedTag)),
            "tampered-iv" to ("ENC2:" + b64(tamperedIv)),
            "zero-iv-valid-tag-shape" to ("ENC2:" + b64(zeroIv)),
            "old-enc-prefix" to "ENC:YWJjZA==",
            "old-enc-prefix-junk" to "ENC:whatever-not-base64",
            "enc2-no-colon" to "ENC2YWJjZA==",
            "lowercase-prefix" to "enc2:YWJjZA==",
            "leading-space" to " ENC2:YWJjZA==",
            "space-after-colon" to "ENC2: YWJjZA==",
            "newline-in-payload" to "ENC2:YWJj\nZA==",
            "urlsafe-chars" to "ENC2:AB-_AB-_AB-_AB-_AB-_AB-_AB-_AB-_",
            "padding-only" to "ENC2:====",
            "missing-padding" to "ENC2:YWJjZA",
            "plaintext-secret" to "sk-or-v1-plaintext-should-be-refused",
            "empty-string" to "",
            "spaces-only" to "   ",
            "tab-newline-only" to "\t\n ",
            "arabic-text" to "مفتاح سري عربي",
            "arabic-enc2" to "ENC2:مفتاح",
            "huge-valid-base64" to ("ENC2:" + "A".repeat(100_000)),
            "huge-plaintext" to "x".repeat(1_000_000),
            "single-char" to "x",
            "just-prefix-letters" to "ENC",
            "double-prefix" to "ENC2:ENC2:YWJjZA==",
            // نفس قيمة "twenty-eight-zero-bytes" حرفياً (28 بايتاً صفرية)
            // — مدخل مكرر في البطارية الأصلية، يُبقى بأمانة النقل.
            "prefix-plus-null-bytes-b64" to ("ENC2:" + b64(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
        )
        assertEquals("battery must hold 33 named entries", 33, cases.size)
        assertEquals(
            "battery must hold exactly 32 DISTINCT malformed values " +
                "(the two 28-zero-bytes entries are the same value)",
            32, cases.map { it.second }.distinct().size
        )
        for ((label, value) in cases) {
            assertEquals("decryptSecret($label) must return empty", "", SecurityUtils.decryptSecret(value))
            assertEquals("maskSecret($label) must return empty", "", SecurityUtils.maskSecret(value))
        }
    }
}
