package com.example.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.CrashReport

/**
 * إرسال الإشعارات نفسها. ضغط تنبيه العطل يفتح تقرير أحدث عطل مباشرة،
 * وضغط الملخص الصباحي يفتح الرئيسية. بلا إذن إشعارات لا نرسل شيئاً ولا ننهار.
 */
object CrashAlertNotifier {

    const val EXTRA_OPEN_CRASH_ID = "OPEN_CRASH_ID"
    const val EXTRA_OPEN_DASHBOARD = "OPEN_DASHBOARD"

    private const val CHANNEL_ALERTS = "crash_new_alerts"
    private const val CHANNEL_SUMMARY = "morning_summary"
    private const val ALERT_NOTIFICATION_ID = 9101
    private const val SUMMARY_NOTIFICATION_ID = 9102

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun notifyNewCrashes(context: Context, crashes: List<CrashReport>): Boolean {
        if (crashes.isEmpty() || !canNotify(context)) return false
        ensureChannels(context)
        val top = crashes.first()
        val title = if (crashes.size == 1) {
            context.getString(R.string.alert_new_title)
        } else {
            context.getString(R.string.alert_new_many_title, crashes.size)
        }
        val detail = listOf(top.exceptionType.substringAfterLast('.'), top.message)
            .filter { it.isNotBlank() }
            .joinToString(": ")
            .take(120)
        val text = if (detail.isBlank()) {
            context.getString(R.string.alert_open_hint)
        } else {
            context.getString(R.string.alert_new_text, detail)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CRASH_ID, top.id)
        }
        val pending = PendingIntent.getActivity(
            context,
            ALERT_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ALERT_NOTIFICATION_ID, notification)
        return true
    }

    fun notifyMorningSummary(
        context: Context,
        summary: CrashAlertLogic.MorningSummary
    ): Boolean {
        if (!canNotify(context)) return false
        ensureChannels(context)
        val titleRes = when (summary.verdict) {
            CrashAlertLogic.Verdict.STABLE -> R.string.summary_title_stable
            CrashAlertLogic.Verdict.ATTENTION -> R.string.summary_title_attention
            CrashAlertLogic.Verdict.URGENT -> R.string.summary_title_urgent
        }
        val text = context.getString(
            R.string.summary_text,
            summary.newLastDay,
            summary.fixedOfNew,
            summary.openImportant
        )
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DASHBOARD, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            SUMMARY_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(titleRes))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(SUMMARY_NOTIFICATION_ID, notification)
        return true
    }

    private fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS,
                context.getString(R.string.alerts_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.alerts_channel_desc)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SUMMARY,
                context.getString(R.string.summary_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.summary_channel_desc)
            }
        )
    }
}
