package com.example.alerts

import android.content.Context
import android.content.SharedPreferences

/**
 * حفظ صغير على الهاتف لحالة التنبيهات: مفتاح التشغيل، وخط الأساس،
 * وما نبّهنا عنه، وآخر يوم أرسلنا فيه الملخص الصباحي.
 */
class CrashAlertStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    fun loadState(): CrashAlertLogic.State = CrashAlertLogic.State(
        initialized = prefs.getBoolean(KEY_INITIALIZED, false),
        baselineTimestamp = prefs.getLong(KEY_BASELINE, 0L),
        alertedIds = prefs.getStringSet(KEY_ALERTED_IDS, emptySet())?.toSet() ?: emptySet(),
        lastAlertAt = prefs.getLong(KEY_LAST_ALERT_AT, 0L)
    )

    fun saveState(state: CrashAlertLogic.State) {
        prefs.edit()
            .putBoolean(KEY_INITIALIZED, state.initialized)
            .putLong(KEY_BASELINE, state.baselineTimestamp)
            .putStringSet(KEY_ALERTED_IDS, state.alertedIds)
            .putLong(KEY_LAST_ALERT_AT, state.lastAlertAt)
            .apply()
    }

    var lastSummaryDay: String
        get() = prefs.getString(KEY_LAST_SUMMARY_DAY, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LAST_SUMMARY_DAY, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "crash_alerts"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_INITIALIZED = "initialized"
        private const val KEY_BASELINE = "baseline_timestamp"
        private const val KEY_ALERTED_IDS = "alerted_ids"
        private const val KEY_LAST_ALERT_AT = "last_alert_at"
        private const val KEY_LAST_SUMMARY_DAY = "last_summary_day"
    }
}
