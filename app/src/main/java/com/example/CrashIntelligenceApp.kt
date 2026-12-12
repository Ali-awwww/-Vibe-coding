package com.example

import android.app.Application
import com.example.alerts.CrashAlertChecker
import com.example.alerts.CrashAlertScheduler
import com.example.di.DependencyProvider
import com.example.util.configureCrashlytics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class CrashIntelligenceApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var crashWatchJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        configureCrashlytics(this)
        // فحص خلفي خفيف كل ساعة وملخص صباحي في الثامنة.
        runCatching { CrashAlertScheduler.schedule(this) }
        watchCrashesWhileRunning()
    }

    /**
     * تنبيه فوري أثناء عمل التطبيق: ما إن يصل عطل مهم جديد عبر المزامنة
     * حتى يمر على منطق التنبيه نفسه (تجميع وفترة هدوء وبلا تكرار).
     * يبدأ عند تسجيل الدخول ويتوقف عند الخروج.
     */
    private fun watchCrashesWhileRunning() {
        val auth = DependencyProvider.provideFirebaseAuth(this) ?: return
        auth.addAuthStateListener { firebaseAuth ->
            crashWatchJob?.cancel()
            crashWatchJob = null
            if (firebaseAuth.currentUser != null) {
                crashWatchJob = appScope.launch {
                    DependencyProvider.provideCrashRepository(this@CrashIntelligenceApp)
                        .getAllCrashes()
                        .catch { /* المزامنة تعود وحدها؛ لا تنبيه على بيانات ناقصة */ }
                        .collect { crashes ->
                            CrashAlertChecker.checkWithCrashes(this@CrashIntelligenceApp, crashes)
                        }
                }
            }
        }
    }

    companion object {
        lateinit var instance: CrashIntelligenceApp
            private set
    }
}
