package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * فحص التحديث داخل التطبيق من واجهة معرض التطبيقات.
 *
 * - فحص صامت في الخلفية عند فتح التطبيق: مرة واحدة في اليوم كحد أقصى عبر الشبكة،
 *   ولا يوقف التشغيل أبداً (أي خطأ يعيد null بصمت).
 * - مقارنة رقمية للإصدار جزءاً بجزء (1.0.10 أكبر من 1.0.9)، مع تجاهل 'v' في البداية.
 * - المصدر: GET https://apps-showcase.pages.dev/api/latest والبحث عن العنصر
 *   الذي فيه repo == "-Vibe-coding"، وأخذ tag وapkUrl وbody منه.
 */
object UpdateChecker {

    /**
     * الإصدار الحالي للتطبيق — يُقرأ من نسخة البناء نفسها (BuildConfig)،
     * فلا يُكتب يدوياً ولا يمكن أن ينسى مع إصدار جديد (درس v1.0.9: بقي
     * الثابت "1.0.8" يدوياً فأظهرت النسخة 1.0.9 بطاقة تحديث كاذبة دائمة).
     * اختبار UpdateCheckerTest يثبت أن القيمة تساوي BuildConfig.VERSION_NAME.
     */
    val CURRENT_VERSION: String get() = BuildConfig.VERSION_NAME

    /** اسم المستودع كما يظهر في حقل repo ضمن واجهة أحدث الإصدارات. */
    const val REPO_SLUG = "-Vibe-coding"

    private const val LATEST_URL = "https://apps-showcase.pages.dev/api/latest"
    private const val FETCH_TIMEOUT_MS = 30000
    private const val PREFS_NAME = "app_update_check"
    private const val KEY_LAST_CHECK_DATE = "last_check_date"
    private const val KEY_DISMISSED_DATE = "dismissed_date"
    private const val KEY_DISMISSED_VERSION = "dismissed_version"
    private const val KEY_CACHED_VERSION = "cached_version"
    private const val KEY_CACHED_TAG = "cached_tag"
    private const val KEY_CACHED_APK_URL = "cached_apk_url"
    private const val KEY_CACHED_BODY = "cached_body"

    data class UpdateInfo(
        val version: String,
        val tag: String,
        val apkUrl: String,
        val body: String
    )

    /**
     * نتيجة فحص التحديث (v1.0.12، البند 243): ثلاث حالات مميزة لا
     * حالتان — كان fetchLatestUpdate يعيد null عند الفشل وعند «محدَّث»
     * معاً، فترجمت الواجهة كل null إلى «إصدارك هو الأحدث» حتى بلا
     * إنترنت. الآن: فشل الشبكة/الرد غير الصالح = Failed، ورد صالح بلا
     * إصدار أحدث = UpToDate، وإصدار أحدث = Available.
     */
    sealed interface FetchResult {
        data object UpToDate : FetchResult
        data class Available(val update: UpdateInfo) : FetchResult
        data object Failed : FetchResult
    }

    /** تحويل "v1.0.10" إلى [1, 0, 10]؛ تُتجاهل 'v' في البداية والأجزاء غير الرقمية. */
    fun normalizeVersion(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .split(".")
            .mapNotNull { it.toIntOrNull() }

    /**
     * مقارنة رقمية جزءاً بجزء: true إذا كان [latest] أحدث من [current].
     * مثال: 1.0.10 أكبر من 1.0.9، ولا مقارنة نصية أبداً.
     */
    fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = normalizeVersion(latest)
        val currentParts = normalizeVersion(current)
        val length = maxOf(latestParts.size, currentParts.size)
        for (index in 0 until length) {
            val latestPart = latestParts.getOrElse(index) { 0 }
            val currentPart = currentParts.getOrElse(index) { 0 }
            if (latestPart != currentPart) return latestPart > currentPart
        }
        return false
    }

    /** السطر الأول غير الفارغ من ملاحظات الإصدار. */
    fun firstNewsLine(body: String): String =
        body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** هل طُلب تجاهل هذا الإصدار اليوم؟ */
    fun isDismissedToday(context: Context, version: String): Boolean {
        val prefs = prefs(context)
        return prefs.getString(KEY_DISMISSED_VERSION, null) == version &&
            prefs.getString(KEY_DISMISSED_DATE, null) == today()
    }

    /** تجاهل هذا الإصدار حتى اليوم التالي فقط. */
    fun dismissUpdateForToday(context: Context, version: String) {
        prefs(context).edit()
            .putString(KEY_DISMISSED_VERSION, version)
            .putString(KEY_DISMISSED_DATE, today())
            .apply()
    }

    /** آخر تحديث محفوظ، إن كان أحدث من الإصدار الحالي ولم يُتجاهل اليوم. */
    fun getCachedUpdate(context: Context): UpdateInfo? {
        val prefs = prefs(context)
        val version = prefs.getString(KEY_CACHED_VERSION, null) ?: return null
        if (!isNewerVersion(version, CURRENT_VERSION)) return null
        if (isDismissedToday(context, version)) return null
        return UpdateInfo(
            version = version,
            tag = prefs.getString(KEY_CACHED_TAG, null).orEmpty(),
            apkUrl = prefs.getString(KEY_CACHED_APK_URL, null).orEmpty(),
            body = prefs.getString(KEY_CACHED_BODY, null).orEmpty()
        )
    }

    private fun saveCachedUpdate(context: Context, update: UpdateInfo) {
        prefs(context).edit()
            .putString(KEY_CACHED_VERSION, update.version)
            .putString(KEY_CACHED_TAG, update.tag)
            .putString(KEY_CACHED_APK_URL, update.apkUrl)
            .putString(KEY_CACHED_BODY, update.body)
            .apply()
    }

    /**
     * تحليل رد /api/latest إلى نتيجة مميزة (v1.0.12، البند 243):
     * - بلا مصفوفة apps، أو بلا عنصر للمستودع، أو tag/apkUrl فارغان
     *   = رد غير صالح → Failed (لا «محدَّث» على رد لم يُفهم).
     * - عنصر للمستودع بإصدار ليس أحدث = UpToDate.
     * - إصدار أحدث = Available.
     * داخلية لتُختبر على JVM مباشرة دون شبكة.
     */
    internal fun parseLatestUpdateResult(json: String): FetchResult {
        val apps = try {
            Json.parseToJsonElement(json).jsonObject["apps"]?.jsonArray
        } catch (e: Exception) {
            null
        } ?: return FetchResult.Failed
        for (element in apps) {
            val app = element as? JsonObject ?: continue
            val repo = (app["repo"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (repo != REPO_SLUG) continue
            val tag = (app["tag"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val apkUrl = (app["apkUrl"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (tag.isBlank() || apkUrl.isBlank()) return FetchResult.Failed
            val version = tag.trim().removePrefix("v").removePrefix("V")
            if (!isNewerVersion(version, CURRENT_VERSION)) return FetchResult.UpToDate
            return FetchResult.Available(
                UpdateInfo(
                    version = version,
                    tag = tag,
                    apkUrl = apkUrl,
                    body = (app["body"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                )
            )
        }
        return FetchResult.Failed
    }

    /**
     * فحص الشبكة: يجلب أحدث الإصدارات ويعيد التحديث إن وُجد إصدار أحدث.
     * صامت تماماً: أي خطأ (بلا إنترنت، مهلة، رد غير صالح) يعيد null دون رمي استثناء.
     * يُستخدم لمسار الإطلاق الصامت فقط (checkUpdateForLaunch) حيث
     * «لا تحديث يُعرض» هي النتيجة الصحيحة عند الفشل أيضاً.
     */
    suspend fun fetchLatestUpdate(context: Context): UpdateInfo? {
        return when (val result = fetchLatestUpdateResult(context)) {
            is FetchResult.Available -> result.update
            FetchResult.UpToDate, FetchResult.Failed -> null
        }
    }

    /**
     * فحص الشبكة المميِّز (v1.0.12، البند 243): كـ fetchLatestUpdate
     * لكنه يميّز الفشل عن «محدَّث» — للفحص اليدوي في الإعدادات حيث
     * يجب ألا يُقال «إصدارك هو الأحدث» عند فشل الشبكة فعلاً.
     */
    suspend fun fetchLatestUpdateResult(context: Context): FetchResult {
        return try {
            val json: String? = withContext(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    connection = URL(LATEST_URL).openConnection() as HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.connectTimeout = FETCH_TIMEOUT_MS
                    connection.readTimeout = FETCH_TIMEOUT_MS
                    connection.connect()
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        null
                    } else {
                        connection.inputStream.bufferedReader().use { it.readText() }
                    }
                } catch (e: Exception) {
                    null
                } finally {
                    connection?.disconnect()
                }
            }
            val jsonText = json ?: return FetchResult.Failed
            parseLatestUpdateResult(jsonText)
        } catch (e: Exception) {
            FetchResult.Failed
        }
    }

    /**
     * فحص الإطلاق الصامت: مرة واحدة في اليوم كحد أقصى عبر الشبكة، ولا يوقف التشغيل أبداً.
     * في باقي مرات الفتح خلال اليوم يعيد التحديث المحفوظ (إن وُجد) لتظهر البطاقة عند كل فتح.
     */
    suspend fun checkUpdateForLaunch(context: Context): UpdateInfo? {
        val prefs = prefs(context)
        if (prefs.getString(KEY_LAST_CHECK_DATE, null) == today()) {
            return getCachedUpdate(context)
        }
        // تسجيل تاريخ الفحص قبل طلب الشبكة حتى لا يتكرر الطلب خلال اليوم حتى عند الفشل.
        prefs.edit().putString(KEY_LAST_CHECK_DATE, today()).apply()
        val latest = fetchLatestUpdate(context) ?: return getCachedUpdate(context)
        saveCachedUpdate(context, latest)
        return getCachedUpdate(context)
    }

    /** فتح رابط ملف APK لبدء التحديث. */
    fun openUpdate(context: Context, update: UpdateInfo) {
        if (update.apkUrl.isBlank()) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.apkUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
