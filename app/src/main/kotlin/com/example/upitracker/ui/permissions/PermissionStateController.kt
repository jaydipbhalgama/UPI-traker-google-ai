package com.example.upitracker.ui.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.upitracker.data.settings.SettingsRepository
import com.example.upitracker.domain.permissions.PermissionActionMode
import com.example.upitracker.domain.permissions.PermissionPromptDecision
import com.example.upitracker.domain.permissions.PermissionSetupPolicy
import com.example.upitracker.domain.permissions.PermissionStatusSnapshot
import com.example.upitracker.service.DailySummaryReceiver
import com.example.upitracker.service.DailySummaryScheduler

@Stable
class PermissionSetupController(
    status: PermissionStatusSnapshot,
    decision: PermissionPromptDecision,
    isSheetVisible: Boolean,
    private val onRequestSms: () -> Unit,
    private val onRequestNotificationAccess: () -> Unit,
    private val onRequestPostNotifications: () -> Unit,
    private val onOpenAppInfoAction: () -> Unit,
    private val onOpenSheetAction: () -> Unit,
    private val onMaybeLaterAction: () -> Unit,
    private val onDoneAction: () -> Unit
) {
    var status by mutableStateOf(status)
        internal set
    var decision by mutableStateOf(decision)
        internal set
    var isSheetVisible by mutableStateOf(isSheetVisible)
        internal set

    fun requestSmsAccess() = onRequestSms()
    fun requestNotificationAccess() = onRequestNotificationAccess()
    fun requestPostNotifications() = onRequestPostNotifications()
    fun openAppInfo() = onOpenAppInfoAction()
    fun openSheet() = onOpenSheetAction()
    fun dismissMaybeLater() = onMaybeLaterAction()
    fun finishSetup() = onDoneAction()
}

@Composable
fun rememberPermissionSetupController(
    settingsRepository: SettingsRepository,
    onSmsGranted: () -> Unit = {},
    onPostNotificationsChanged: (Boolean) -> Unit = {}
): PermissionSetupController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }

    var dismissedInSession by rememberSaveable { mutableStateOf(false) }
    var hasEvaluatedInitialLaunch by rememberSaveable { mutableStateOf(false) }

    fun evaluateAndSync(
        openIfInitialLaunch: Boolean
    ): Pair<PermissionStatusSnapshot, PermissionPromptDecision> {
        val snapshot = readLivePermissionStatus(context, activity, settingsRepository)
        if (snapshot.smsGranted && settingsRepository.hasRequestedSmsPermission) {
            settingsRepository.hasRequestedSmsPermission = false
        }
        val promptDecision = PermissionSetupPolicy.evaluate(
            status = snapshot,
            dismissedInPrefs = settingsRepository.permissionsPromptDismissed,
            dismissedInSession = dismissedInSession
        )
        if (promptDecision.shouldResetDismissalFlag) {
            settingsRepository.permissionsPromptDismissed = false
            dismissedInSession = false
        }
        onPostNotificationsChanged(snapshot.postNotificationsReady)
        return snapshot to PermissionSetupPolicy.evaluate(
            status = snapshot,
            dismissedInPrefs = settingsRepository.permissionsPromptDismissed,
            dismissedInSession = dismissedInSession
        )
    }

    val initialPair = remember(context, settingsRepository) {
        evaluateAndSync(openIfInitialLaunch = !hasEvaluatedInitialLaunch)
    }
    val initialSheetOpen = if (!hasEvaluatedInitialLaunch) {
        hasEvaluatedInitialLaunch = true
        initialPair.second.shouldShowSheetOnLaunch
    } else {
        false
    }

    lateinit var controller: PermissionSetupController

    fun refreshState() {
        val wasSmsGranted = controller.status.smsGranted
        val (snapshot, updatedDecision) = evaluateAndSync(openIfInitialLaunch = false)
        controller.status = snapshot
        controller.decision = updatedDecision
        if (!wasSmsGranted && snapshot.smsGranted) {
            onSmsGranted()
        }
    }

    val smsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.READ_SMS] == true &&
            permissions[Manifest.permission.RECEIVE_SMS] == true
        if (granted) {
            settingsRepository.hasRequestedSmsPermission = false
            onSmsGranted()
        } else {
            settingsRepository.hasRequestedSmsPermission = true
        }
        refreshState()
    }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            DailySummaryReceiver.createNotificationChannel(context)
            if (settingsRepository.dailySummaryEnabled) {
                DailySummaryScheduler.scheduleNext(context)
            }
        } else {
            settingsRepository.hasPromptedNotificationPermission = true
        }
        refreshState()
    }

    controller = remember {
        PermissionSetupController(
            status = initialPair.first,
            decision = initialPair.second,
            isSheetVisible = initialSheetOpen,
            onRequestSms = {
                val current = readLivePermissionStatus(context, activity, settingsRepository)
                if (current.smsActionMode == PermissionActionMode.OPEN_SETTINGS) {
                    openAppDetailsSettings(context)
                } else {
                    smsLauncher.launch(
                        arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                    )
                }
            },
            onRequestNotificationAccess = {
                openNotificationListenerSettings(context)
            },
            onRequestPostNotifications = {
                val current = readLivePermissionStatus(context, activity, settingsRepository)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    current.postNotificationsActionMode == PermissionActionMode.RUNTIME_PROMPT
                ) {
                    postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openAppNotificationSettings(context)
                }
            },
            onOpenAppInfoAction = {
                openAppDetailsSettings(context)
            },
            onOpenSheetAction = {
                refreshState()
                controller.isSheetVisible = true
            },
            onMaybeLaterAction = {
                dismissedInSession = true
                settingsRepository.permissionsPromptDismissed = true
                controller.isSheetVisible = false
                refreshState()
            },
            onDoneAction = {
                val current = readLivePermissionStatus(context, activity, settingsRepository)
                if (!current.allGranted) {
                    dismissedInSession = true
                    settingsRepository.permissionsPromptDismissed = true
                } else {
                    dismissedInSession = false
                    settingsRepository.permissionsPromptDismissed = false
                }
                controller.isSheetVisible = false
                refreshState()
            }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return controller
}

fun readLivePermissionStatus(
    context: Context,
    activity: Activity?,
    settingsRepository: SettingsRepository
): PermissionStatusSnapshot {
    val smsGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS
        ) == PackageManager.PERMISSION_GRANTED

    val smsRationale = activity != null && (
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_SMS) ||
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECEIVE_SMS)
        )

    val smsActionMode = PermissionSetupPolicy.resolveRuntimeActionMode(
        isGranted = smsGranted,
        hasRequestedBefore = settingsRepository.hasRequestedSmsPermission,
        shouldShowRationale = smsRationale,
        requiresRuntimePermission = true
    )

    val notificationAccessGranted =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    val systemNotificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
    val hasPostRuntimePermission = DailySummaryReceiver.hasNotificationPermission(context)
    val postNotificationsReady = hasPostRuntimePermission && systemNotificationsEnabled

    val postActionMode = if (postNotificationsReady) {
        PermissionActionMode.GRANTED
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostRuntimePermission) {
        val postRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS
        )
        PermissionSetupPolicy.resolveRuntimeActionMode(
            isGranted = false,
            hasRequestedBefore = settingsRepository.hasPromptedNotificationPermission,
            shouldShowRationale = postRationale,
            requiresRuntimePermission = true
        )
    } else {
        PermissionActionMode.OPEN_SETTINGS
    }

    return PermissionStatusSnapshot(
        smsGranted = smsGranted,
        notificationAccessGranted = notificationAccessGranted,
        postNotificationsReady = postNotificationsReady,
        smsActionMode = smsActionMode,
        postNotificationsActionMode = postActionMode
    )
}

fun openAppNotificationSettings(context: Context) {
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
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

fun openNotificationListenerSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    context.startActivity(intent)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
