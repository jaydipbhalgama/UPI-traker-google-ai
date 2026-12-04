package com.example.upitracker.ui.permissions

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.upitracker.R
import com.example.upitracker.domain.permissions.PermissionActionMode
import com.example.upitracker.domain.permissions.PermissionStatusSnapshot
import com.example.upitracker.ui.components.AppCard
import com.example.upitracker.ui.components.StatusPill
import com.example.upitracker.ui.components.creditAmountColor
import com.example.upitracker.ui.theme.Dimens
import com.example.upitracker.ui.theme.NearLimitDark
import com.example.upitracker.ui.theme.NearLimitLight

@Composable
private fun warningAccentColor(): Color =
    if (isSystemInDarkTheme()) NearLimitDark else NearLimitLight

@Composable
fun MissingPermissionsWarningBanner(
    status: PermissionStatusSnapshot,
    onFixClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = warningAccentColor()
    AppCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_missing_permissions_banner"),
        containerColor = MaterialTheme.colorScheme.surface,
        borderColor = accent.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.dp12, vertical = Dimens.dp12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(Dimens.dp12))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.permissions_banner_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = status.bannerSummaryText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(Dimens.dp8))
            Button(
                onClick = onFixClick,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = Dimens.dp16),
                modifier = Modifier
                    .defaultMinSize(minHeight = Dimens.minTouchTarget)
                    .testTag("home_permissions_fix_button")
            ) {
                Text(
                    text = stringResource(R.string.permissions_banner_fix),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPermissionsSummaryCard(
    status: PermissionStatusSnapshot,
    onManageClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = creditAmountColor()
    val warningColor = warningAccentColor()
    val summaryColor = if (status.allGranted) activeColor else warningColor

    AppCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_permissions_summary_card")
    ) {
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
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(summaryColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (status.allGranted) Icons.Default.CheckCircle else Icons.Default.Settings,
                            contentDescription = null,
                            tint = summaryColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(Dimens.dp12))
                    Column {
                        Text(
                            text = stringResource(R.string.settings_permissions_summary_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (status.allGranted) {
                                "All automatic tracking & alerts ready"
                            } else {
                                "${status.missingCount} permission${if (status.missingCount == 1) "" else "s"} disabled"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(Dimens.dp8))
                StatusPill(
                    label = "${status.activeCount}/${status.totalCount} Active",
                    icon = if (status.allGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    color = summaryColor
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Dimens.dp8),
                verticalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                PermissionMiniChip(label = "SMS", granted = status.smsGranted)
                PermissionMiniChip(label = "UPI Notifications", granted = status.notificationAccessGranted)
                PermissionMiniChip(label = "Alerts", granted = status.postNotificationsReady)
            }

            if (status.allGranted) {
                OutlinedButton(
                    onClick = onManageClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = Dimens.minTouchTarget)
                        .testTag("settings_permissions_setup_button")
                ) {
                    Text("Review Permission Status")
                }
            } else {
                Button(
                    onClick = onManageClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = Dimens.minTouchTarget)
                        .testTag("settings_permissions_setup_button")
                ) {
                    Text("Open Permissions Setup")
                }
            }
        }
    }
}

@Composable
private fun PermissionMiniChip(
    label: String,
    granted: Boolean
) {
    val color = if (granted) creditAmountColor() else MaterialTheme.colorScheme.error
    StatusPill(
        label = label,
        icon = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
        color = color
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsSetupBottomSheet(
    status: PermissionStatusSnapshot,
    onEnableSms: () -> Unit,
    onEnableNotificationAccess: () -> Unit,
    onEnablePostNotifications: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onMaybeLater: () -> Unit,
    onDone: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val showAndroid13RestrictedHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    ModalBottomSheet(
        onDismissRequest = onMaybeLater,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = Dimens.dp24)
                .padding(bottom = Dimens.dp24),
            verticalArrangement = Arrangement.spacedBy(Dimens.dp12)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.permissions_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(Dimens.dp8))
                StatusPill(
                    label = stringResource(R.string.permissions_sheet_offline_badge),
                    icon = Icons.Default.Lock,
                    color = creditAmountColor()
                )
            }

            Text(
                text = stringResource(R.string.permissions_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionSetupItemCard(
                icon = Icons.AutoMirrored.Filled.List,
                title = stringResource(R.string.permissions_sms_title),
                description = stringResource(R.string.permissions_sms_desc),
                granted = status.smsGranted,
                actionMode = status.smsActionMode,
                extraHint = if (!status.smsGranted && status.smsActionMode == PermissionActionMode.OPEN_SETTINGS) {
                    stringResource(R.string.permissions_permanently_denied_hint)
                } else {
                    null
                },
                onEnableClick = onEnableSms,
                enableButtonTag = "permission_enable_sms_button"
            )

            PermissionSetupItemCard(
                icon = Icons.Default.Notifications,
                title = stringResource(R.string.permissions_notif_listener_title),
                description = stringResource(R.string.permissions_notif_listener_desc),
                granted = status.notificationAccessGranted,
                actionMode = status.notificationAccessActionMode,
                extraHint = if (!status.notificationAccessGranted && showAndroid13RestrictedHint) {
                    stringResource(R.string.permissions_sideload_hint)
                } else {
                    null
                },
                secondaryActionLabel = if (!status.notificationAccessGranted) {
                    stringResource(R.string.settings_open_app_info)
                } else {
                    null
                },
                onSecondaryActionClick = onOpenAppInfo,
                onEnableClick = onEnableNotificationAccess,
                enableButtonTag = "permission_enable_listener_button"
            )

            PermissionSetupItemCard(
                icon = Icons.Default.DateRange,
                title = stringResource(R.string.permissions_post_notif_title),
                description = stringResource(R.string.permissions_post_notif_desc),
                granted = status.postNotificationsReady,
                actionMode = status.postNotificationsActionMode,
                extraHint = if (!status.postNotificationsReady &&
                    status.postNotificationsActionMode == PermissionActionMode.OPEN_SETTINGS &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ) {
                    stringResource(R.string.permissions_permanently_denied_hint)
                } else {
                    null
                },
                onEnableClick = onEnablePostNotifications,
                enableButtonTag = "permission_enable_alerts_button"
            )

            Spacer(Modifier.height(Dimens.dp4))

            if (status.allGranted) {
                Button(
                    onClick = onDone,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = Dimens.minTouchTarget)
                        .testTag("permissions_sheet_done_button")
                ) {
                    Text("Done")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.dp12)
                ) {
                    OutlinedButton(
                        onClick = onMaybeLater,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = Dimens.minTouchTarget)
                            .testTag("permissions_sheet_maybe_later_button")
                    ) {
                        Text("Maybe Later", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onDone,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = Dimens.minTouchTarget)
                            .testTag("permissions_sheet_done_button")
                    ) {
                        Text("Done", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionSetupItemCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionMode: PermissionActionMode,
    onEnableClick: () -> Unit,
    enableButtonTag: String,
    extraHint: String? = null,
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null
) {
    val positiveColor = creditAmountColor()
    val statusColor = if (granted) positiveColor else warningAccentColor()
    val borderColor = if (granted) {
        positiveColor.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.dp12),
            verticalArrangement = Arrangement.spacedBy(Dimens.dp8)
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
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(statusColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(Dimens.dp12))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(Dimens.dp8))
                StatusPill(
                    label = if (granted) "Active" else "Off",
                    icon = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    color = statusColor
                )
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!granted) {
                if (extraHint != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Text(
                        text = extraHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (secondaryActionLabel != null && onSecondaryActionClick != null) {
                        TextButton(
                            onClick = onSecondaryActionClick,
                            modifier = Modifier
                                .defaultMinSize(minHeight = Dimens.minTouchTarget)
                                .testTag("permissions_sheet_app_info_button")
                        ) {
                            Text(secondaryActionLabel, maxLines = 1, softWrap = false)
                        }
                        Spacer(Modifier.width(Dimens.dp8))
                    }
                    Button(
                        onClick = onEnableClick,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = Dimens.dp16),
                        modifier = Modifier
                            .defaultMinSize(minHeight = Dimens.minTouchTarget)
                            .testTag(enableButtonTag)
                    ) {
                        val actionText = when (actionMode) {
                            PermissionActionMode.OPEN_SETTINGS -> "Open Settings"
                            else -> "Enable"
                        }
                        Text(actionText, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
