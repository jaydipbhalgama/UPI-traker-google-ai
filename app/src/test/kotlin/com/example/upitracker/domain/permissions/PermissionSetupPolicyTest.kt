package com.example.upitracker.domain.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionSetupPolicyTest {

    @Test
    fun `when all 3 permissions active, hides sheet and banner and resets dismissal flag`() {
        val status = PermissionStatusSnapshot(
            smsGranted = true,
            notificationAccessGranted = true,
            postNotificationsReady = true
        )

        val decision = PermissionSetupPolicy.evaluate(
            status = status,
            dismissedInPrefs = true,
            dismissedInSession = true
        )

        assertTrue(status.allGranted)
        assertEquals(3, status.activeCount)
        assertEquals(0, status.missingCount)
        assertFalse(decision.shouldShowSheetOnLaunch)
        assertFalse(decision.shouldShowHomeBanner)
        assertTrue(decision.shouldResetDismissalFlag)
    }

    @Test
    fun `when all 3 permissions active and not previously dismissed, reset flag is false`() {
        val status = PermissionStatusSnapshot(
            smsGranted = true,
            notificationAccessGranted = true,
            postNotificationsReady = true
        )

        val decision = PermissionSetupPolicy.evaluate(
            status = status,
            dismissedInPrefs = false,
            dismissedInSession = false
        )

        assertFalse(decision.shouldShowSheetOnLaunch)
        assertFalse(decision.shouldShowHomeBanner)
        assertFalse(decision.shouldResetDismissalFlag)
    }

    @Test
    fun `first launch with missing permissions shows setup sheet and hides home banner`() {
        val status = PermissionStatusSnapshot(
            smsGranted = false,
            notificationAccessGranted = false,
            postNotificationsReady = false
        )

        val decision = PermissionSetupPolicy.evaluate(
            status = status,
            dismissedInPrefs = false,
            dismissedInSession = false
        )

        assertFalse(status.allGranted)
        assertEquals(0, status.activeCount)
        assertEquals(3, status.missingCount)
        assertTrue(decision.shouldShowSheetOnLaunch)
        assertFalse(decision.shouldShowHomeBanner)
        assertFalse(decision.shouldResetDismissalFlag)
    }

    @Test
    fun `after Maybe Later is persisted, subsequent launch skips sheet and shows home banner`() {
        val status = PermissionStatusSnapshot(
            smsGranted = true,
            notificationAccessGranted = false,
            postNotificationsReady = true
        )

        val decision = PermissionSetupPolicy.evaluate(
            status = status,
            dismissedInPrefs = true,
            dismissedInSession = false
        )

        assertFalse(decision.shouldShowSheetOnLaunch)
        assertTrue(decision.shouldShowHomeBanner)
        assertFalse(decision.shouldResetDismissalFlag)
        assertEquals(listOf("Notification Read Access"), status.missingLabels())
        assertEquals(
            "Notification Read Access is disabled. Enable it for complete tracking.",
            status.bannerSummaryText()
        )
    }

    @Test
    fun `banner summary summarizes multiple missing permissions cleanly`() {
        val status = PermissionStatusSnapshot(
            smsGranted = false,
            notificationAccessGranted = false,
            postNotificationsReady = true
        )

        assertEquals(2, status.missingCount)
        assertEquals(
            listOf("SMS Access", "Notification Read Access"),
            status.missingLabels()
        )
        assertEquals(
            "2 permissions disabled: SMS Access, Notification Read Access",
            status.bannerSummaryText()
        )
    }

    @Test
    fun `revoking a permission after prior 3-of-3 reset catches it on launch`() {
        // Step 1: User reaches 3/3 active -> policy tells caller to clear dismissal flag
        val allGranted = PermissionStatusSnapshot(
            smsGranted = true,
            notificationAccessGranted = true,
            postNotificationsReady = true
        )
        val grantedDecision = PermissionSetupPolicy.evaluate(
            status = allGranted,
            dismissedInPrefs = true,
            dismissedInSession = false
        )
        assertTrue(grantedDecision.shouldResetDismissalFlag)

        // Step 2: Later, user revokes notification access in OS settings (dismissedInPrefs was reset to false)
        val revoked = PermissionStatusSnapshot(
            smsGranted = true,
            notificationAccessGranted = false,
            postNotificationsReady = true
        )
        val nextLaunchDecision = PermissionSetupPolicy.evaluate(
            status = revoked,
            dismissedInPrefs = false,
            dismissedInSession = false
        )

        assertTrue(nextLaunchDecision.shouldShowSheetOnLaunch)
        assertFalse(nextLaunchDecision.shouldShowHomeBanner)
    }

    @Test
    fun `runtime action mode falls back to OPEN_SETTINGS when permanently denied or on pre-Tiramisu`() {
        assertEquals(
            PermissionActionMode.GRANTED,
            PermissionSetupPolicy.resolveRuntimeActionMode(
                isGranted = true,
                hasRequestedBefore = true,
                shouldShowRationale = false
            )
        )
        assertEquals(
            PermissionActionMode.RUNTIME_PROMPT,
            PermissionSetupPolicy.resolveRuntimeActionMode(
                isGranted = false,
                hasRequestedBefore = false,
                shouldShowRationale = false
            )
        )
        assertEquals(
            PermissionActionMode.RUNTIME_PROMPT,
            PermissionSetupPolicy.resolveRuntimeActionMode(
                isGranted = false,
                hasRequestedBefore = true,
                shouldShowRationale = true
            )
        )
        assertEquals(
            PermissionActionMode.OPEN_SETTINGS,
            PermissionSetupPolicy.resolveRuntimeActionMode(
                isGranted = false,
                hasRequestedBefore = true,
                shouldShowRationale = false
            )
        )
        assertEquals(
            PermissionActionMode.OPEN_SETTINGS,
            PermissionSetupPolicy.resolveRuntimeActionMode(
                isGranted = false,
                hasRequestedBefore = false,
                shouldShowRationale = false,
                requiresRuntimePermission = false
            )
        )
    }
}
