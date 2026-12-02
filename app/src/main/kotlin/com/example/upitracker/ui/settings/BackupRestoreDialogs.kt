package com.example.upitracker.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.upitracker.data.backup.BackupInspectResult
import com.example.upitracker.data.backup.RestoreMode
import com.example.upitracker.data.backup.RestoreSummary
import com.example.upitracker.ui.components.StatusPill
import com.example.upitracker.ui.components.creditAmountColor
import com.example.upitracker.ui.theme.Dimens
import com.example.upitracker.ui.theme.MoneyTypography
import com.example.upitracker.util.DateTimeUtils

@Composable
fun BackupExportDialog(
    onDismiss: () -> Unit,
    onConfirm: (passphrase: String?) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }

    val hasAnyInput = passphrase.isNotEmpty()
    val whitespaceOnlyError = hasAnyInput && passphrase.isBlank()
    val mismatchError = passphrase.isNotBlank() && confirmPassphrase != passphrase
    val canProceed = !hasAnyInput || (passphrase.isNotBlank() && confirmPassphrase == passphrase)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Create Offline Backup",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.dp12)
            ) {
                Text(
                    text = "Includes all transactions, merchant rules, aliases, budgets, and preferences in a single .utbk file.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        if (it.isEmpty()) confirmPassphrase = ""
                    },
                    label = { Text("Passphrase (optional)") },
                    placeholder = { Text("Leave blank for unencrypted JSON") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = whitespaceOnlyError,
                    trailingIcon = {
                        TextButton(
                            onClick = { showPassphrase = !showPassphrase },
                            modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
                        ) {
                            Text(if (showPassphrase) "Hide" else "Show")
                        }
                    },
                    supportingText = {
                        Text(
                            text = if (whitespaceOnlyError) {
                                "Passphrase cannot be spaces only."
                            } else if (passphrase.isNotBlank()) {
                                "Encrypted with PBKDF2-SHA256 and AES-256-GCM."
                            } else {
                                "Optional: add a passphrase if storing this file in cloud drive."
                            },
                            color = if (whitespaceOnlyError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_passphrase_input")
                )

                AnimatedVisibility(visible = passphrase.isNotBlank()) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = { Text("Confirm passphrase") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        visualTransformation = if (showPassphrase) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = confirmPassphrase.isNotEmpty() && mismatchError,
                        supportingText = {
                            if (confirmPassphrase.isNotEmpty() && mismatchError) {
                                Text(
                                    text = "Passphrases do not match.",
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text("Keep this passphrase safe — backups cannot be recovered without it.")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_confirm_passphrase_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalPassphrase = passphrase.takeIf { it.isNotBlank() }
                    onConfirm(finalPassphrase)
                },
                enabled = canProceed,
                modifier = Modifier
                    .defaultMinSize(minHeight = Dimens.minTouchTarget)
                    .testTag("backup_export_confirm_button")
            ) {
                Text(if (passphrase.isNotBlank()) "Encrypt & Save" else "Choose Location")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun BackupDecryptDialog(
    encrypted: BackupInspectResult.Encrypted,
    isDecrypting: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onUnlock: (passphrase: String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isDecrypting) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Unlock Encrypted Backup",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.dp12)
            ) {
                Text(
                    text = "Backup created ${DateTimeUtils.formatDateTime(encrypted.createdAt)}. Enter the passphrase to inspect and restore it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Backup passphrase") },
                    singleLine = true,
                    enabled = !isDecrypting,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = errorMessage != null,
                    trailingIcon = {
                        TextButton(
                            onClick = { showPassphrase = !showPassphrase },
                            enabled = !isDecrypting,
                            modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
                        ) {
                            Text(if (showPassphrase) "Hide" else "Show")
                        }
                    },
                    supportingText = {
                        if (errorMessage != null) {
                            Text(
                                text = errorMessage,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("restore_passphrase_input")
                )

                if (isDecrypting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Decrypting backup...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onUnlock(passphrase) },
                enabled = !isDecrypting && passphrase.isNotEmpty(),
                modifier = Modifier
                    .defaultMinSize(minHeight = Dimens.minTouchTarget)
                    .testTag("restore_unlock_button")
            ) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDecrypting,
                modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun BackupRestoreConfirmDialog(
    inspected: BackupInspectResult.Plain,
    isRestoring: Boolean,
    onDismiss: () -> Unit,
    onConfirmRestore: (RestoreMode) -> Unit
) {
    var selectedMode by remember { mutableStateOf(RestoreMode.MERGE) }
    val summary = inspected.summary

    AlertDialog(
        onDismissRequest = { if (!isRestoring) onDismiss() },
        title = {
            Text(
                text = "Restore Backup?",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.dp12)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                            Text(
                                text = DateTimeUtils.formatDateTime(summary.createdAt),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(Dimens.dp8))
                            StatusPill(
                                label = if (summary.encrypted) "Encrypted" else "Plain",
                                icon = if (summary.encrypted) Icons.Default.Lock else Icons.Default.CheckCircle,
                                color = if (summary.encrypted) creditAmountColor() else MaterialTheme.colorScheme.primary
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        SnapshotStatLine("Transactions", summary.transactionCount)
                        SnapshotStatLine("Merchant rules", summary.merchantRuleCount)
                        SnapshotStatLine("Merchant aliases", summary.merchantAliasCount)
                        SnapshotStatLine("Monthly budgets", summary.budgetCount)
                    }
                }

                Text(
                    text = "Choose restore mode",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                RestoreModeOptionCard(
                    title = "Merge (Recommended)",
                    description = "Adds missing transactions, rules, aliases, and budgets while keeping existing records and alert toggles.",
                    selected = selectedMode == RestoreMode.MERGE,
                    enabled = !isRestoring,
                    onClick = { selectedMode = RestoreMode.MERGE },
                    modifier = Modifier.testTag("restore_mode_merge")
                )

                RestoreModeOptionCard(
                    title = "Replace All Data",
                    description = "Clears all existing local transactions, rules, aliases, budgets, and settings, then loads this backup.",
                    selected = selectedMode == RestoreMode.REPLACE,
                    enabled = !isRestoring,
                    onClick = { selectedMode = RestoreMode.REPLACE },
                    modifier = Modifier.testTag("restore_mode_replace")
                )

                AnimatedVisibility(visible = selectedMode == RestoreMode.REPLACE) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Dimens.dp12),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.dp8),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Existing local transactions and budgets not in this backup will be permanently deleted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                if (isRestoring) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Restoring snapshot...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmRestore(selectedMode) },
                enabled = !isRestoring,
                colors = if (selectedMode == RestoreMode.REPLACE) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = Dimens.minTouchTarget)
                    .testTag("restore_confirm_button")
            ) {
                Text(if (selectedMode == RestoreMode.REPLACE) "Replace & Restore" else "Merge & Restore")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isRestoring,
                modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun BackupRestoreResultDialog(
    summary: RestoreSummary,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = creditAmountColor()
                )
                Text(
                    text = "Restore Complete",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                Text(
                    text = if (summary.mode == RestoreMode.MERGE) {
                        "Merged backup into your existing ledger."
                    } else {
                        "Replaced local ledger with backup snapshot."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Dimens.dp4))
                SnapshotStatLine("Transactions added", summary.transactionsRestored)
                if (summary.mode == RestoreMode.MERGE && summary.transactionsSkipped > 0) {
                    SnapshotStatLine("Duplicates skipped", summary.transactionsSkipped)
                }
                SnapshotStatLine("Merchant rules restored", summary.merchantRulesRestored)
                SnapshotStatLine("Merchant aliases restored", summary.merchantAliasesRestored)
                SnapshotStatLine("Budgets restored", summary.budgetsRestored)
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
            ) {
                Text("Done")
            }
        }
    )
}

@Composable
fun BackupErrorDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
            ) {
                Text("OK")
            }
        }
    )
}

@Composable
private fun SnapshotStatLine(label: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = count.toString(),
            style = MoneyTypography.captionNumber,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun RestoreModeOptionCard(
    title: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Dimens.minTouchTarget)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.dp12, vertical = Dimens.dp12),
            verticalAlignment = Alignment.Top
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled
            )
            Spacer(Modifier.width(Dimens.dp8))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
