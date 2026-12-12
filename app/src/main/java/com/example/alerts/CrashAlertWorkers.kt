package com.example.alerts

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.di.DependencyProvider
import com.example.domain.model.CrashReport
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * فحص الأعطال وتنبيه صاحبها، من مكانين بنفس المنطق والحالة:
 * - أثناء عمل التطبيق: مراقب فوري يرى العطل لحظة وصوله.
 * - في الخلفية: فحص خفيف كل ساعة عند وجود اتصال، وملخص صباحي في الثامنة.
 * التجميع وفترة الهدوء في [CrashAlertLogic] يمنعان التكرار والإزعاج.
 */
object CrashAlertChecker {

    private val lock = Any()

    /** يُستدعى عند وصول قائمة أعطال جديدة أثناء عمل التطبيق. */
    fun checkWithCrashes(context: Context, crashes: List<CrashReport>) {
        val appContext = context.applicationContext
        val store = CrashAlertStore(appContext)
        if (!store.enabled) return
        synchronized(lock) {
            val decision = CrashAlertLogic.decide(crashes, store.loadState(), System.currentTimeMillis())
            when (decision) {
                is CrashAlertLogic.Decision.Baseline -> store.saveState(decision.newState)
                is CrashAlertLogic.Decision.None -> store.saveState(decision.newState)
                is CrashAlertLogic.Decision.Deferred -> Unit // ينتظر، لا يُنسى
                is CrashAlertLogic.Decision.Alert -> {
                    // إن لم يصل الإشعار لعدم الإذن لا نعلّمه مُرسلاً؛
                    // يظهر عند منح الإذن ما لم يُصلح العطل قبلها.
                    if (CrashAlertNotifier.notifyNewCrashes(appContext, decision.crashes)) {
                        store.saveState(decision.newState)
                    }
                }
            }
        }
    }

    suspend fun checkFromBackground(context: Context) {
        val appContext = context.applicationContext
        if (!CrashAlertStore(appContext).enabled) return
        val crashes = fetchCrashes(appContext) ?: return
        checkWithCrashes(appContext, crashes)
    }

    suspend fun sendMorningSummary(context: Context) {
        val appContext = context.applicationContext
        val store = CrashAlertStore(appContext)
        if (!store.enabled) return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (store.lastSummaryDay == today) return
        val crashes = fetchCrashes(appContext) ?: return
        val summary = CrashAlertLogic.morningSummary(crashes, System.currentTimeMillis())
            ?: return // لا بيانات حقيقية، لا ملخص مختلق
        if (CrashAlertNotifier.notifyMorningSummary(appContext, summary)) {
            store.lastSummaryDay = today
        }
    }

    /**
     * أحدث الأعطال من السحابة إن سجّل المستخدم دخوله، وإلا آخر نسخة
     * محفوظة على الهاتف. null تعني تعذّر الجلب فلا قرار على بيانات ناقصة
     * إلا النسخة المحلية عند فشل الشبكة.
     */
    private suspend fun fetchCrashes(context: Context): List<CrashReport>? {
        val firestore = DependencyProvider.provideFirestore(context)
        val uid = DependencyProvider.provideFirebaseAuth(context)?.currentUser?.uid
        if (firestore != null && uid != null) {
            try {
                val projects = firestore.collection("users").document(uid)
                    .collection("projects").limit(50).get().await()
                val crashes = mutableListOf<CrashReport>()
                for (project in projects.documents) {
                    val snapshot = project.reference.collection("crashes")
                        .orderBy("timestamp", Query.Direction.DESCENDING)
                        .limit(30)
                        .get().await()
                    crashes += snapshot.toObjects(CrashReport::class.java)
                }
                return crashes
            } catch (_: Exception) {
                // اتصال بطيء أو منقطع: نكمل بآخر نسخة محفوظة على الهاتف.
            }
        }
        return try {
            DependencyProvider.provideDatabase(context).crashDao().getAllCrashes().first()
        } catch (_: Exception) {
            null
        }
    }
}

class CrashAlertWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            if (inputData.getString(KEY_MODE) == MODE_SUMMARY) {
                CrashAlertChecker.sendMorningSummary(applicationContext)
            } else {
                CrashAlertChecker.checkFromBackground(applicationContext)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_MODE = "mode"
        const val MODE_CHECK = "check"
        const val MODE_SUMMARY = "summary"
    }
}

object CrashAlertScheduler {

    private const val CHECK_WORK = "crash_alert_check"
    private const val SUMMARY_WORK = "morning_summary"

    fun schedule(context: Context, reanchorMorning: Boolean = false) {
        // لا ينهار التطبيق أبداً بسبب جدولة التنبيهات.
        runCatching { scheduleInternal(context, reanchorMorning) }
    }

    private fun scheduleInternal(context: Context, reanchorMorning: Boolean) {
        val appContext = context.applicationContext
        val workManager = WorkManager.getInstance(appContext)

        val checkRequest = PeriodicWorkRequestBuilder<CrashAlertWorker>(1, TimeUnit.HOURS)
            .setInputData(workDataOf(CrashAlertWorker.KEY_MODE to CrashAlertWorker.MODE_CHECK))
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        workManager.enqueueUniquePeriodicWork(
            CHECK_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            checkRequest
        )

        val summaryRequest = PeriodicWorkRequestBuilder<CrashAlertWorker>(24, TimeUnit.HOURS)
            .setInputData(workDataOf(CrashAlertWorker.KEY_MODE to CrashAlertWorker.MODE_SUMMARY))
            .setInitialDelay(
                CrashAlertLogic.delayUntilMorning(System.currentTimeMillis()),
                TimeUnit.MILLISECONDS
            )
            .build()
        workManager.enqueueUniquePeriodicWork(
            SUMMARY_WORK,
            if (reanchorMorning) {
                ExistingPeriodicWorkPolicy.UPDATE
            } else {
                ExistingPeriodicWorkPolicy.KEEP
            },
            summaryRequest
        )
    }

    fun cancel(context: Context) {
        runCatching {
            val workManager = WorkManager.getInstance(context.applicationContext)
            workManager.cancelUniqueWork(CHECK_WORK)
            workManager.cancelUniqueWork(SUMMARY_WORK)
        }
    }
}
