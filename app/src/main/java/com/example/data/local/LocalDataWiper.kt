package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.util.SecurityUtils
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * مسح كل بيانات المستخدم المحلية على الجهاز عند حذف الحساب:
 * جداول Room (وفيها المفاتيح المشفرة)، مفتاح التشفير في مخزن مفاتيح
 * أندرويد، كل التفضيلات، وملفات الذاكرة المؤقتة (تقارير مصدّرة).
 *
 * الترتيب مقصود: الجداول أولاً حتى تختفي القيم المشفرة، ثم مفتاح
 * التشفير نفسه فيصبح أي أثر مشفر متبقٍّ عديم الفائدة، ثم التفضيلات
 * والذاكرة المؤقتة. كل خطوة مستقلة: فشل خطوة لا يوقف الباقي.
 * لا نلمس ملفات Firebase الداخلية وهي تعمل حتى لا نكسر التطبيق
 * بعد تسجيل الخروج؛ جلسة Firebase تُنهى بتسجيل الخروج نفسه.
 */
object LocalDataWiper {

    private const val TAG = "LocalDataWiper"

    // أسماء تفضيلات معروفة، احتياطاً إن تعذّر سرد مجلد shared_prefs.
    private val KNOWN_PREFERENCES = listOf(
        "setup_guide_progress_v1",
        "app_update_check"
    )

    /** يعيد true إن نجحت كل الخطوات. يُستدعى بعد حذف الحساب من السحابة. */
    suspend fun wipe(context: Context, database: AppDatabase? = null): Boolean =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            var allSucceeded = true

            // 1) جداول Room كلها: المشاريع والأعطال والمفاتيح المشفرة وغيرها.
            //    التدفقات المراقِبة ستصدر قوائم فارغة، فلا ينكسر شيء بعد الخروج.
            if (database != null) {
                allSucceeded = step("room tables") { database.clearAllTables() } && allSucceeded
            }

            // 2) مفتاح التشفير في مخزن مفاتيح أندرويد.
            allSucceeded = step("encryption key") {
                check(SecurityUtils.deleteEncryptionKey()) { "keystore alias not deleted" }
            } && allSucceeded

            // 3) كل التفضيلات: نمسح القيم من الذاكرة أولاً (حتى لا يعيدها
            //    أي حامل قديم لنسخة SharedPreferences) ثم نحذف الملف.
            for (name in preferenceNames(appContext)) {
                allSucceeded = step("preferences $name") {
                    appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
                        .edit().clear().commit()
                    appContext.deleteSharedPreferences(name)
                } && allSucceeded
            }

            // 4) الذاكرة المؤقتة: تقارير مصدّرة وملفات جودة وغيرها.
            allSucceeded = step("cache") {
                appContext.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                appContext.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
            } && allSucceeded

            allSucceeded
        }

    private fun preferenceNames(context: Context): Set<String> {
        val names = KNOWN_PREFERENCES.toMutableSet()
        runCatching {
            val dir = File(context.applicationInfo.dataDir, "shared_prefs")
            dir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".xml")) {
                    names += file.name.removeSuffix(".xml")
                }
            }
        }
        return names
    }

    private inline fun step(label: String, block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (error: Exception) {
            Log.w(TAG, "Local data wipe step failed: $label", error)
            false
        }
}
