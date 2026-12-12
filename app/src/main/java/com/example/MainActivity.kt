package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.presentation.navigation.AppNavigation
import com.example.ui.theme.CrashIntelligenceTheme
import com.example.util.bugreport.BugReportInbox

class MainActivity : ComponentActivity() {
  private val passwordRecoveryLink = MutableStateFlow<String?>(null)
  // وجهة ضغط تنبيه: تقرير عطل بعينه، أو الرئيسية للملخص الصباحي.
  private val alertCrashId = MutableStateFlow<String?>(null)
  private val alertOpenDashboard = MutableStateFlow(false)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    com.example.util.configureAppCheck(this, intent)
    enableEdgeToEdge()
    passwordRecoveryLink.value = intent?.dataString
    handleAlertIntent(intent)
    handleSharedBugReport(intent)

    setContent {
      CrashIntelligenceTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          AppNavigation(
            alertCrashId = alertCrashId,
            alertOpenDashboard = alertOpenDashboard,
            onAlertTargetConsumed = {
              alertCrashId.value = null
              alertOpenDashboard.value = false
            },
            passwordRecoveryLink = passwordRecoveryLink,
            onPasswordRecoveryLinkConsumed = {
              passwordRecoveryLink.value = null
              setIntent(Intent(intent).apply { data = null })
            }
          )
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    com.example.util.configureAppCheck(this, intent)
    passwordRecoveryLink.value = intent.dataString
    handleAlertIntent(intent)
    handleSharedBugReport(intent)
  }

  private fun handleAlertIntent(intent: Intent?) {
    val crashId = intent?.getStringExtra(com.example.alerts.CrashAlertNotifier.EXTRA_OPEN_CRASH_ID)
    if (!crashId.isNullOrBlank()) alertCrashId.value = crashId
    if (intent?.getBooleanExtra(com.example.alerts.CrashAlertNotifier.EXTRA_OPEN_DASHBOARD, false) == true) {
      alertOpenDashboard.value = true
    }
  }

  /**
   * تقرير أخطاء مشارَك إلى التطبيق (من شاشة المشاركة بعد أخذه في تشخيص
   * تطبيقاتي): نص مباشر أو ملف zip — يُسلَّم إلى صندوق التشخيص.
   */
  private fun handleSharedBugReport(intent: Intent?) {
    if (intent?.action != Intent.ACTION_SEND) return
    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
    if (!sharedText.isNullOrBlank()) {
      BugReportInbox.postText(sharedText)
      return
    }
    val sharedUri: Uri? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
      intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
      @Suppress("DEPRECATION")
      intent.getParcelableExtra(Intent.EXTRA_STREAM)
    }
    if (sharedUri != null) BugReportInbox.postZip(sharedUri)
  }
}
