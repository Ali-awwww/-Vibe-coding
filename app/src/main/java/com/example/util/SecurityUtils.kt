package com.example.util

import android.util.Base64
import android.util.Log
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.os.Build
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.KeyStore
import javax.crypto.KeyGenerator

object SecurityUtils {

    private val secureRandom = SecureRandom()
    private const val SECRET_KEY_ALIAS = "vibe_coding_api_keys_v1"
    private val robolectricFallbackKey by lazy {
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }

    private fun getOrCreateSecretKey(): java.security.Key {
        return try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keyStore.getKey(SECRET_KEY_ALIAS, null)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    SECRET_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generator.generateKey()
        } catch (error: Exception) {
            if (Build.FINGERPRINT == "robolectric" || System.getProperty("robolectric.version") != null) {
                robolectricFallbackKey
            } else {
                throw error
            }
        }
    }

    // Rate Limiting tracker: projectId -> list of request timestamps
    private val rateLimitTracker = ConcurrentHashMap<String, MutableList<Long>>()
    private const val MAX_REQUESTS_PER_MINUTE = 60
    private const val WINDOW_MS = 60000L

    // 1. Password Hashing (single SHA-256 with Salt — NOT PBKDF2: exactly one
    // digest round, salt prepended before the password. Do not "upgrade" this
    // construction in place: stored hashes were created with it and must keep
    // verifying. A stronger KDF would need a versioned hash format + migration.)
    fun generateSalt(): String {
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        return Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun hashPassword(password: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt.toByteArray(StandardCharsets.UTF_8))
        val hashedBytes = md.digest(password.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(hashedBytes, Base64.NO_WRAP)
    }

    fun verifyPassword(password: String, salt: String, expectedHash: String): Boolean {
        val calculated = hashPassword(password, salt)
        return MessageDigest.isEqual(calculated.toByteArray(), expectedHash.toByteArray())
    }

    // 2. AES-GCM encryption backed by the non-exportable Android Keystore.
    /**
     * حذف مفتاح التشفير نفسه من مخزن مفاتيح أندرويد (عند حذف الحساب).
     * بعدها أي قيمة مشفرة متبقية في أي مكان تصبح غير قابلة للفك،
     * وعند أول تشفير لاحق يُنشأ مفتاح جديد تلقائياً.
     * يعيد true إن حُذف المفتاح أو لم يكن موجوداً أصلاً.
     */
    fun deleteEncryptionKey(): Boolean {
        return try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(SECRET_KEY_ALIAS)) {
                keyStore.deleteEntry(SECRET_KEY_ALIAS)
            }
            !keyStore.containsAlias(SECRET_KEY_ALIAS)
        } catch (error: Exception) {
            if (Build.FINGERPRINT == "robolectric" || System.getProperty("robolectric.version") != null) {
                // مفتاح الاختبار في الذاكرة فقط، لا شيء محفوظاً ليُحذف.
                true
            } else {
                Log.w("SecurityUtils", "deleteEncryptionKey failed", error)
                false
            }
        }
    }

    fun encryptSecret(plainText: String): String {
        if (plainText.isBlank()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // With randomizedEncryptionRequired=true, Android Keystore must generate the IV.
        // Passing a caller-provided IV throws "Caller-provided IV not permitted" on device.
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return "ENC2:" + Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    fun decryptSecret(cipherText: String?): String {
        // D6 (جولة ثانية): الوسيط يقبل null — مستدعٍ Java كان يرمي
        // NullPointerException من فحص Intrinsics قبل كتلة try/catch،
        // فادعاء «لا يرمي أبداً» لم يكن صحيحاً إلا لمستدعي Kotlin.
        // null تعني «لا قيمة مخزنة» فتُعامل كمفقود وتعيد "".
        if (cipherText == null) return ""
        // v1.0.11 (F1): TOTAL — never throws. A malformed stored ENC2: value
        // (bad Base64, too short, bad GCM tag, Keystore failure) used to throw
        // from here and crash IntegrationsScreen during composition, which
        // called this directly inside Text(...). Every failure now logs and
        // returns "" ("missing credential" — the key must be re-entered).
        return try {
            decryptSecretOrThrow(cipherText)
        } catch (e: Exception) {
            Log.w("SecurityUtils", "decryptSecret failed on a stored value; treating as missing", e)
            ""
        }
    }

    private fun decryptSecretOrThrow(cipherText: String): String {
        if (cipherText.isBlank() || cipherText.startsWith("ENC:")) return ""
        if (!cipherText.startsWith("ENC2:")) {
            // v1.0.9: a stored value that is not ENC2:-encrypted is REFUSED, never
            // returned as-is. The old behaviour silently treated unencrypted material
            // as a valid credential, so a plaintext secret stored by mistake worked
            // everywhere and was invisible. Callers treat "" as "missing credential"
            // (the key must be re-entered); see maskSecret and the repository
            // decryptSecret call sites. Existing ENC2: secrets are unaffected.
            Log.w("SecurityUtils", "decryptSecret refused a non-ENC2 secret: plaintext secrets are not accepted")
            return ""
        }
        val combined = Base64.decode(cipherText.removePrefix("ENC2:"), Base64.NO_WRAP)
        require(combined.size >= 28) { "Encrypted API key is malformed" }
        val iv = combined.copyOfRange(0, 12)
        val encrypted = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    fun maskSecret(secret: String): String {
        if (secret.isBlank()) return ""
        val decrypted = decryptSecret(secret)
        if (decrypted.isBlank()) return ""
        if (decrypted.length <= 6) return "••••••••"
        val prefix = decrypted.take(3)
        val suffix = decrypted.takeLast(3)
        return "$prefix••••••••••••$suffix"
    }

    // 3. PII & Sensitive Data Scrubber
    object PiiScrubber {
        private val EMAIL_REGEX = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
        private val IPV4_REGEX = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
        private val BEARER_REGEX = Regex("Bearer\\s+[a-zA-Z0-9._\\-~+=]+")
        private val PASSWORD_KEY_REGEX = Regex("(?i)(password|secret|token|apikey|api_key|auth)\\s*[:=]\\s*[\"']?([^\"'\\s,;&]+)[\"']?")
        private val CREDIT_CARD_REGEX = Regex("\\b(?:\\d[ -]*?){13,16}\\b")
        private val PHONE_REGEX = Regex("\\b(?:\\+?\\d{1,3}[- ]?)?\\(?\\d{3}\\)?[- ]?\\d{3}[- ]?\\d{4}\\b")

        fun scrub(text: String): String {
            if (text.isBlank()) return text
            var result = text
            // Scrub Passwords & Tokens
            result = PASSWORD_KEY_REGEX.replace(result) { match ->
                val key = match.groupValues[1]
                "$key=[REDACTED_SECRET]"
            }
            // Scrub Bearer Tokens
            result = BEARER_REGEX.replace(result, "Bearer [REDACTED_TOKEN]")
            // Scrub Emails
            result = EMAIL_REGEX.replace(result, "[REDACTED_EMAIL]")
            // Scrub IPs
            result = IPV4_REGEX.replace(result, "[REDACTED_IP]")
            // Scrub Credit Cards
            result = CREDIT_CARD_REGEX.replace(result, "[REDACTED_CARD]")
            // Scrub Phones
            result = PHONE_REGEX.replace(result, "[REDACTED_PHONE]")

            return result
        }
    }

    // 4. Webhook Security: HMAC Signature Verification
    fun verifyWebhookSignature(payload: String, secret: String, receivedSignatureHeader: String?): Boolean {
        if (receivedSignatureHeader.isNullOrBlank()) return false
        return try {
            val hmac = Mac.getInstance("HmacSHA256")
            val keySpec = SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
            hmac.init(keySpec)
            val hash = hmac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
            val calculatedSignature = hash.joinToString("") { "%02x".format(it) }

            // Support either raw hex or sha256=hex format
            val cleanReceived = receivedSignatureHeader.removePrefix("sha256=").trim()
            MessageDigest.isEqual(calculatedSignature.toByteArray(), cleanReceived.toByteArray())
        } catch (e: Exception) {
            false
        }
    }

    // 5. Rate Limiting Protection (60 requests/minute per source/project)
    fun checkRateLimit(key: String): Boolean {
        val now = System.currentTimeMillis()
        val list = rateLimitTracker.computeIfAbsent(key) { mutableListOf() }
        synchronized(list) {
            list.removeAll { now - it > WINDOW_MS }
            if (list.size >= MAX_REQUESTS_PER_MINUTE) {
                return false // Rate limit exceeded!
            }
            list.add(now)
            return true // Allowed
        }
    }
}
