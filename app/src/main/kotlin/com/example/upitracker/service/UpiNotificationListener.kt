package com.example.upitracker.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.upitracker.UpiTrackerApplication
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.data.repository.IngestionStatus
import com.example.upitracker.data.settings.SettingsRepository
import com.example.upitracker.data.sms.NotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Passive [NotificationListenerService] that captures real-time payment notifications
 * from allowlisted UPI apps (GPay, PhonePe, Paytm, BHIM), including low-value UPI Lite
 * payments under ₹200 where banks do not send SMS alerts.
 *
 * Privacy rule: Never log notification titles, text, merchants, or amounts.
 */
class UpiNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val packageName = sbn.packageName ?: return
        if (!NotificationParser.isSupportedPackage(packageName)) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val appContext = applicationContext
        if (!SettingsRepository(appContext).upiNotificationCaptureEnabled) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val timestamp = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        val parsed = NotificationParser.parse(
            packageName = packageName,
            title = title,
            text = text,
            bigText = bigText,
            timestamp = timestamp
        ) ?: return

        val notifHash = NotificationParser.computeNotificationHash(
            packageName = packageName,
            timestamp = timestamp,
            title = title,
            text = text
        )

        val app = appContext as? UpiTrackerApplication ?: return
        val repository = app.container.transactionRepository
        val alertChecker = app.container.budgetAlertChecker

        serviceScope.launch {
            try {
                val result = repository.ingestNotificationTransaction(
                    parsed = parsed,
                    timestamp = timestamp,
                    notifHash = notifHash
                )
                if (result.status == IngestionStatus.INSERTED && result.type == TransactionType.DEBIT) {
                    alertChecker.check()
                }
            } catch (_: Exception) {
                // Keep listener resilient; never crash on ingestion errors
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
