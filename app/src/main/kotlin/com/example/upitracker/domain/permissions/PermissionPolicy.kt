package com.example.upitracker.domain.permissions

enum class TrackedPermission {
    SMS_ACCESS,
    NOTIFICATION_READ_ACCESS,
    POST_NOTIFICATIONS
}

enum class PermissionActionMode {
    GRANTED,
    RUNTIME_PROMPT,
    OPEN_SETTINGS
}

data class PermissionStatusSnapshot(
    val smsGranted: Boolean,
    val notificationAccessGranted: Boolean,
    val postNotificationsReady: Boolean,
    val smsActionMode: PermissionActionMode =
        if (smsGranted) PermissionActionMode.GRANTED else PermissionActionMode.RUNTIME_PROMPT,
    val postNotificationsActionMode: PermissionActionMode =
        if (postNotificationsReady) PermissionActionMode.GRANTED else PermissionActionMode.RUNTIME_PROMPT
) {
    val activeCount: Int
        get() = (if (smsGranted) 1 else 0) +
            (if (notificationAccessGranted) 1 else 0) +
            (if (postNotificationsReady) 1 else 0)

    val totalCount: Int
        get() = 3

    val missingCount: Int
        get() = totalCount - activeCount

    val allGranted: Boolean
        get() = smsGranted && notificationAccessGranted && postNotificationsReady

    val notificationAccessActionMode: PermissionActionMode
        get() = if (notificationAccessGranted) {
            PermissionActionMode.GRANTED
        } else {
            PermissionActionMode.OPEN_SETTINGS
        }

    fun missingLabels(): List<String> = buildList {
        if (!smsGranted) add("SMS Access")
        if (!notificationAccessGranted) add("Notification Read Access")
        if (!postNotificationsReady) add("Post Notifications")
    }

    fun bannerSummaryText(): String {
        val missing = missingLabels()
        return when (missing.size) {
            0 -> "All 3 tracking permissions are active."
            1 -> "${missing.first()} is disabled. Enable it for complete tracking."
            else -> "${missing.size} permissions disabled: ${missing.joinToString(", ")}"
        }
    }
}

data class PermissionPromptDecision(
    val shouldShowSheetOnLaunch: Boolean,
    val shouldShowHomeBanner: Boolean,
    val shouldResetDismissalFlag: Boolean
)

object PermissionSetupPolicy {

    fun evaluate(
        status: PermissionStatusSnapshot,
        dismissedInPrefs: Boolean,
        dismissedInSession: Boolean = false
    ): PermissionPromptDecision {
        if (status.allGranted) {
            return PermissionPromptDecision(
                shouldShowSheetOnLaunch = false,
                shouldShowHomeBanner = false,
                shouldResetDismissalFlag = dismissedInPrefs
            )
        }
        val dismissed = dismissedInPrefs || dismissedInSession
        return PermissionPromptDecision(
            shouldShowSheetOnLaunch = !dismissed,
            shouldShowHomeBanner = dismissed,
            shouldResetDismissalFlag = false
        )
    }

    fun resolveRuntimeActionMode(
        isGranted: Boolean,
        hasRequestedBefore: Boolean,
        shouldShowRationale: Boolean,
        requiresRuntimePermission: Boolean = true
    ): PermissionActionMode {
        if (isGranted) return PermissionActionMode.GRANTED
        if (!requiresRuntimePermission) return PermissionActionMode.OPEN_SETTINGS
        if (hasRequestedBefore && !shouldShowRationale) return PermissionActionMode.OPEN_SETTINGS
        return PermissionActionMode.RUNTIME_PROMPT
    }
}
