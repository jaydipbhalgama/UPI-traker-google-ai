package com.example.upitracker

import android.app.Application
import android.content.ComponentName
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import com.example.upitracker.data.settings.SettingsRepository
import com.example.upitracker.di.AppContainer
import com.example.upitracker.di.DefaultAppContainer
import com.example.upitracker.service.BudgetAlertChecker
import com.example.upitracker.service.DailySummaryReceiver
import com.example.upitracker.service.DailySummaryScheduler
import com.example.upitracker.service.UpiNotificationListener

class UpiTrackerApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        BudgetAlertChecker.createNotificationChannel(this)
        DailySummaryReceiver.createNotificationChannel(this)
        container = DefaultAppContainer(this)
        if (SettingsRepository(this).dailySummaryEnabled) {
            DailySummaryScheduler.scheduleNext(this)
        }
        rebindNotificationListenerIfEnabled()
    }

    private fun rebindNotificationListenerIfEnabled() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        try {
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(this)
            if (packageName in enabledPackages) {
                NotificationListenerService.requestRebind(
                    ComponentName(this, UpiNotificationListener::class.java)
                )
            }
        } catch (_: Exception) {
            // Ignore OS rebind restrictions if service is not yet active
        }
    }
}
