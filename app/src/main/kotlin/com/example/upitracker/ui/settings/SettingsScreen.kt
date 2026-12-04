package com.example.upitracker.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.upitracker.BuildConfig
import com.example.upitracker.R
import com.example.upitracker.UpiTrackerApplication
import com.example.upitracker.data.backup.BackupFormat
import com.example.upitracker.data.backup.BackupInspectResult
import com.example.upitracker.data.backup.BackupRestoreRepository
import com.example.upitracker.data.backup.InvalidBackupFormatException
import com.example.upitracker.data.backup.RestoreSummary
import com.example.upitracker.data.backup.UnsupportedBackupVersionException
import com.example.upitracker.data.backup.WrongPassphraseException
import com.example.upitracker.data.settings.SettingsRepository
import com.example.upitracker.domain.permissions.PermissionStatusSnapshot
import com.example.upitracker.service.DailySummaryReceiver
import com.example.upitracker.service.DailySummaryScheduler
import com.example.upitracker.ui.components.AppCard
import com.example.upitracker.ui.components.StatusPill
import com.example.upitracker.ui.components.creditAmountColor
import com.example.upitracker.ui.permissions.SettingsPermissionsSummaryCard
import com.example.upitracker.ui.permissions.readLivePermissionStatus
import com.example.upitracker.ui.theme.Dimens
import com.example.upitracker.util.BackupFileStorage
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface BackupDialogState {
    data object ExportOptions : BackupDialogState
    data class DecryptPrompt(
        val encrypted: BackupInspectResult.Encrypted,
        val isDecrypting: Boolean = false,
        val errorMessage: String? = null
    ) : BackupDialogState
    data class ConfirmRestore(
        val inspected: BackupInspectResult.Plain,
        val isRestoring: Boolean = false
    ) : BackupDialogState
    data class RestoreCompleted(val summary: RestoreSummary) : BackupDialogState
    data class Error(val title: String, val message: String) : BackupDialogState
}

@Composable
fun SettingsScreen(
    onShowMessage: (String) -> Unit = {},
    onOpenMerchantAliases: () -> Unit = {},
    settingsRepositoryOverride: SettingsRepository? = null,
    backupRestoreRepository: BackupRestoreRepository? = null,
    permissionStatus: PermissionStatusSnapshot? = null,
    onOpenPermissionsSetup: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val settingsRepository = remember(context, settingsRepositoryOverride) {
        settingsRepositoryOverride ?: SettingsRepository(context)
    }
    val effectiveBackupRepository = remember(context, backupRestoreRepository) {
        backupRestoreRepository
            ?: (context.applicationContext as? UpiTrackerApplication)?.container?.backupRestoreRepository
    }

    var dailySummaryEnabled by remember {
        mutableStateOf(settingsRepository.dailySummaryEnabled)
    }
    var upiNotificationCaptureEnabled by remember {
        mutableStateOf(settingsRepository.upiNotificationCaptureEnabled)
    }

    var isBackupBusy by remember { mutableStateOf(false) }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var backupDialogState by remember { mutableStateOf<BackupDialogState?>(null) }

    val createBackupDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = null
        val repo = effectiveBackupRepository
        if (uri == null || repo == null) return@rememberLauncherForActivityResult

        coroutineScope.launch {
            isBackupBusy = true
            try {
                val exportResult = repo.createBackup(passphrase)
                val writeResult = BackupFileStorage.writeBytesToUri(context, uri, exportResult.bytes)
                writeResult.onSuccess {
                    val txCount = exportResult.summary.transactionCount
                    val label = if (exportResult.summary.encrypted) {
                        "Saved encrypted backup ($txCount transaction${if (txCount == 1) "" else "s"})"
                    } else {
                        "Saved backup ($txCount transaction${if (txCount == 1) "" else "s"})"
                    }
                    onShowMessage(label)
                }.onFailure { err ->
                    backupDialogState = BackupDialogState.Error(
                        title = "Backup failed",
                        message = err.message ?: "Could not save backup file to the selected location."
                    )
                }
            } catch (e: Exception) {
                backupDialogState = BackupDialogState.Error(
                    title = "Backup failed",
                    message = e.message ?: "Could not create backup snapshot."
                )
            } finally {
                isBackupBusy = false
            }
        }
    }

    val openBackupDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val repo = effectiveBackupRepository
        if (uri == null || repo == null) return@rememberLauncherForActivityResult

        coroutineScope.launch {
            isBackupBusy = true
            try {
                val readResult = BackupFileStorage.readBytesFromUri(context, uri)
                readResult.onSuccess { bytes ->
                    when (val inspected = repo.inspectBackup(bytes)) {
                        is BackupInspectResult.Encrypted -> {
                            backupDialogState = BackupDialogState.DecryptPrompt(encrypted = inspected)
                        }
                        is BackupInspectResult.Plain -> {
                            backupDialogState = BackupDialogState.ConfirmRestore(inspected = inspected)
                        }
                    }
                }.onFailure { err ->
                    backupDialogState = BackupDialogState.Error(
                        title = "Cannot open backup",
                        message = err.message ?: "Could not read the selected file."
                    )
                }
            } catch (e: UnsupportedBackupVersionException) {
                backupDialogState = BackupDialogState.Error(
                    title = "Unsupported backup",
                    message = e.message ?: "This backup was created by a newer version of the app."
                )
            } catch (e: InvalidBackupFormatException) {
                backupDialogState = BackupDialogState.Error(
                    title = "Invalid backup file",
                    message = e.message ?: "The selected file is not a valid UPI Tracker backup."
                )
            } catch (e: Exception) {
                backupDialogState = BackupDialogState.Error(
                    title = "Cannot open backup",
                    message = e.message ?: "Failed to inspect the selected backup file."
                )
            } finally {
                isBackupBusy = false
            }
        }
    }

    var notificationsEnabled by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    var hasNotificationPermission by remember {
        mutableStateOf(DailySummaryReceiver.hasNotificationPermission(context))
    }
    var notificationAccessGranted by remember {
        mutableStateOf(isNotificationListenerEnabled(context))
    }
    var smsPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_SMS
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECEIVE_SMS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || DailySummaryReceiver.hasNotificationPermission(context)
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (granted) {
            DailySummaryReceiver.createNotificationChannel(context)
            if (dailySummaryEnabled) {
                DailySummaryScheduler.scheduleNext(context)
            }
            onShowMessage("Notifications enabled")
        } else {
            onShowMessage("Allow notification permission in system settings to receive daily summaries")
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
                hasNotificationPermission = DailySummaryReceiver.hasNotificationPermission(context)
                notificationAccessGranted = isNotificationListenerEnabled(context)
                smsPermissionGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_SMS
                ) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECEIVE_SMS
                    ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val areNotificationsReady = notificationsEnabled && hasNotificationPermission
    val livePermissionsStatus = permissionStatus ?: readLivePermissionStatus(
        context = context,
        activity = null,
        settingsRepository = settingsRepository
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = Dimens.screenPadding,
                end = Dimens.screenPadding,
                top = Dimens.screenPadding,
                bottom = Dimens.dp24
            ),
        verticalArrangement = Arrangement.spacedBy(Dimens.dp16)
    ) {
        if (onOpenPermissionsSetup != null) {
            SettingsPermissionsSummaryCard(
                status = livePermissionsStatus,
                onManageClick = onOpenPermissionsSetup
            )
        }

        SettingsSectionLabel(text = "Notifications & Daily Summary")

        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                SettingsStatusRow(
                    icon = Icons.Default.Notifications,
                    title = "Notifications",
                    subtitle = if (areNotificationsReady) "Allowed on this device" else "Off — tap to allow",
                    badgeText = if (areNotificationsReady) "On" else "Off",
                    isPositive = areNotificationsReady,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openAppNotificationSettings(context)
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SettingsToggleRow(
                    icon = Icons.Default.DateRange,
                    title = "Daily 8 PM Summary",
                    subtitle = when {
                        !dailySummaryEnabled -> "Off"
                        !areNotificationsReady -> "Notification permission needed for 8:00 PM alerts"
                        else -> "Receive a spending summary every day at 8:00 PM"
                    },
                    checked = dailySummaryEnabled,
                    onCheckedChange = { isChecked ->
                        dailySummaryEnabled = isChecked
                        settingsRepository.dailySummaryEnabled = isChecked
                        if (isChecked) {
                            DailySummaryReceiver.createNotificationChannel(context)
                            DailySummaryScheduler.scheduleNext(context)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            DailySummaryScheduler.cancel(context)
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SettingsRow(
                    icon = Icons.AutoMirrored.Filled.Send,
                    title = "Send test daily notification",
                    subtitle = "Preview today's 8:00 PM spending summary now",
                    modifier = Modifier.testTag("test_daily_notification_row"),
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            coroutineScope.launch {
                                val sent = DailySummaryReceiver.postSummaryNow(context, deduplicateToday = false)
                                if (sent) {
                                    onShowMessage("Daily summary notification sent")
                                } else {
                                    onShowMessage("Enable app notifications to preview the daily summary")
                                }
                            }
                        }
                    }
                )
            }
        }

        SettingsSectionLabel(text = stringResource(R.string.settings_section_upi_notification_capture))

        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                val isCaptureActive = notificationAccessGranted && upiNotificationCaptureEnabled
                val captureStatusSubtitle = when {
                    !notificationAccessGranted -> stringResource(R.string.settings_upi_capture_status_disabled_subtitle)
                    !upiNotificationCaptureEnabled -> stringResource(R.string.settings_upi_capture_status_paused_subtitle)
                    else -> stringResource(R.string.settings_upi_capture_status_active_subtitle)
                }
                val captureBadgeText = when {
                    !notificationAccessGranted -> stringResource(R.string.settings_upi_capture_badge_disabled)
                    !upiNotificationCaptureEnabled -> stringResource(R.string.settings_upi_capture_badge_paused)
                    else -> stringResource(R.string.settings_upi_capture_badge_active)
                }
                SettingsStatusRow(
                    icon = Icons.Default.Notifications,
                    title = stringResource(R.string.settings_upi_capture_status_title),
                    subtitle = captureStatusSubtitle,
                    badgeText = captureBadgeText,
                    isPositive = isCaptureActive,
                    modifier = Modifier.testTag("upi_notification_status_row"),
                    onClick = { openNotificationListenerSettings(context) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SettingsToggleRow(
                    icon = Icons.Default.Settings,
                    title = stringResource(R.string.settings_upi_capture_toggle_title),
                    subtitle = if (upiNotificationCaptureEnabled) {
                        stringResource(R.string.settings_upi_capture_toggle_on_subtitle)
                    } else {
                        stringResource(R.string.settings_upi_capture_toggle_off_subtitle)
                    },
                    checked = upiNotificationCaptureEnabled,
                    modifier = Modifier.testTag("upi_notification_capture_toggle_row"),
                    onCheckedChange = { isChecked ->
                        upiNotificationCaptureEnabled = isChecked
                        settingsRepository.upiNotificationCaptureEnabled = isChecked
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                SettingsRow(
                    icon = Icons.Default.Lock,
                    title = stringResource(R.string.settings_upi_notification_access_title),
                    subtitle = stringResource(R.string.settings_upi_notification_access_subtitle),
                    modifier = Modifier.testTag("notification_access_settings_row"),
                    onClick = { openNotificationListenerSettings(context) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.dp16, vertical = Dimens.dp12),
                    verticalArrangement = Arrangement.spacedBy(Dimens.dp12)
                ) {
                    Text(
                        text = stringResource(R.string.settings_upi_restricted_settings_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { openAppDetailsSettings(context) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = Dimens.minTouchTarget)
                            .testTag("open_app_info_button")
                    ) {
                        Text(text = stringResource(R.string.settings_open_app_info))
                    }
                }
            }
        }

        SettingsSectionLabel(text = "Permissions")

        AppCard(modifier = Modifier.fillMaxWidth()) {
            SettingsStatusRow(
                icon = Icons.Default.Info,
                title = "SMS permission",
                subtitle = if (smsPermissionGranted) "Automatic bank SMS parsing active" else "Tap to grant in app settings",
                badgeText = if (smsPermissionGranted) "Granted" else "Needed",
                isPositive = smsPermissionGranted,
                onClick = { openAppDetailsSettings(context) }
            )
        }

        SettingsSectionLabel(text = "Smart Normalization")

        AppCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRow(
                icon = Icons.Default.Edit,
                title = "Merchant Aliases",
                subtitle = "Merge gateway names & auto-clean future entries",
                modifier = Modifier.testTag("settings_merchant_aliases_row"),
                onClick = onOpenMerchantAliases
            )
        }

        if (effectiveBackupRepository != null) {
            SettingsSectionLabel(text = stringResource(R.string.settings_section_backup_restore))

            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    SettingsRow(
                        icon = Icons.Default.Lock,
                        title = stringResource(R.string.settings_backup_data_title),
                        subtitle = stringResource(R.string.settings_backup_data_subtitle),
                        enabled = !isBackupBusy,
                        modifier = Modifier.testTag("backup_data_row"),
                        onClick = { backupDialogState = BackupDialogState.ExportOptions }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    SettingsRow(
                        icon = Icons.Default.Refresh,
                        title = stringResource(R.string.settings_restore_data_title),
                        subtitle = stringResource(R.string.settings_restore_data_subtitle),
                        enabled = !isBackupBusy,
                        modifier = Modifier.testTag("restore_data_row"),
                        onClick = { openBackupDocumentLauncher.launch(arrayOf("*/*")) }
                    )
                    if (isBackupBusy) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Dimens.dp16, vertical = Dimens.dp12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Dimens.dp12)
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Processing backup file...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        SettingsSectionLabel(text = "Privacy & App Info")

        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(Dimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(Dimens.dp12)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Default.Lock,
                            tint = creditAmountColor()
                        )
                        Spacer(Modifier.width(Dimens.dp12))
                        Text(
                            text = "Privacy & Offline",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(Dimens.dp8))
                    StatusPill(
                        label = "100% On-Device",
                        icon = Icons.Default.CheckCircle,
                        color = creditAmountColor()
                    )
                }
                Text(
                    text = "All transaction parsing and budgets stay locally on your device. This app has zero internet access.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Version",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    when (val dialog = backupDialogState) {
        is BackupDialogState.ExportOptions -> {
            BackupExportDialog(
                onDismiss = { backupDialogState = null },
                onConfirm = { passphrase ->
                    pendingExportPassphrase = passphrase
                    backupDialogState = null
                    val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    createBackupDocumentLauncher.launch(
                        "upi-tracker-backup-$dateStamp.${BackupFormat.FILE_EXTENSION}"
                    )
                }
            )
        }
        is BackupDialogState.DecryptPrompt -> {
            BackupDecryptDialog(
                encrypted = dialog.encrypted,
                isDecrypting = dialog.isDecrypting,
                errorMessage = dialog.errorMessage,
                onDismiss = { backupDialogState = null },
                onUnlock = { passphrase ->
                    val repo = effectiveBackupRepository ?: return@BackupDecryptDialog
                    backupDialogState = dialog.copy(isDecrypting = true, errorMessage = null)
                    coroutineScope.launch {
                        try {
                            val plain = repo.decryptBackup(dialog.encrypted, passphrase)
                            backupDialogState = BackupDialogState.ConfirmRestore(inspected = plain)
                        } catch (e: WrongPassphraseException) {
                            backupDialogState = dialog.copy(
                                isDecrypting = false,
                                errorMessage = e.message ?: "Incorrect passphrase. Please try again."
                            )
                        } catch (e: UnsupportedBackupVersionException) {
                            backupDialogState = BackupDialogState.Error(
                                title = "Unsupported backup",
                                message = e.message ?: "This backup version is not supported."
                            )
                        } catch (e: InvalidBackupFormatException) {
                            backupDialogState = BackupDialogState.Error(
                                title = "Corrupted backup",
                                message = e.message ?: "The decrypted backup data is invalid."
                            )
                        } catch (e: Exception) {
                            backupDialogState = BackupDialogState.Error(
                                title = "Unlock failed",
                                message = e.message ?: "Unable to unlock this backup file."
                            )
                        }
                    }
                }
            )
        }
        is BackupDialogState.ConfirmRestore -> {
            BackupRestoreConfirmDialog(
                inspected = dialog.inspected,
                isRestoring = dialog.isRestoring,
                onDismiss = { backupDialogState = null },
                onConfirmRestore = { mode ->
                    val repo = effectiveBackupRepository ?: return@BackupRestoreConfirmDialog
                    backupDialogState = dialog.copy(isRestoring = true)
                    coroutineScope.launch {
                        try {
                            val summary = repo.restoreBackup(dialog.inspected.payload, mode)
                            dailySummaryEnabled = summary.dailySummaryEnabled
                            upiNotificationCaptureEnabled = summary.upiNotificationCaptureEnabled
                            backupDialogState = BackupDialogState.RestoreCompleted(summary)
                        } catch (e: Exception) {
                            backupDialogState = BackupDialogState.Error(
                                title = "Restore failed",
                                message = e.message ?: "Could not restore backup data."
                            )
                        }
                    }
                }
            )
        }
        is BackupDialogState.RestoreCompleted -> {
            BackupRestoreResultDialog(
                summary = dialog.summary,
                onDismiss = { backupDialogState = null }
            )
        }
        is BackupDialogState.Error -> {
            BackupErrorDialog(
                title = dialog.title,
                message = dialog.message,
                onDismiss = { backupDialogState = null }
            )
        }
        null -> Unit
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun SettingsLeadingIcon(
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsStatusRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String,
    isPositive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val badgeColor = if (isPositive) creditAmountColor() else MaterialTheme.colorScheme.error
    val badgeIcon = if (isPositive) Icons.Default.CheckCircle else Icons.Default.Warning
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.dp16, vertical = Dimens.dp12),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimens.dp12)
        ) {
            SettingsLeadingIcon(icon = icon, tint = badgeColor)
            Spacer(Modifier.width(Dimens.dp12))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        StatusPill(
            label = badgeText,
            icon = badgeIcon,
            color = badgeColor
        )
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Dimens.dp16, vertical = Dimens.dp12),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimens.dp12)
        ) {
            SettingsLeadingIcon(icon = icon)
            Spacer(Modifier.width(Dimens.dp12))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .padding(horizontal = Dimens.dp16, vertical = Dimens.dp12),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimens.dp12)
        ) {
            SettingsLeadingIcon(icon = icon)
            Spacer(Modifier.width(Dimens.dp12))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent().apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            action = "android.settings.APP_NOTIFICATION_SETTINGS"
            putExtra("app_package", context.packageName)
            putExtra("app_uid", context.applicationInfo.uid)
        }
    }
    context.startActivity(intent)
}

private fun isNotificationListenerEnabled(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

private fun openNotificationListenerSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    context.startActivity(intent)
}
