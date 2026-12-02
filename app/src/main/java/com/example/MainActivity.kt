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

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    com.example.util.configureAppCheck(this, intent)
    enableEdgeToEdge()
    passwordRecoveryLink.value = intent?.dataString
    handleSharedBugReport(intent)

    setContent {
      CrashIntelligenceTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          AppNavigation(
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
    handleSharedBugReport(intent)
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
