package com.example.upitracker.data.settings

import android.content.Context
import android.content.SharedPreferences
import com.example.upitracker.data.backup.BackupSettings
import com.example.upitracker.data.backup.RestoreMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface BackupPreferencesStore {
    fun snapshotSettings(): BackupSettings
    fun applyRestoredSettings(settings: BackupSettings, mode: RestoreMode)
}

class SettingsRepository(context: Context) : BackupPreferencesStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _dismissedRecurringMerchants = MutableStateFlow(getDismissedRecurringMerchants())
    val dismissedRecurringMerchantsFlow: StateFlow<Set<String>> =
        _dismissedRecurringMerchants.asStateFlow()

    // Retain strong reference because SharedPreferences stores listeners weakly.
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_DISMISSED_RECURRING_MERCHANTS || key == null) {
            _dismissedRecurringMerchants.value = getDismissedRecurringMerchants()
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    var dailySummaryEnabled: Boolean
        get() = prefs.getBoolean(KEY_DAILY_SUMMARY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_DAILY_SUMMARY_ENABLED, value).apply()

    var lastDailySummaryDate: String?
        get() = prefs.getString(KEY_LAST_DAILY_SUMMARY_DATE, null)
        set(value) = prefs.edit().putString(KEY_LAST_DAILY_SUMMARY_DATE, value).apply()

    var hasPromptedNotificationPermission: Boolean
        get() = prefs.getBoolean(KEY_PROMPTED_NOTIFICATION_PERMISSION, false)
        set(value) = prefs.edit().putBoolean(KEY_PROMPTED_NOTIFICATION_PERMISSION, value).apply()

    var hasRequestedSmsPermission: Boolean
        get() = prefs.getBoolean(KEY_REQUESTED_SMS_PERMISSION, false)
        set(value) = prefs.edit().putBoolean(KEY_REQUESTED_SMS_PERMISSION, value).apply()

    var permissionsPromptDismissed: Boolean
        get() = prefs.getBoolean(KEY_PERMISSIONS_PROMPT_DISMISSED, false)
        set(value) = prefs.edit().putBoolean(KEY_PERMISSIONS_PROMPT_DISMISSED, value).apply()

    var upiNotificationCaptureEnabled: Boolean
        get() = prefs.getBoolean(KEY_UPI_NOTIFICATION_CAPTURE_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_UPI_NOTIFICATION_CAPTURE_ENABLED, value).apply()

    fun getDismissedRecurringMerchants(): Set<String> =
        HashSet(prefs.getStringSet(KEY_DISMISSED_RECURRING_MERCHANTS, emptySet()) ?: emptySet())

    fun dismissRecurringMerchant(merchantKey: String) {
        val clean = merchantKey.trim().lowercase()
        if (clean.isEmpty()) return
        val updated = HashSet(getDismissedRecurringMerchants())
        updated.add(clean)
        prefs.edit().putStringSet(KEY_DISMISSED_RECURRING_MERCHANTS, updated).apply()
        _dismissedRecurringMerchants.value = updated.toSet()
    }

    fun restoreAllRecurringMerchants() {
        prefs.edit().putStringSet(KEY_DISMISSED_RECURRING_MERCHANTS, HashSet<String>()).apply()
        _dismissedRecurringMerchants.value = emptySet()
    }

    override fun snapshotSettings(): BackupSettings = BackupSettings(
        dailySummaryEnabled = dailySummaryEnabled,
        upiNotificationCaptureEnabled = upiNotificationCaptureEnabled,
        dismissedRecurringMerchants = getDismissedRecurringMerchants()
    )

    override fun applyRestoredSettings(settings: BackupSettings, mode: RestoreMode) {
        val cleanIncoming = settings.dismissedRecurringMerchants
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        when (mode) {
            RestoreMode.MERGE -> {
                val merged = HashSet(getDismissedRecurringMerchants()).apply {
                    addAll(cleanIncoming)
                }
                prefs.edit()
                    .putStringSet(KEY_DISMISSED_RECURRING_MERCHANTS, merged)
                    .commit()
                _dismissedRecurringMerchants.value = merged.toSet()
            }
            RestoreMode.REPLACE -> {
                val replacedSet = HashSet(cleanIncoming)
                prefs.edit()
                    .putBoolean(KEY_DAILY_SUMMARY_ENABLED, settings.dailySummaryEnabled)
                    .putBoolean(KEY_UPI_NOTIFICATION_CAPTURE_ENABLED, settings.upiNotificationCaptureEnabled)
                    .putStringSet(KEY_DISMISSED_RECURRING_MERCHANTS, replacedSet)
                    .commit()
                _dismissedRecurringMerchants.value = replacedSet.toSet()
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "upi_tracker_settings"
        private const val KEY_DAILY_SUMMARY_ENABLED = "daily_summary_enabled"
        private const val KEY_LAST_DAILY_SUMMARY_DATE = "last_daily_summary_date"
        private const val KEY_PROMPTED_NOTIFICATION_PERMISSION = "prompted_notification_permission"
        private const val KEY_REQUESTED_SMS_PERMISSION = "requested_sms_permission"
        private const val KEY_PERMISSIONS_PROMPT_DISMISSED = "permissions_prompt_dismissed"
        private const val KEY_UPI_NOTIFICATION_CAPTURE_ENABLED = "upi_notification_capture_enabled"
        private const val KEY_DISMISSED_RECURRING_MERCHANTS = "dismissed_recurring_merchants"
    }
}
