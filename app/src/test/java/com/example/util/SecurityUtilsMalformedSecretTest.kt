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
}
